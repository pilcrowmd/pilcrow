// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.net.Uri

/**
 * S8-A197 (#58): the file the app knew as [from] is [to] now, and is called [name]. [from] is the URI
 * exactly as it is stored. The two are the same when only the name is new.
 */
data class FileMove(val from: Uri, val to: Uri, val name: String)

/**
 * This list with each moved row in its old place, changed by [moveRow]. A row whose file is in the list
 * already ([fileKey]) goes instead, and the other row stays as it is.
 */
internal fun <T> List<T>.withMoved(moves: List<FileMove>, uriOf: (T) -> Uri, moveRow: (T, FileMove) -> T): List<T> {
    val moved = moves.associateBy { it.from }
    val listed = filterNot { uriOf(it) in moved }.mapTo(HashSet()) { fileKey(uriOf(it)) }
    return mapNotNull { row ->
        val move = moved[uriOf(row)] ?: return@mapNotNull row
        if (listed.add(fileKey(move.to))) moveRow(row, move) else null
    }
}

/** What is kept per file, moved along. A file that has something of its own under its new URI keeps that. */
internal fun <V> Map<Uri, V>.withMovedKeys(moves: List<FileMove>): Map<Uri, V> {
    val result = LinkedHashMap(this)
    for (move in moves.filter { it.from != it.to }) {
        val value = result.remove(move.from) ?: continue
        result.putIfAbsent(move.to, value)
    }
    return result
}
