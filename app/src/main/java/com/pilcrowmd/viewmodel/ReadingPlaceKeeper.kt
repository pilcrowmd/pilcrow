// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.storage.ScrollAnchor
import com.pilcrowmd.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stores where the reader is in each file (S8-A180). The reader reports its place on every frame of a
 * scroll, and storing one rewrites the whole preferences file, so a place is written once the reports
 * stop, or at once when the app leaves the screen ([write]), another document comes or a load needs
 * the stored place ([writeAndWait]).
 *
 * Main thread only, like the ViewModel that owns it.
 */
internal class ReadingPlaceKeeper(private val storage: StorageManager, private val scope: CoroutineScope) {
    private var unwritten: Pair<Uri, ScrollAnchor>? = null
    private var settle: Job? = null
    private var writing: Job? = null

    /** The reader of [uri] is at [anchor] now. */
    fun moved(uri: Uri, anchor: ScrollAnchor) {
        if (unwritten?.first != uri) write() // the file on screen changed under a place not stored yet
        unwritten = uri to anchor
        settle?.cancel()
        settle = scope.launch {
            delay(READER_SETTLE_MILLIS)
            write()
        }
    }

    /** Store the last place now, if it is not stored yet. A write once begun outlives [scope]: the app may be going. */
    fun write() {
        val (uri, anchor) = unwritten ?: return
        unwritten = null
        writing = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { storage.saveScrollPosition(uri, anchor) }
        }
    }

    /** As [write], and wait until every place reported so far is stored. */
    suspend fun writeAndWait() {
        write()
        writing?.join()
    }
}
