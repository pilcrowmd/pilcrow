// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.domain.folders.FolderEntry

/**
 * S8-A143 T8: where the file panel is inside My folders: the added folder [treeUri] and the document
 * IDs of the subfolders opened below it, outermost first ([path] empty: the folder itself).
 */
data class PanelFolderPlace(val treeUri: Uri, val path: List<String> = emptyList())

/** One row inside a folder of the file panel: its subfolders first, then its notes (L5). */
sealed interface PanelFolderRow {
    val documentId: String
    val name: String

    /** A subfolder; [noteCount] counts its notes and those below it, [marked]: any of them is new or changed. */
    data class Folder(
        override val documentId: String,
        override val name: String,
        val noteCount: Int,
        val marked: Boolean,
    ) : PanelFolderRow

    /** A note; [lastModified] is the provider's date, null when it gives none; [marked]: new or changed. */
    data class Note(
        override val documentId: String,
        override val name: String,
        val uri: Uri,
        val lastModified: Long?,
        val marked: Boolean,
    ) : PanelFolderRow
}

/** What the file panel shows inside a folder. */
sealed interface PanelFolderUi {
    data object Loading : PanelFolderUi

    /** The folder lost its grant or cannot be read (F4): Find again or Remove. */
    data object Unavailable : PanelFolderUi

    /**
     * The level shown. [names] is the path bar, the added folder's name first; [path] the subfolder
     * IDs actually opened, which is shorter than the one asked for when a subfolder has gone meanwhile.
     */
    data class Shown(
        val names: List<String>,
        val path: List<String>,
        val rows: List<PanelFolderRow>,
        /** S8-A143 T9: the document ID of the level shown, where New file here makes its note. */
        val folderId: String = "",
    ) : PanelFolderUi
}

/**
 * The level of [place] in [listing], the listing of the ticked folder. Loading while that listing is
 * of another folder or not in yet. A subfolder in the path that is no longer in the tree ends the
 * path there, so the panel shows the deepest level that still exists. [noteUri] gives a note's URI.
 */
fun panelFolderUi(
    place: PanelFolderPlace,
    tickedFolder: Uri?,
    listing: ListingUi,
    noteUri: (String) -> Uri,
): PanelFolderUi {
    if (tickedFolder != place.treeUri) return PanelFolderUi.Loading
    return when (listing) {
        is ListingUi.Loaded -> shownLevel(listing, place.path, noteUri)
        ListingUi.Unavailable -> PanelFolderUi.Unavailable
        ListingUi.Loading, ListingUi.NoFolders -> PanelFolderUi.Loading
    }
}

private fun shownLevel(listing: ListingUi.Loaded, path: List<String>, noteUri: (String) -> Uri): PanelFolderUi.Shown {
    var folder: FolderEntry = listing.root
    val names = mutableListOf(folder.name)
    val opened = mutableListOf<String>()
    for (id in path) {
        folder = folder.folders.firstOrNull { it.documentId == id } ?: break
        names += folder.name
        opened += id
    }
    val subfolders = folder.folders.distinctBy { it.documentId }.map {
        PanelFolderRow.Folder(it.documentId, it.name, it.noteCount, (listing.counts[it.documentId] ?: 0) > 0)
    }
    // A provider may list one document twice in a folder (Drive): shown once, as in the Files list.
    val notes = folder.notes.distinctBy { it.documentId }.map {
        val marked = it.documentId in listing.marks
        PanelFolderRow.Note(it.documentId, it.name, noteUri(it.documentId), it.lastModified, marked)
    }
    return PanelFolderUi.Shown(names, opened, subfolders + notes, folder.documentId)
}
