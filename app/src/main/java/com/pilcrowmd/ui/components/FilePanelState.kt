// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.storage.PanelButton
import com.pilcrowmd.storage.fileKey
import com.pilcrowmd.viewmodel.FolderMessage
import com.pilcrowmd.viewmodel.FolderRowUi
import com.pilcrowmd.viewmodel.NewNoteState
import com.pilcrowmd.viewmodel.PanelFavoriteRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import com.pilcrowmd.viewmodel.PanelRecentRow

/**
 * What the file panel shows besides the selected tab (S8-A142). Every default is the empty panel, so
 * a caller passes only what it has.
 */
data class FilePanelState(
    val recentRows: List<PanelRecentRow> = emptyList(),
    val favoriteUris: FavoriteSet = FavoriteSet.EMPTY,
    /** S8-A142 T6: the Favorites tab, newest added first. */
    val favoriteRows: List<PanelFavoriteRow> = emptyList(),
    /** M-115, as on Welcome: a restore is in flight, so nothing may open or create a document. */
    val isLoading: Boolean = false,
    val loadErrorMessage: String? = null,
    /** S8-A148 T13, as on Welcome: the last file was not reopened because its last open never finished. */
    val notReopenedMessage: String? = null,
    val showRatingCard: Boolean = false,
    val showUpdateNote: Boolean = false,
    /** S8-A143 T7: the My folders tab, in the order added. */
    val folderRows: List<FolderRowUi> = emptyList(),
    /** S8-A143 T7: each folder's note count, once counted; a folder with none shows without it. */
    val folderCounts: Map<Uri, Int> = emptyMap(),
    /** S8-A143 T7: a refused folder pick (already listed, not a folder, no access), shown, then cleared. */
    val folderMessage: FolderMessage? = null,
    /** S8-A143 T8: the folder open in My folders, at the level shown; null: the list of folders. */
    val openFolder: PanelFolderUi? = null,
    /** S8-A143 T8: the open folder's name, for the path bar while its listing is not in yet. */
    val openFolderName: String? = null,
    /** S8-A143 T9: the open folder's grant includes write, so + makes a new file in it. */
    val openFolderWritable: Boolean = false,
    /** S8-A143 T9: the New file here dialog is up, and where its file stands. */
    val newFileOpen: Boolean = false,
    val newNote: NewNoteState = NewNoteState.Idle,
    /** S8-A152: the swipe hint has never been shown; it shows once a list (S8-A154: any tab) has a row. */
    val swipeHintPending: Boolean = false,
    /** S8-A174: the buttons tapped at least once; they show no label. Null: not known yet, so no label shows. */
    val tappedButtons: Set<PanelButton>? = emptySet(),
    /** "Now" for the rows' relative times; fixed in tests and goldens. */
    val nowMillis: Long = System.currentTimeMillis(),
)

/** What the file panel's rows, menus and sheets ask the caller to do (S8-A142). */
data class FilePanelActions(
    val onOpenSettings: () -> Unit = {},
    val onOpenRecent: (Uri) -> Unit = {},
    val onRemoveRecent: (Uri) -> Unit = {},
    val onAddFavorite: (Uri, String) -> Unit = { _, _ -> },
    val onRemoveFavorite: (Uri) -> Unit = {},
    /** S8-A197 (#58): a lost row's file is to be shown to the app again. */
    val onFindFileAgain: (Uri) -> Unit = {},
    val onNewFile: () -> Unit = {},
    val onOpenFile: () -> Unit = {},
    val onOpenAnyFile: () -> Unit = {},
    val onRatingNotNow: () -> Unit = {},
    val onRatingRate: () -> Unit = {},
    val onDismissUpdateNote: () -> Unit = {},
    /** S8-A143 T7: My folders. */
    val onOpenFolder: (Uri) -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRemoveFolder: (Uri) -> Unit = {},
    val onFindFolderAgain: (Uri) -> Unit = {},
    val onFolderMessageShown: () -> Unit = {},
    /** S8-A143 T8: inside a folder. */
    val onOpenSubfolder: (String) -> Unit = {},
    val onFolderUp: () -> Unit = {},
    val onOpenNote: (Uri) -> Unit = {},
    val onFindOpenFolderAgain: () -> Unit = {},
    val onRemoveOpenFolder: () -> Unit = {},
    /** S8-A143 T9: New file here. */
    val onNewFileHere: () -> Unit = {},
    val onCreateNote: (String) -> Unit = {},
    val onNewNoteEdited: () -> Unit = {},
    val onNewFileDismiss: () -> Unit = {},
    /** S8-A152: the swipe hint has shown; never again. */
    val onSwipeHintShown: () -> Unit = {},
    /** S8-A174: a panel button was tapped; its label goes from the next time the panel shows. */
    val onButtonTapped: (PanelButton) -> Unit = {},
)

/**
 * S8-A152: when the file [uri] names was last opened, from the Recent list, matched by file ([fileKey]) so
 * a note's tree URI finds the picker's document URI of the same file; null when it is not there.
 */
internal fun FilePanelState.lastOpenedOf(uri: Uri): Long? {
    val key = fileKey(uri)
    return recentRows.firstOrNull { fileKey(it.uri) == key }?.lastOpened
}
