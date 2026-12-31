// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import android.provider.DocumentsContract
import com.pilcrowmd.domain.folders.FolderPaths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** S8-A197: the folders Find again replaced, whose access is given back once no file needs it. */
interface ReplacedFolders {
    /** Those whose files have been moved to the folder found, and whose access may still be held. */
    val replacedFolders: Flow<Set<Uri>> get() = flowOf(emptySet())

    /**
     * Gives back the access to [treeUri] unless a file still needs it: one of [open], the documents in use on
     * screen, or one the app remembers. The latter does not when the file, or the whole folder, is gone; a
     * provider that does not answer (a cloud folder, offline) has not said so, and the access stays.
     */
    suspend fun giveBackIfUnused(treeUri: Uri, open: Set<Uri>) {}

    /** Nothing was ever replaced: for a ViewModel built without folders. */
    object None : ReplacedFolders
}

/** Whether [uri] is a file opened through the folder [treeUri], or that folder. */
internal fun isInTree(uri: Uri, treeUri: Uri): Boolean = uri.authority == treeUri.authority &&
    DocumentsContract.isTreeUri(uri) &&
    runCatching { DocumentsContract.getTreeDocumentId(uri) == DocumentsContract.getTreeDocumentId(treeUri) }
        .getOrDefault(false)

/**
 * Where the file [uri] of the folder [old] may be in the folder [picked]: the document IDs to ask for, the
 * likelier first. The same ID is the same file, for a provider whose IDs do not change and for a folder
 * picked that holds the old one. Else the same path below the folder, when the ID is a path. Nothing for a
 * file that is not in [old].
 */
internal fun placesIn(old: Uri, picked: Uri, uri: Uri): List<String> {
    if (uri.authority != old.authority || picked.authority != old.authority) return emptyList()
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return emptyList()
    val below = FolderPaths.below(DocumentsContract.getTreeDocumentId(old), id)
    if (below == null && !isInTree(uri, old)) return emptyList()
    val samePath = below?.let { FolderPaths.inside(DocumentsContract.getTreeDocumentId(picked), it) }
    return listOfNotNull(id, samePath).distinct()
}
