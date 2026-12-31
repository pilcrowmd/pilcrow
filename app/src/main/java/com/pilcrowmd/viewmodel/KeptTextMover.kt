// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.fileKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * S8-A197 (#58): kept unsaved text goes along with a file that moved, only when the file in the new place
 * still has exactly the text the edits were typed on. Otherwise it stays where it is and is offered under
 * "Recover unsaved files". No file is written.
 *
 * Text of a file in [inUse] (open, being opened or asked about) stays too: `DraftKeeper` looks after that,
 * and a draft put under it now could be typed over unseen.
 */
internal class KeptTextMover(
    private val files: FileRepository,
    private val drafts: DraftRepository,
    private val cpu: CoroutineDispatcher,
    private val inUse: () -> Set<Uri>,
) {
    suspend fun follow(moves: List<FileMove>) {
        val stored = drafts.list().associateBy { it.uri }.toMutableMap()
        for (move in moves) {
            val info = stored[move.from] ?: continue
            val free = move.to !in stored && !usesOneOf(move)
            if (free && hasText(move.to, info.baseline) && copy(move, info.baseline)) {
                stored[move.to] = info
                // Opened while this ran: it may not have seen the draft, so the old copy stays as well.
                if (!usesOneOf(move)) drafts.delete(move.from)
            }
        }
    }

    // Reading the file can take long: whether it was opened or got a draft meanwhile is asked last. The kept
    // text goes only if it was typed on the text just [checked].
    private suspend fun copy(move: FileMove, checked: String): Boolean {
        val draft = drafts.read(move.from)?.takeIf { it.baseline == checked }?.copy(uri = move.to) ?: return false
        val free = drafts.read(move.to) == null && !usesOneOf(move)
        return free && drafts.write(draft).isSuccess
    }

    private suspend fun hasText(uri: Uri, print: String): Boolean {
        val text = files.readFile(uri).getOrNull()?.takeIf { it.isUtf8 }?.content ?: return false
        return withContext(cpu) { ByteFingerprint.of(text.replace("\r\n", "\n")) } == print
    }

    private fun usesOneOf(move: FileMove): Boolean {
        val open = inUse().mapTo(HashSet(), ::fileKey)
        return fileKey(move.from) in open || fileKey(move.to) in open
    }
}
