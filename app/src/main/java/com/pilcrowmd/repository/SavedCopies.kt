// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import android.util.Log
import com.pilcrowmd.storage.StorageManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * S8-A210: which notes the app keeps a copy of. Most apps lend a file once, and the loan ends when the note
 * closes; the copy is what its row in Recent opens from then on.
 *
 * A copy belongs to one row of Recent and never outlives it. It is also gone once the app has lasting access
 * to the original. Nothing here ever fails for the caller or tells the user anything: without a copy the row
 * is what it always was. Neither the text nor the name of a note may reach the log.
 */
class SavedCopies(
    private val copies: SavedCopyFiles,
    private val storage: StorageManager,
    private val files: FileRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    // One change at a time, so a copy just written is never taken for one that has lost its row.
    private val lock = Mutex()
    private val keys = MutableStateFlow<Set<String>?>(null)

    /** The [SavedCopyFiles.keyOf] of every note with a copy, once the folder has been looked at. */
    val held: Flow<Set<String>> = keys.onStart { if (keys.value == null) change {} }.filterNotNull()

    /** The copy of the note at [original], or null. */
    suspend fun copyOf(original: Uri): SavedCopy? = withContext(io) { copies.find(original) }

    /**
     * Keep [file], just read from [note] and in Recent under [name], in place of any older copy of it. A note
     * another app hands over again under a new address, with the same name and bytes, takes the older row's
     * place. No copy is kept of a large note, with the setting off or on a full disk, and then an older one goes
     * too: it is not the text the user saw last. Goes on when the caller is cancelled: Back may close the app
     * right away.
     */
    suspend fun keep(note: Uri, name: String, file: FileText) = change {
        val copy = SavedCopy(note, name, now())
        val bytes = if (storage.keepCopies.first()) file.bytesForCopy() else null
        var kept = false
        try {
            if (bytes != null && storage.recentFiles.first().any { it.uri == note }) {
                copies.write(copy, bytes)
                kept = true
            }
        } finally {
            if (!kept) copies.delete(SavedCopyFiles.keyOf(note))
        }
        if (bytes == null || !kept) return@change
        for (twin in copies.twinsOf(copy, bytes)) {
            storage.removeRecent(twin)
            copies.delete(SavedCopyFiles.keyOf(twin))
        }
    }

    /**
     * At each of [changes]: remove every copy with no row in Recent, or whose original the app can open for good;
     * with the setting off, all of them.
     */
    suspend fun tidyAt(changes: Flow<Any?>) = changes.conflate().collect { change { tidy() } }

    /**
     * S8-A211, the switch in Settings: off, every copy goes at once; on, the next note another app lends gets
     * one. The choice is stored first, so if the app ends in between, the next start removes the rest.
     */
    suspend fun setKept(kept: Boolean) = change {
        storage.setKeepCopies(kept)
        tidy()
    }

    private suspend fun tidy() {
        copies.sweep()
        (copies.keys() - needed()).forEach(copies::delete)
    }

    /**
     * Whether a new start may reopen the copy at [address]: not when its row left Recent just before the app
     * ended. The copy may still be there then, and reopening it would put the row back.
     */
    suspend fun mayReopen(address: Uri): Boolean =
        withContext(io) { lock.withLock { SavedCopyFiles.keyIn(address) in needed() } }

    /**
     * The keys of the copies there are that have a row in Recent and an original the app cannot open for good.
     * None with the setting off.
     */
    private suspend fun needed(): Set<String> {
        val stored = copies.keys()
        if (stored.isEmpty() || !storage.keepCopies.first()) return emptySet()
        return storage.recentFiles.first().map { it.uri }
            .filter { SavedCopyFiles.keyOf(it) in stored && !files.hasPersistedPermission(it) }
            .mapTo(HashSet(), SavedCopyFiles::keyOf)
    }

    @Suppress("TooGenericExceptionCaught") // a full disk, a store that cannot be read: reading goes on without a copy
    private suspend fun change(block: suspend () -> Unit) = withContext(NonCancellable + io) {
        lock.withLock {
            try {
                block()
            } catch (e: Exception) {
                Log.w("SavedCopies", "a saved copy could not be changed: ${e.javaClass.simpleName}")
            }
            keys.value = copies.keys()
        }
    }
}
