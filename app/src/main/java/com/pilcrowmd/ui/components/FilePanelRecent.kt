// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.PanelRecentRow

/**
 * S8-A142 T4: the Recent tab's list, newest first. Long-press offers Remove from Recent, which asks
 * first, in a sheet that says the file stays on the device. A row that lost its grant is dimmed and
 * says "needs reopening", as on Welcome; it cannot be opened or starred, only removed (a tap opens its
 * menu). T5: a row whose file the provider says is gone reads "Can't find this file" (a different
 * cause from the lost grant, so a different text), and a tap on it offers Remove.
 *
 * S8-A152: the star at the row's end adds or removes the file from Favorites in one tap. A swipe left
 * removes the row at once, with Undo in a snackbar; the removal is written only when the snackbar
 * goes without Undo (or the list leaves the screen), so Undo needs nothing stored back. The first
 * time ever the list has a row, the top row nudges left and back and a tip says the swipe exists.
 * The last row and the Browse all files line scroll clear of the tab's [buttons].
 */
@Composable
internal fun RecentList(
    state: FilePanelState,
    actions: FilePanelActions,
    buttons: DpSize,
    modifier: Modifier = Modifier,
) {
    var removing by remember { mutableStateOf<PanelRecentRow?>(null) }
    SwipeRemoveList(
        rows = state.recentRows,
        key = { it.uri },
        stamp = { it.lastOpened },
        removedText = R.string.file_panel_removed_recent,
        onRemove = actions.onRemoveRecent,
        state = state,
        actions = actions,
        modifier = modifier,
        buttons = buttons,
        // S8-A157: "Browse all files" after the last row (it was the foot of the + sheet); off while a
        // restore runs, as the rows are.
        footer = if (state.isLoading) null else ({ BrowseAllFiles(actions.onOpenAnyFile, TextAlign.Start) }),
    ) { row ->
        RecentRow(row, state, actions, onAskRemove = { removing = row })
    }
    removing?.let { row ->
        RemoveSheet(
            title = stringResource(R.string.file_panel_remove_recent_title, row.name),
            action = stringResource(R.string.welcome_recent_remove_description),
            onRemove = {
                removing = null
                actions.onRemoveRecent(row.uri)
            },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun RecentRow(row: PanelRecentRow, state: FilePanelState, actions: FilePanelActions, onAskRemove: () -> Unit) {
    val c = mdColors()
    val starred = row.uri in state.favoriteUris
    PanelRow(
        // T5: the provider says the file is gone. A tap offers Remove (spec "Missing file").
        icon = if (row.missing) Icons.Outlined.ErrorOutline else Icons.Outlined.Description,
        iconTint = if (row.missing) c.error else c.secondaryText,
        name = row.name,
        secondLine = if (row.missing) {
            stringResource(R.string.file_panel_file_missing)
        } else {
            recentSecondLine(row, state.nowMillis)
        },
        onClick = when {
            state.isLoading -> ({}) // a file is still loading: a tap does nothing (S8-A168)
            row.missing -> onAskRemove
            row.available -> ({ actions.onOpenRecent(row.uri) })
            else -> null
        },
        dimmed = !row.available || row.missing,
        menu = listOf(PanelMenuAction(stringResource(R.string.welcome_recent_remove_description), onAskRemove)),
        // A row that lost its grant, or whose file is gone, cannot be starred: Favorites relies on the
        // grant (FavoritesStore) and a missing file has nothing to star. Already starred, it can be un-starred.
        star = if (starred || (row.available && !row.missing)) {
            PanelStar(starred) {
                if (starred) actions.onRemoveFavorite(row.uri) else actions.onAddFavorite(row.uri, row.name)
            }
        } else {
            null
        },
        modifier = Modifier.background(c.primaryBackground),
    )
}

@Composable
private fun recentSecondLine(row: PanelRecentRow, nowMillis: Long): String {
    val ago = panelAgo(row.lastOpened, nowMillis)
    val line = if (row.folder != null) {
        stringResource(R.string.file_panel_recent_line_folder, row.folder, ago)
    } else {
        stringResource(R.string.file_panel_recent_line, ago)
    }
    return if (row.available) line else stringResource(R.string.welcome_recent_unavailable, line)
}

/**
 * The confirm sheet for every "Remove from …" of the panel. The spec's promise is the body line
 * ([note]): removing never deletes the file (or the folder) from the device.
 */
@Composable
internal fun RemoveSheet(
    title: String,
    action: String,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    note: String = stringResource(R.string.file_panel_remove_note),
) {
    PanelSheet(onDismiss = onDismiss) {
        val c = mdColors()
        Text(
            text = title,
            color = c.primaryText,
            fontSize = 17.sp,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = note,
            color = c.secondaryText,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.file_panel_cancel), color = c.accent) }
            TextButton(onClick = onRemove) { Text(action, color = c.accent) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PanelSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val c = mdColors()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = c.secondarySurface,
        contentColor = c.primaryText,
        scrimColor = c.scrimOverlay,
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) },
    ) {
        Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) { content() }
    }
}
