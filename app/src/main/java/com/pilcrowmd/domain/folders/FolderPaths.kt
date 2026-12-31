// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

/**
 * S8-A197 (#58): document IDs that are paths, as Android's storage provider makes them: `primary:Notes`
 * holds `primary:Notes/sub/a.md`, and `primary:`, the top of a storage, holds `primary:a.md`.
 */
object FolderPaths {
    /**
     * The path of [documentId] below the folder [folderId] (`sub/a.md`); null when it is not a path below it,
     * also when it steps out of a folder again (`..`).
     */
    fun below(folderId: String, documentId: String): String? = asPrefix(folderId)
        .takeIf { it.isNotEmpty() && documentId.startsWith(it) }
        ?.let { documentId.removePrefix(it) }
        ?.takeIf { path -> path.split('/').none { it.isEmpty() || it == "." || it == ".." } }

    /** The ID of the file at [path] in the folder [folderId]. */
    fun inside(folderId: String, path: String): String = asPrefix(folderId) + path

    private fun asPrefix(folderId: String): String =
        if (folderId.isEmpty() || folderId.endsWith(':') || folderId.endsWith('/')) folderId else "$folderId/"
}
