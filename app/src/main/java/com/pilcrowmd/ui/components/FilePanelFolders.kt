// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.FolderRowUi

/**
 * S8-A143 T7: the My folders tab's list, in the order the folders were added. Each row reads
 * "<storage> · <N> files"; the count shows once it is known and the row never waits for it. A tap
 * opens the folder. Long-press (S8-A154: no ⋮ any more; a swipe left removes, with Undo) offers
 * Remove from My folders, which asks in the shared sheet
 * that says the folder and its files stay. A folder that lost its grant (the lost-folder row of the
 * Files screen) is dimmed and reads "Can't open this folder"; a tap opens its menu, which offers
 * Find again and Remove from My folders.
 */
@Composable
internal fun FoldersList(
    state: FilePanelState,
    actions: FilePanelActions,
    buttons: DpSize,
    modifier: Modifier = Modifier,
) {
    var removing by remember { mutableStateOf<FolderRowUi?>(null) }
    val c = mdColors()
    // S8-A154: a swipe left removes the folder from My folders, with Undo, as on Recent. The folder's
    // permission is let go only when the snackbar ends without Undo, so Undo needs no new grant.
    SwipeRemoveList(
        rows = state.folderRows,
        key = { it.treeUri },
        stamp = { null }, // a folder row has no time of its own
        removedText = R.string.file_panel_removed_folder,
        onRemove = actions.onRemoveFolder,
        state = state,
        actions = actions,
        modifier = modifier,
        buttons = buttons,
    ) { row ->
        PanelRow(
            icon = if (row.available) Icons.Outlined.Folder else Icons.Outlined.FolderOff,
            name = row.name,
            secondLine = folderSecondLine(row, state.folderCounts[row.treeUri]),
            onClick = if (row.available) ({ actions.onOpenFolder(row.treeUri) }) else null,
            dimmed = !row.available,
            menu = listOfNotNull(
                if (!row.available) {
                    PanelMenuAction(stringResource(R.string.files_find_again)) {
                        actions.onFindFolderAgain(row.treeUri)
                    }
                } else {
                    null
                },
                PanelMenuAction(stringResource(R.string.file_panel_remove_folder)) { removing = row },
            ),
            // S8-A154: no ⋮; Remove is the swipe, and the menu stays on long-press (a lost folder's tap
            // opens it too) and in TalkBack's actions.
            moreButton = false,
            modifier = Modifier.background(c.primaryBackground),
        )
    }
    removing?.let { row ->
        RemoveSheet(
            title = stringResource(R.string.file_panel_remove_folder_title, row.name),
            action = stringResource(R.string.file_panel_remove_folder),
            note = stringResource(R.string.file_panel_remove_folder_note),
            onRemove = {
                removing = null
                actions.onRemoveFolder(row.treeUri)
            },
            onDismiss = { removing = null },
        )
    }
}

/**
 * "<where> · <storage> · <N> files", each part only when known. <where> is the grey suffix of the
 * Files screen (P15), present only when two added folders share a name. A lost folder says so instead
 * of its count.
 */
@Composable
private fun folderSecondLine(row: FolderRowUi, count: Int?): String {
    val last = when {
        !row.available -> stringResource(R.string.file_panel_folder_unavailable)
        count != null -> pluralStringResource(R.plurals.file_panel_folder_files, count, count)
        else -> null
    }
    // A folder at the top of a volume or in another app has that same place as its storage: said once.
    return listOfNotNull(row.suffix?.takeIf { it != row.storage }, row.storage, last).joinToString(" · ")
}
