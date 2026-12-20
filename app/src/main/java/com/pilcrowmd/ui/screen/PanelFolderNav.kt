// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.pilcrowmd.viewmodel.PanelFolderPlace
import com.pilcrowmd.viewmodel.PanelFolderUi

/**
 * S8-A143 T8: the file panel's place inside My folders, kept in the saved state as plain strings (the
 * folder's tree URI, then the subfolder IDs), so a rotation or a restore after process death comes
 * back to the same level.
 */
internal val PanelFolderPlaceSaver: Saver<PanelFolderPlace?, Any> = listSaver(
    save = { place -> place?.let { listOf(it.treeUri.toString()) + it.path }.orEmpty() },
    restore = { saved -> saved.firstOrNull()?.let { PanelFolderPlace(Uri.parse(it), saved.drop(1)) } },
)

/** One level up from [place]; null from the folder itself: back to the list of folders. */
internal fun panelFolderUp(place: PanelFolderPlace): PanelFolderPlace? =
    if (place.path.isEmpty()) null else place.copy(path = place.path.dropLast(1))

/**
 * [place] cut back to the level actually [shown], which is higher than the one asked for when a
 * subfolder has gone meanwhile, so ‹ and Back go up from what is on screen. Unchanged while nothing
 * is shown yet (loading, or a folder that cannot be read).
 */
internal fun panelFolderShownPlace(place: PanelFolderPlace, shown: PanelFolderUi): PanelFolderPlace =
    if (shown is PanelFolderUi.Shown && shown.path != place.path) place.copy(path = shown.path) else place

/**
 * Whether [place] has to be closed because its folder left My folders (removed, or replaced by Find
 * again). [folders] counts only once the folder list is known: before the first answer it is empty,
 * and a restored place must not be dropped for that.
 */
internal fun panelFolderGone(place: PanelFolderPlace?, folders: List<Uri>, foldersKnown: Boolean): Boolean =
    place != null && foldersKnown && place.treeUri !in folders

/**
 * The folder to tick so the panel can show [place]: its own, when the tick is elsewhere (moved on
 * the Files screen while the panel kept its place, or not stored yet after process death); null
 * when there is nothing to do.
 */
internal fun panelFolderToTick(place: Uri?, ticked: Uri?): Uri? = place?.takeIf { it != ticked }

/**
 * S8-A143 T9: the place New file here was opened for, while it still stands. The dialog closes for
 * good when the panel moves to another place (a level gone, the folder removed) or a document starts
 * loading (M-115), so a note is never made anywhere but the level the user was looking at.
 */
internal fun newFileKept(openedFor: PanelFolderPlace?, place: PanelFolderPlace?, loading: Boolean): PanelFolderPlace? =
    openedFor?.takeIf { it == place && !loading }
