// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.domain.folders.OwnSave
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.StatsAnswer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * S8-A90 live reload (S8-A46 before it): whether the open file changes outside the app while it is
 * on screen. The date and size are asked every [intervalMs], with no time limit, only while [watch]
 * runs; the caller ends it when the file closes or the app goes to the background, and calls it
 * again with `resume = true` on the way back, which asks at once against the values kept from
 * before. A file whose provider cannot state them at the open is not checked at all; one whose
 * provider gives no answer then (offline, slow) is asked again every step until it does (S8-A179).
 *
 * The app's own saves are not changes: a query that overlapped one is not compared, the values after
 * it become the baseline, and the provider's later date for it is taken in ([OwnSave]).
 *
 * A file that is gone is asked about on (S8-A196): whatever is there under its name later may be
 * another file, so it counts as changed whatever date and size it states.
 */
class OpenFileChangeCheck(
    private val answer: suspend (Uri) -> StatsAnswer,
    private val clock: () -> Long = System::currentTimeMillis,
    private val intervalMs: Long = INTERVAL_MS,
) {

    /** What [watch] saw. */
    enum class Event { CHANGED, GONE }

    /** What a Save about to write in place should do ([changedBeforeSave]). */
    enum class BeforeSave {
        WRITE,

        /** Another version, or another file, is there. */
        CHANGED,

        /** The file was gone, and the provider does not say whether another one is there now. */
        UNSURE,
    }

    /** The app's own saves of one file: how many are running, how many landed, and when the last did. */
    private class Saves {
        val writing = AtomicInteger()
        val landed = AtomicInteger()

        @Volatile var lastAt: Long? = null
    }

    // Per file (S8-A168, F-26): a save to another file says nothing about the one being watched.
    private val savesByFile = ConcurrentHashMap<Uri, Saves>()

    private fun savesOf(uri: Uri): Saves = savesByFile.getOrPut(uri) { Saves() }

    /** The file being watched and the values it is compared with; kept while the app is away. */
    private class Watched(
        val uri: Uri,
        var baseline: DocumentStats,
        var seenSaves: Int,
        var ownSave: OwnSave?,
        /** [watch] has said the file is gone. */
        var gone: Boolean = false,
    ) {
        /** Gone, and no save of ours has written the file since; [landed]: how many have landed by now. */
        fun goneSince(landed: Int): Boolean = gone && landed == seenSaves
    }

    // Only [watch] writes its values, and one runs at a time (the caller cancels the last first);
    // [changedBeforeSave] reads them, and drops it when it sees a change.
    @Volatile private var watched: Watched? = null

    /** Around every save to [uri], so a check of that file never takes it for a change. */
    suspend fun <T> saving(uri: Uri, write: suspend () -> Result<T>): Result<T> {
        val saves = savesOf(uri)
        saves.writing.incrementAndGet()
        try {
            return write().also {
                if (it.isSuccess) {
                    saves.lastAt = clock()
                    saves.landed.incrementAndGet()
                }
            }
        } finally {
            saves.writing.decrementAndGet()
        }
    }

    /**
     * Runs until [uri]'s date or size moves from the values at the open ([Event.CHANGED]), or until
     * the provider says it is gone ([Event.GONE]), and otherwise until cancelled. A provider that does
     * not answer (offline, slow) is asked again on the next step: that is never a delete. Changed at once
     * when the copy read at the open, [readSize] bytes, is not the size the provider states: Drive
     * can state the new version's size while it still hands over its old copy (S8-A46, measured).
     * Null at once when the provider cannot say at the open; no answer at the open is asked again
     * every step, and the first answer is the baseline. On [resume] the values kept for [uri]
     * are used, or, when none are (a change ended the last watch, or the app went away before the
     * first answer), it starts afresh from the values now. After [Event.GONE] the caller resumes:
     * the next event is then [Event.CHANGED], when a file is there again.
     */
    suspend fun watch(uri: Uri, readSize: Long? = null, resume: Boolean = false): Event? {
        val kept = watched?.takeIf { resume && it.uri == uri }
        watched = kept
        val otherSizeAtOpen = kept == null && begin(uri, readSize)
        val state = watched ?: return null
        if (otherSizeAtOpen) {
            watched = null
            savesOf(uri).lastAt = null // as below
            return Event.CHANGED
        }
        var waits = kept == null // back from the background: ask at once
        var goneAnswers = 0
        while (true) {
            if (waits) delay(intervalMs)
            waits = true
            val step = step(state)
            goneAnswers = if (step == Step.GONE) goneAnswers + 1 else 0
            val event = when {
                step == Step.CHANGED -> Event.CHANGED
                goneAnswers >= GONE_AFTER_ANSWERS && !state.goneSince(savesOf(uri).landed.get()) -> Event.GONE
                else -> null
            }
            if (event != null) {
                val saves = savesOf(uri)
                if (event == Event.GONE) {
                    state.gone = true
                    state.seenSaves = saves.landed.get() // only a save after this one brings the file back
                } else {
                    watched = null
                }
                saves.lastAt = null // what is on disk now is not the app's save
                return event
            }
        }
    }

    /**
     * Sets [watched] from the provider's first answer for [uri], asked again every step while it has
     * none. True when that answer states another size than the [readSize] bytes read at the open.
     */
    private suspend fun begin(uri: Uri, readSize: Long?): Boolean {
        val saves = savesOf(uri)
        val savesAtOpen = saves.landed.get()
        // Read before each query, as [step] does: a save of ours that lands while the provider
        // answers is then met as our own save, not as a change.
        var savesBefore = savesAtOpen
        var first = answer(uri)
        while (first == StatsAnswer.Unknown) {
            delay(intervalMs)
            savesBefore = saves.landed.get()
            first = answer(uri)
        }
        val state = start(uri, first, savesBefore)
        watched = state
        // After a save of ours since the open, or during one, the size stated is not the copy read.
        val ownSave = saves.writing.get() > 0 || saves.landed.get() != savesAtOpen
        return state != null && !ownSave && statesOtherSize(state, readSize)
    }

    private fun statesOtherSize(state: Watched, readSize: Long?): Boolean {
        val stated = state.baseline.size
        return readSize != null && stated != null && stated != readSize
    }

    /**
     * S8-A179: one query now, for a Save about to write [uri] in place: whether the file has moved from
     * the values kept for it. The 5 s step leaves a gap, and the query on the way back from the
     * background may not have answered yet. [BeforeSave.WRITE] when [uri] is not being watched, when it
     * has no values yet, and when the provider does not answer within [limitMs]: the Save then goes on
     * as before. Only for a file that was gone is no answer [BeforeSave.UNSURE] (S8-A196). The query
     * runs in [scope], so a provider that never answers cannot hold the Save.
     */
    suspend fun changedBeforeSave(uri: Uri, scope: CoroutineScope, limitMs: Long = SAVE_CHECK_LIMIT_MS): BeforeSave {
        val state = watched?.takeIf { it.uri == uri } ?: return BeforeSave.WRITE
        // Compared on a copy: only [watch] keeps what a query learns (the app's own save, a settled
        // date), so two queries that overlap cannot undo each other's values.
        val copy = Watched(state.uri, state.baseline, state.seenSaves, state.ownSave, state.gone)
        val wasGone = state.goneSince(savesOf(uri).landed.get())
        val step = scope.async { step(copy) }
        val answered = withTimeoutOrNull(limitMs) { step.await() }
        if (answered == null) step.cancel() // the 5 s check asks again; nothing is left waiting
        if (answered == null || answered == Step.NO_ANSWER) {
            return if (wasGone) BeforeSave.UNSURE else BeforeSave.WRITE
        }
        if (answered != Step.CHANGED) return BeforeSave.WRITE
        // As when [watch] sees the change: what is on disk now is not the app's save.
        if (watched === state) watched = null
        savesOf(uri).lastAt = null
        return BeforeSave.CHANGED
    }

    /** The values at the open from the provider's [first] answer, or null when it states neither. */
    private fun start(uri: Uri, first: StatsAnswer, seenSaves: Int): Watched? {
        val saves = savesOf(uri)
        val now = (first as? StatsAnswer.Known)?.stats?.takeIf { it.lastModified != null || it.size != null }
        // A file the app has just written (Save-As): the provider may still move its date for that save.
        val ownSave = now?.size?.let { size -> saves.lastAt?.let { OwnSave(size, it) } }
        return now?.let { Watched(uri, it, seenSaves, ownSave) }
    }

    private enum class Step { SAME, NO_ANSWER, GONE, CHANGED }

    /** One query of the provider, compared with the values kept in [state]. */
    private suspend fun step(state: Watched): Step {
        val saves = savesOf(state.uri)
        val savesBefore = saves.landed.get()
        if (saves.writing.get() > 0) return Step.NO_ANSWER
        val reply = answer(state.uri)
        // A row with neither value says nothing, like no answer at all: asked again next step.
        val now = (reply as? StatsAnswer.Known)?.stats?.takeIf { it.lastModified != null || it.size != null }
        // A save that began or ended while the query ran: its values may be half old, half new.
        val overlapped = saves.writing.get() > 0 || saves.landed.get() != savesBefore
        return when {
            overlapped -> Step.NO_ANSWER
            reply == StatsAnswer.Gone || saysNoFile(state, now) -> Step.GONE
            now == null -> Step.NO_ANSWER
            savesBefore != state.seenSaves -> {
                state.seenSaves = savesBefore
                state.baseline = now
                state.ownSave = now.size?.let { OwnSave(it, clock()) }
                state.gone = false
                Step.SAME
            }
            state.gone -> Step.CHANGED // even with the old values: a moved file keeps its date
            now == state.baseline -> Step.SAME
            settlesOwnSave(state, now) -> {
                state.baseline = now
                state.ownSave = null // settles once: a second move is a change
                saves.lastAt = null
                Step.SAME
            }
            else -> Step.CHANGED
        }
    }

    /**
     * A file-backed provider (Downloads' `raw:` documents) answers for a deleted file with a row of
     * no date and size 0, as java.io.File does for a path that is not there (measured on the
     * emulator, S8-A90). A file that had a date before cannot lose it, so that row says it is gone.
     */
    private fun saysNoFile(state: Watched, now: DocumentStats?): Boolean {
        if (now == null || state.baseline.lastModified == null) return false
        return now.lastModified == null && (now.size ?: 0L) == 0L
    }

    private fun settlesOwnSave(state: Watched, now: DocumentStats): Boolean {
        val old = state.baseline
        return state.ownSave?.settles(old.lastModified, old.size, now.lastModified, now.size, clock()) == true
    }

    companion object {
        const val INTERVAL_MS = 5_000L

        /** How long a Save waits for the provider's answer before it writes anyway. */
        const val SAVE_CHECK_LIMIT_MS = 1_500L

        /** "Gone" answers in a row before the file counts as deleted, so one odd reply is not enough. */
        const val GONE_AFTER_ANSWERS = 2

        /**
         * A document opened through an added folder's tree grant (`tree/<folder>/document/<note>`).
         * Only for these is the size read compared with the size stated at the open: that is
         * Drive's stale-copy case (S8-A46), and another provider may state a size the bytes do not
         * match.
         */
        fun isFolderNote(uri: Uri): Boolean {
            val path = uri.pathSegments
            return uri.scheme == "content" &&
                path.size == TREE_DOCUMENT_SEGMENTS &&
                path[0] == "tree" &&
                path[2] == "document"
        }

        private const val TREE_DOCUMENT_SEGMENTS = 4
    }
}
