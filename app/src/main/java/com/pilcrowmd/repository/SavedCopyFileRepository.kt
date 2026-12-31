// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/**
 * [inner], which knows files, plus the app's own saved copies (S8-A210), read by [SavedCopy.address]. A copy
 * can only be read: a save to one is refused here, whoever asks for it. It has no permission of its own,
 * which is [inner]'s answer for every address it does not know, so a copy always opens read-only.
 */
class SavedCopyFileRepository(internal val inner: FileRepository, private val copies: SavedCopyFiles) :
    FileRepository by inner {

    override suspend fun readFile(uri: Uri): Result<FileText> {
        if (!SavedCopy.isAddress(uri)) return inner.readFile(uri)
        return withContext(Dispatchers.IO) {
            copies.read(uri)?.let { (copy, bytes) -> Result.success(decodeUtf8(bytes).copy(savedCopy = copy)) }
                ?: Result.failure(FileNotFoundException("no such saved copy"))
        }
    }

    override suspend fun displayName(uri: Uri): String =
        if (SavedCopy.isAddress(uri)) uri.pathSegments.getOrNull(1).orEmpty() else inner.displayName(uri)

    override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = if (SavedCopy.isAddress(uri)) {
        Result.failure(IOException("a saved copy is never written to"))
    } else {
        inner.saveFile(uri, content)
    }
}
