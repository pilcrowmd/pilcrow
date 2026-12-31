// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.PanelFavoriteRow

/**
 * S8-A142 T6: the Favorites tab's list, newest added first, no limit. S8-A152: the row of every list:
 * a file icon, "<folder> · opened <time>" (when the file is in Recent; otherwise "<folder> · edited
 * <time>" as before), and the filled star at the end, which removes it from Favorites in one tap. A
 * missing file reads "Can't find this file" and a tap offers Remove, in the shared sheet that says
 * what goes ([fileRemoveNote]); a lost grant reads "needs reopening", as on Recent. S8-A154: a swipe left removes it,
 * with Undo, as on Recent. S8-A197 (#58): the sheet of a missing or lost file also offers Find again.
 */
@Composable
internal fun FavoritesList(state: FilePanelState, actions: FilePanelActions, modifier: Modifier = Modifier) {
    var removing by remember { mutableStateOf<PanelFavoriteRow?>(null) }
    val c = mdColors()
    // S8-A154: a swipe left removes the row from Favorites, with Undo, as on Recent; the file stays.
    SwipeRemoveList(
        rows = state.favoriteRows,
        key = { it.uri },
        stamp = { it.addedAt },
        removedText = R.string.file_panel_removed_favorite,
        onRemove = actions.onRemoveFavorite,
        state = state,
        actions = actions,
        // No buttons on Favorites: nothing to keep the last row or the snackbar clear of.
        buttons = DpSize.Zero,
        modifier = modifier,
    ) { row ->
        PanelRow(
            icon = if (row.missing) Icons.Outlined.ErrorOutline else Icons.Outlined.Description,
            iconTint = if (row.missing) c.error else c.secondaryText,
            name = row.name,
            secondLine = if (row.missing) {
                stringResource(R.string.file_panel_file_missing)
            } else {
                favoriteSecondLine(row, state.lastOpenedOf(row.uri), state.nowMillis)
            },
            onClick = when {
                state.isLoading -> ({}) // a file is still loading: a tap does nothing (S8-A168)
                row.missing -> ({ removing = row })
                row.available -> ({ actions.onOpenRecent(row.uri) })
                // A favorite that lost its grant cannot open: a tap offers Remove, as before the star.
                else -> ({ removing = row })
            },
            dimmed = !row.available || row.missing,
            // S8-A154: Remove from Favorites on long-press and in TalkBack's actions, as the swipe's
            // counterpart (the star has the ⋮'s place, so no ⋮).
            menu = listOf(PanelMenuAction(stringResource(R.string.file_panel_remove_favorite)) { removing = row }),
            star = PanelStar(starred = true) { actions.onRemoveFavorite(row.uri) },
            modifier = Modifier.background(c.primaryBackground),
        )
    }
    removing?.let { row ->
        RemoveSheet(
            title = stringResource(R.string.file_panel_remove_favorite_title, row.name),
            action = stringResource(R.string.file_panel_remove_favorite),
            onRemove = {
                removing = null
                actions.onRemoveFavorite(row.uri)
            },
            onDismiss = { removing = null },
            note = fileRemoveNote(lost = row.missing || !row.available),
            onFindAgain = {
                removing = null
                actions.onFindFileAgain(row.uri)
            }.takeIf { row.missing || !row.available },
        )
    }
}

/**
 * "<folder> · opened 1 hr. ago" when the file is in Recent ([lastOpened]); else "<folder> · edited 1 hr.
 * ago"; without the edited time, the folder alone; without both, when it was added.
 */
@Composable
internal fun favoriteSecondLine(row: PanelFavoriteRow, lastOpened: Long?, nowMillis: Long): String {
    val edited = row.lastModified?.let { panelWhen(it, nowMillis) }
    val opened = lastOpened?.let { panelWhen(it, nowMillis) }
    val line = when {
        opened != null && row.folder != null -> stringResource(
            R.string.file_panel_recent_line_folder,
            row.folder,
            opened,
        )
        opened != null -> stringResource(R.string.file_panel_recent_line, opened)
        edited != null && row.folder != null -> stringResource(
            R.string.file_panel_favorite_line_folder,
            row.folder,
            edited,
        )
        edited != null -> stringResource(R.string.file_panel_favorite_line, edited)
        row.folder != null -> row.folder
        else -> stringResource(R.string.file_panel_favorite_added, panelWhen(row.addedAt, nowMillis))
    }
    return if (row.available) line else stringResource(R.string.welcome_recent_unavailable, line)
}
