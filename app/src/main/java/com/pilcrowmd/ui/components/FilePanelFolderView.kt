// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi

/**
 * S8-A143 T8: one level of an added folder, inside the My folders tab (the bottom bar stays). On top
 * the path ("Notes › Work") with ‹ up a level; then the subfolders, each with its note count, then
 * the notes with their edited date. One accent dot marks a note that is new or changed, and a
 * subfolder that holds one. S8-A152: a note's star adds it to Favorites or removes it, one tap; its
 * second line says "opened <time>" once the file is in Recent, else its edited date. A subfolder has
 * no star. A folder that cannot be read offers Find again and Remove, as in Files.
 */
@Composable
internal fun FolderView(
    folder: PanelFolderUi,
    state: FilePanelState,
    actions: FilePanelActions,
    clearance: Dp,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        PathBar(
            names = (folder as? PanelFolderUi.Shown)?.names ?: listOfNotNull(state.openFolderName),
            actions = actions,
        )
        // T9: why New file here is off.
        if (folder is PanelFolderUi.Shown && !state.openFolderWritable) {
            Text(
                text = stringResource(R.string.file_panel_read_only),
                color = mdColors().secondaryText,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (folder) {
                PanelFolderUi.Loading -> LoadingItem()
                PanelFolderUi.Unavailable -> UnavailableItem(
                    onFindAgain = actions.onFindOpenFolderAgain,
                    onRemove = actions.onRemoveOpenFolder,
                )
                is PanelFolderUi.Shown -> if (folder.rows.isEmpty()) {
                    // S8-A157: no "Tap +" any more; the labelled New file here button says it.
                    Text(
                        text = stringResource(R.string.file_panel_empty_folder),
                        // Centred in the room above the button, which a long label can make wide and tall.
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(start = 32.dp, end = 32.dp, bottom = clearance),
                        color = mdColors().secondaryText,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    // Keyed on the level, so each one starts at its top, not where the last was scrolled.
                    key(folder.path) { FolderRows(folder.rows, state, actions, clearance) }
                }
            }
        }
    }
}

/**
 * ‹ up a level, and the path from the added folder down, its last part (where the panel is) a heading.
 * S8-A154: the whole row is the one tap target for up (at least 48 dp tall, with a ripple), and a thin
 * line under it, as under the top bar.
 */
@Composable
private fun PathBar(names: List<String>, actions: FilePanelActions) {
    val c = mdColors()
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = actions.onFolderUp)
                .padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.file_panel_up),
                tint = c.primaryText,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = names.joinToString(" › "),
                color = c.primaryText,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        HorizontalDivider(thickness = 1.dp, color = c.secondaryText.copy(alpha = DIVIDER_ALPHA))
    }
}

/** Keyed by kind too: a provider could give a folder and a file one ID. */
private val PanelFolderRow.key: String
    get() = (if (this is PanelFolderRow.Folder) "f:" else "n:") + documentId

/**
 * S8-A212: when rows come or go, [list] keeps the row it shows first in its place. Right at the top that would
 * put a new first row ([firstKey]) out of sight, so there it stays at the top. Runs before the new rows are laid
 * out, so [list] still says where it was.
 */
@Composable
private fun StayAtTop(list: LazyListState, firstKey: String) {
    val shown = remember { arrayOf(firstKey) }
    SideEffect {
        val atTop = !list.canScrollBackward && !list.isScrollInProgress
        if (shown[0] != firstKey && atTop) list.requestScrollToItem(0)
        shown[0] = firstKey
    }
}

@Composable
private fun FolderRows(rows: List<PanelFolderRow>, state: FilePanelState, actions: FilePanelActions, clearance: Dp) {
    val list = rememberLazyListState()
    StayAtTop(list, rows.first().key)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = clearance)) {
        items(rows, key = { it.key }) { row ->
            when (row) {
                is PanelFolderRow.Folder -> PanelRow(
                    icon = Icons.Outlined.Folder,
                    name = row.name,
                    secondLine = pluralStringResource(R.plurals.file_panel_folder_files, row.noteCount, row.noteCount),
                    onClick = { actions.onOpenSubfolder(row.documentId) },
                    menu = null,
                    marked = row.marked,
                )
                is PanelFolderRow.Note -> PanelRow(
                    icon = Icons.Outlined.Description,
                    name = row.name,
                    secondLine = noteSecondLine(row, state),
                    // A file is still loading: a tap does nothing (S8-A168).
                    onClick = if (state.isLoading) ({}) else ({ actions.onOpenNote(row.uri) }),
                    marked = row.marked,
                    menu = null,
                    star = (row.uri in state.favoriteUris).let { starred ->
                        PanelStar(starred) {
                            if (starred) actions.onRemoveFavorite(row.uri) else actions.onAddFavorite(row.uri, row.name)
                        }
                    },
                )
            }
        }
    }
}

/** "Opened 2 hr. ago" once the note is in Recent, else "Edited <date>", else nothing. */
@Composable
private fun noteSecondLine(row: PanelFolderRow.Note, state: FilePanelState): String {
    val opened = state.lastOpenedOf(row.uri)
    return when {
        opened != null -> stringResource(R.string.file_panel_recent_line, panelWhen(opened, state.nowMillis))
        else -> row.lastModified?.let { editedLine(it, state.nowMillis) }.orEmpty()
    }
}

@Composable
private fun editedLine(lastModified: Long, nowMillis: Long): String =
    stringResource(R.string.file_panel_favorite_line, panelWhen(lastModified, nowMillis))
