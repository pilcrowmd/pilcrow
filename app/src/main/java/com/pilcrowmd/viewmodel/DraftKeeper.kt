// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.domain.model.EditorSupport
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftInfo
import com.pilcrowmd.repository.DraftRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** When a draft is written (milliseconds). */
internal data class DraftTiming(
    /** After the last keystroke. */
    val idle: Long = 1_500,
    /** At most this long between writes while typing never pauses. */
    val maxWait: Long = 10_000,
    /** For a document too large to rewrite every few seconds: after this long without a keystroke, and no cap. */
    val largeIdle: Long = 30_000,
    /** The clock the draft's time and the cap are read from. */
    val now: () -> Long = System::currentTimeMillis,
)

/** A draft the user has not yet decided about, offered when its file is opened. */
data class RecoveryOffer(
    val uri: Uri,
    val displayName: String,
    val savedAt: Long,
    /** The file is not what the edits were typed on top of (changed by another app, say). */
    val diskChanged: Boolean,
)

/** A stored draft whose file can no longer be opened, listed so it can be saved as a copy or discarded. */
data class OrphanDraft(val uri: Uri, val displayName: String, val savedAt: Long)

/**
 * Keeps a copy of unsaved text so a kill, a crash or a reboot does not lose it (Safeguard 1).
 *
 * It watches the open document and holds a draft exactly while the document is dirty: written
 * [DraftTiming.idle] after the last keystroke (and at the latest every [DraftTiming.maxWait]), and
 * at once on [flush] when the app goes to the background. It removes the draft when the document
 * stops being dirty (saved, or edited back to the original) or is thrown away on purpose, and at no
 * other time: a draft is never dropped because something failed.
 *
 * It never writes the file the draft belongs to. Everything runs on the ViewModel's scope; the
 * [DraftRepository] does the I/O off the main thread.
 *
 * **Offers.** When a file is opened, [hold] stops this class writing a draft for it until the user
 * has decided about the one already stored ([release]); otherwise the first keystroke would
 * overwrite the very text the user is about to be asked about.
 *
 * A note without a file (never saved, M-91) is kept the same way under an address of its own
 * ([Document.draftKey], S8-A178). Save As moves it to its file: its draft goes once the file is written.
 */
