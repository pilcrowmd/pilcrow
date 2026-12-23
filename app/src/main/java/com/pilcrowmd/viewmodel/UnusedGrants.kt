// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import android.provider.DocumentsContract
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/**
 * Gives a file's own access permission back to Android once the app has no more use for it (S8-A180). Every
 * file opened through a picker brings one that lasts, and Android keeps a limited number for an app: past
 * it the oldest ones go without a word, which are the folders of My folders and the first favorites.
 *
 * [uses] are the places a file can be in use: Recent, Favorites, the open document and the like. A file
 * that was in one of them and is now in none has left. It is looked at again [SETTLE_MS] later, because one
 * step for the user can be two writes (a favorite is removed and added again to move it). A file with
 * unsaved text or a save still kept for it stays, since both need the file, and is looked at again the next
 * time a use changes.
 *
 * Never a folder's permission: a file opened from a folder has none of its own, and the folder's belongs
 * to My folders. Files that left before the app started are not looked for.
 */
internal class UnusedGrants(
    private val files: FileRepository,
    private val drafts: DraftRepository,
    private val uses: List<Flow<Set<Uri>>>,
) {
    /** Runs until it is cancelled. */
    suspend fun watch() {
        var used = emptySet<Uri>()
        val left = LinkedHashSet<Uri>()
        combine(uses) { sets -> sets.flatMapTo(HashSet()) { it } as Set<Uri> }.collectLatest { now ->
            left += (used - now).filterNot(DocumentsContract::isTreeUri)
            left -= now
            used = now
            if (left.isEmpty()) return@collectLatest
            delay(SETTLE_MS)
            for (uri in left.toList()) {
                if (isKept(uri)) continue
                files.releasePersistableUriPermission(uri)
                left -= uri
            }
        }
    }

    private suspend fun isKept(uri: Uri): Boolean {
        val slots = files.strandedSlots().getOrNull() ?: return true // not known: keep the permission
        return slots.any { it.uri == uri } || drafts.list().any { it.uri == uri }
    }

    companion object {
        const val SETTLE_MS = 1_000L
    }
}
