// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.NewNoteDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Notes that were never saved to a file and are not on screen, kept as drafts until the user answers
 * for each: Restore, Save a copy or Discard (S8-A178). They come from an earlier run of the app, or
 * were set aside in this one (shared text whose question was closed without an answer).
 *
 * The note on screen is not here: [DraftKeeper] keeps its draft, as it does for a file.
 */
internal class WaitingNotes(
    private val drafts: DraftRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val notes = MutableStateFlow<List<RecoveryOffer>>(emptyList())

    // Notes made or answered since the app started: [load] must not list them as left from before.
    private val ofThisRun: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

    /** An address for a note made now. */
    fun newAddress(): Uri = NewNoteDraft.newAddress().also { ofThisRun += it }

    /** Lists the notes an earlier run of the app left, newest first. */
    suspend fun load() {
        val stored = drafts.list().filter { NewNoteDraft.isOne(it.uri) }
        notes.update { listed -> listed + stored.filter { it.uri !in ofThisRun }.map { offer(it.uri, it.savedAt) } }
    }

    /** Stores [text] without waiting for it: it still has its place on screen, behind a question. */
    fun keepCopy(address: Uri, text: String) = drafts.writeDetached(draft(address, text))

    /** Stores [text]. False: it could not be stored, and the caller has the only copy. */
    suspend fun store(address: Uri, text: String): Boolean = drafts.write(draft(address, text)).isSuccess

    /** The note stored under [address] has left the screen without an answer: ask for it. */
    fun ask(address: Uri) = notes.update { listed ->
        listOf(offer(address, now())) + listed.filter { it.uri != address }
    }

    /** The user answered for the note, and the answer was carried out. */
    fun answered(address: Uri) {
        ofThisRun += address
        notes.update { listed -> listed.filter { it.uri != address } }
    }

    /**
     * The note to ask about, one at a time, while [mayAsk]. Every question waits [PAUSE_MS] first, so the
     * second half of a double tap on one dialog never answers the next one in the same place.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun question(mayAsk: Flow<Boolean>): Flow<RecoveryOffer?> =
        combine(notes, mayAsk) { listed, may -> listed.firstOrNull().takeIf { may } }
            .distinctUntilChanged()
            .transformLatest { offer ->
                emit(null)
                if (offer != null) {
                    delay(PAUSE_MS)
                    emit(offer)
                }
            }

    private fun draft(address: Uri, text: String) =
        Draft(address, text, NEW_NOTE_LINE_ENDING, ByteFingerprint.of(""), now())

    private fun offer(address: Uri, savedAt: Long) =
        RecoveryOffer(address, NEW_DOCUMENT_NAME, savedAt, diskChanged = false)

    companion object {
        const val PAUSE_MS = 600L
        private const val NEW_NOTE_LINE_ENDING = "LF"
    }
}