// Over the threshold since S8-A55 (moveDraft), S8-A75 (discard) and S8-A178 (setAside, takeBack): moving,
// keeping or dropping a draft is this class's job, and each needs the same store and lists as writing one.
@Suppress("TooManyFunctions")
internal class DraftKeeper(
    private val drafts: DraftRepository,
    private val scope: CoroutineScope,
    private val cpu: CoroutineDispatcher,
    private val slot: DocumentSlot,
    private val isProtected: suspend (DraftInfo) -> Boolean,
    private val timing: DraftTiming = DraftTiming(),
) {
    private var last: Document? = null
    private var pending: Job? = null
    private var pendingSince: Long? = null
    private val held = HashSet<Uri>()

    // Files whose stored draft was looked up and not yet answered (S8-A170). Their draft stays stored
    // whatever happens to the document meanwhile (Save-As, Allow editing, a save, a close): only the
    // user's answer, or a newer draft this keeper wrote over it, lets it go. Concurrent: in tests the
    // keeper's continuations resume on IO threads.
    private val unanswered: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

    // Notes with no file that are kept, as they are then, when another document takes their place (S8-A178).
    // With what to do once they have left the screen.
    private val setAside = ConcurrentHashMap<Uri, () -> Unit>()

    // Fingerprint of the baseline, computed once per baseline text (the text, not its value, is the key).
    private class Printed(val text: String, val print: String)

    @Volatile
    private var printed: Printed? = null

    // S8-A196: a document whose baseline [text] a draft was restored onto, and what the draft was typed on.
    private class Restored(val document: DocumentId, val text: String, val typedOn: String)

    @Volatile
    private var restored: Restored? = null

    // A draft found protected stays protected until it is rewritten: asking again would read the whole
    // file again after every write (and the file is the user's, possibly on a slow provider).
    private val protectedSeen = HashSet<Pair<Uri, Long>>()
    private val protectedOnce: suspend (DraftInfo) -> Boolean = { info ->
        val seen = info.uri to info.savedAt
        seen in protectedSeen || isProtected(info).also { if (it) protectedSeen += seen }
    }

    /** The open document changed (every emission of the slot's document). */
    fun onDocument(doc: Document?) {
        val previous = last
        last = doc
        val gone = previous?.draftKey
        if (gone != null && stoppedBeingDirty(previous, doc)) {
            // Saved, edited back to the original, or discarded on purpose: nothing left to protect.
            cancelPending()
            val onLeft = setAside[gone]
            if (onLeft != null && doc?.id != previous.id) {
                keepAsItLeft(previous, gone)
                onLeft()
            } else if (gone !in unanswered) {
                scope.launch { drafts.delete(gone) }
            }
        } else if (movedToAnotherFile(previous, doc)) {
            moveDraft(from = gone!!, doc = doc!!)
        }
        warmBaselinePrint(doc)
        val uri = doc?.draftKey
        when {
            doc == null || !doc.dirty || uri == null || uri in held -> cancelPending()
            doc.content.length > EditorSupport.EDIT_CEILING_CHARS -> cancelPending()
            else -> schedule(doc)
        }
    }

    /**
     * S8-A55: the same document moved to another file ("Allow editing" adopted the picked URI). The
     * draft moves with it: written under the new URI first, and only then removed from [from], so a
     * crash in between never leaves the edits without a draft.
     */
    private fun moveDraft(from: Uri, doc: Document) {
        val keepOld = from in unanswered
        scope.launch {
            val to = doc.draftKey ?: return@launch
            if (doc.dirty && to !in held && doc.content.length <= EditorSupport.EDIT_CEILING_CHARS) {
                val draft = withContext(cpu) { draftOf(doc, to) }
                if (drafts.write(draft).isFailure) return@launch
                if (to !in held) unanswered -= to // the stored one is written over, unless looked up again meanwhile
            }
            if (!keepOld) drafts.delete(from)
        }
    }

    /** Write the draft of the dirty document now, surviving the caller's scope: the app is going away. */
    fun flush() {
        val doc = slot.document.value ?: return
        val uri = doc.draftKey ?: return
        if (!doc.dirty || uri in held || doc.content.length > EditorSupport.EDIT_CEILING_CHARS) return
        cancelPending()
        drafts.writeDetached(draftOf(doc, uri))
    }

    /** Do not write a draft for [uri] until [release]: the user is about to be asked about the stored one. */
    fun hold(uri: Uri) {
        held += uri
        unanswered += uri
        cancelPending()
    }

    /**
     * A draft typed on another version of the file ([typedOn], its [Draft.baseline]) is about to be restored
     * onto [doc]. Its next draft must go on saying so, or after another restart it would be
     * offered as typed on the version now on disk. Ends with the next save or another document.
     */
    fun restoresOnto(doc: Document, typedOn: String) {
        restored = Restored(doc.id, slot.baseline, typedOn)
    }

    /** The user answered the offer of [uri]'s stored draft: it is no longer kept apart from the document's. */
    fun answered(uri: Uri) {
        unanswered -= uri
    }

    /** The user decided: drafts for [uri] are written again, starting with the document as it is now. */
    fun release(uri: Uri) {
        held -= uri
        onDocument(last)
    }

    /**
     * The offer for [uri]'s stored draft, or null if there is none worth offering. [diskText] is what
     * the file held when it was opened (LF form). A draft that equals it is removed on the spot:
     * there is nothing to recover.
     */
    suspend fun offerFor(uri: Uri, displayName: String, diskText: String): RecoveryOffer? {
        val draft = drafts.read(uri) ?: return null
        return withContext(cpu) {
            if (draft.text == diskText) {
                drafts.delete(uri)
                null
            } else {
                val changed = ByteFingerprint.of(diskText) != draft.baseline
                RecoveryOffer(uri, displayName, draft.savedAt, diskChanged = changed)
            }
        }
    }

    /**
     * The user threw the edits away on purpose (Reload over them, and the file is read again): the stored
     * draft goes, and the load that replaced the edits does not look it up, so it is never offered back.
     */
    suspend fun discard(uri: Uri) {
        cancelPending()
        unanswered -= uri
        drafts.delete(uri)
    }

    /** Store [note] as it was when another document took its place: it has no file, so no line ending or baseline. */
    private fun keepAsItLeft(note: Document, address: Uri) {
        drafts.writeDetached(Draft(address, note.content, "LF", ByteFingerprint.of(""), timing.now()))
    }

    /**
     * The note kept under [address], which has no file, is about to be replaced on screen and not thrown
     * away. [onLeft] runs when that has happened, with its text stored; not if it was empty by then.
     */
    fun setAside(address: Uri, onLeft: () -> Unit) {
        setAside[address] = onLeft
    }

    /** The note kept under [address] is on screen as any other again: discarding it removes its draft. */
    fun takeBack(address: Uri) {
        setAside.remove(address)
    }

    private fun cancelPending() {
        pending?.cancel()
        pending = null
        pendingSince = null
    }

    private fun schedule(doc: Document) {
        val large = doc.content.length > EditorSupport.HIGHLIGHT_CEILING_CHARS
        val since = pendingSince ?: timing.now().also { pendingSince = it }
        val idle = if (large) timing.largeIdle else timing.idle
        // The cap is only for the tiers that can afford a write every few seconds (and no sum with a huge number).
        val wait = if (large) idle else minOf(idle, maxOf(0L, since + timing.maxWait - timing.now()))
        pending?.cancel()
        pending = scope.launch {
            delay(wait)
            pending = null
            pendingSince = null
            val current = last ?: return@launch
            val uri = current.draftKey ?: return@launch
            if (!current.dirty || uri in held) return@launch
            val draft = withContext(cpu) { draftOf(current, uri) }
            // The document may have been saved or thrown away while the draft was being built: its delete
            // is already issued, and this write would bring the draft back. The same when it moved to a file.
            if (!stillOwed(current, uri)) return@launch
            if (drafts.write(draft).isFailure) {
                android.util.Log.w("DraftKeeper", "could not write the draft")
                return@launch
            }
            if (uri !in held) unanswered -= uri // the stored one is written over, unless looked up again meanwhile
            drafts.trim(MAX_DRAFTS, keep = uri, isProtected = protectedOnce)
        }
    }

    /** Whether the draft just built from [doc] is still the one to store under [uri]. */
    private fun stillOwed(doc: Document, uri: Uri): Boolean {
        val now = last ?: return false
        return now.id == doc.id && now.draftKey == uri && now.dirty && uri !in held
    }

    private fun draftOf(doc: Document, uri: Uri): Draft =
        Draft(uri, doc.content, slot.lineEnding.value, typedOn(doc), timing.now())

    /** The fingerprint of the text [doc]'s edits were typed on: its baseline's, or a restored draft's own. */
    private fun typedOn(doc: Document): String =
        restored?.takeIf { it.document == doc.id && it.text === slot.baseline }?.typedOn ?: baselinePrint()

    private fun baselinePrint(): String {
        val text = slot.baseline
        printed?.let { if (it.text === text) return it.print }
        return ByteFingerprint.of(text).also { printed = Printed(text, it) }
    }

    /** Work the baseline's fingerprint out off the main thread, so the first write does not wait on it. */
    private fun warmBaselinePrint(doc: Document?) {
        if (doc?.uri == null) return
        val text = slot.baseline
        if (printed?.text === text) return
        scope.launch(cpu) { if (printed?.text !== text) printed = Printed(text, ByteFingerprint.of(text)) }
    }

    companion object {
        /** Drafts kept for this many files, as many as the recent-files list. */
        const val MAX_DRAFTS = 8
    }
}

/** [previous] was dirty and [doc] is not it, or is it but clean. */
private fun stoppedBeingDirty(previous: Document, doc: Document?): Boolean =
    previous.dirty && (doc == null || doc.id != previous.id || !doc.dirty)

/** The same document, now with a different file (S8-A55 "Allow editing"), or with its first one (Save As). */
private fun movedToAnotherFile(previous: Document?, doc: Document?): Boolean =
    previous?.draftKey != null && doc != null && doc.id == previous.id && doc.draftKey != previous.draftKey
