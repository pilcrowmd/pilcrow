// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.mdColors

/**
 * S8-A142 T4: the one row shape of the file panel (spec: icon, name, second line, ⋮; long-press is
 * the same as ⋮). The ⋮ is a real button labelled with the file's name for TalkBack; long-press is a
 * shortcut for it, never the only way in. The row owns its ⋮ menu, anchored at the ⋮ button and
 * drawn in the token colours; the menu closes before an item's action runs. [onClick] null: the row
 * cannot be opened (a lost folder), so a tap opens the menu instead. S8-A168: while a file is loading,
 * every file row (Recent, Favorites, a note in a folder) passes an [onClick] that does nothing, so a
 * tap then opens no menu and no Remove sheet. S8-A143
 * T8: [menu] null: the row has no ⋮ and no long-press (a subfolder); [marked]: one accent dot after
 * the name for a new or changed note, which TalkBack reads as "new or changed". S8-A145 T12: the
 * same [menu] items are the row's TalkBack custom actions, so the long-press menu is in TalkBack's
 * actions list on the row itself, not only behind the ⋮. S8-A152: [star], when given, is a one-tap
 * favourite toggle at the row's end (outline: add, filled accent: remove) and takes the ⋮'s place; the
 * row's other [menu] items stay on long-press and in TalkBack's actions. S8-A154: without [moreButton]
 * (a My folders row, removed by a swipe) there is no ⋮ either; the menu stays the same way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Suppress("LongParameterList") // the spec's row parts, each a plain value; a holder would only rename them
@Composable
fun PanelRow(
    icon: ImageVector,
    name: String,
    secondLine: String,
    onClick: (() -> Unit)?,
    menu: List<PanelMenuAction>?,
    modifier: Modifier = Modifier,
    iconTint: Color = mdColors().secondaryText,
    dimmed: Boolean = false,
    marked: Boolean = false,
    star: PanelStar? = null,
    moreButton: Boolean = true,
) {
    val c = mdColors()
    val hasMenu = !menu.isNullOrEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    val nameColor = if (dimmed) c.secondaryText.copy(alpha = DISABLED_ACTION_ALPHA) else c.primaryText
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics {
                if (!menu.isNullOrEmpty()) {
                    customActions = menu.map { item ->
                        CustomAccessibilityAction(item.label) {
                            item.onClick()
                            true
                        }
                    }
                }
            }
            .combinedClickable(
                role = Role.Button,
                onLongClick = if (hasMenu) ({ menuOpen = true }) else null,
                onClick = {
                    if (onClick != null) {
                        onClick()
                    } else if (hasMenu) {
                        menuOpen = true
                    }
                },
            )
            .padding(start = 20.dp, end = if ((hasMenu && moreButton) || star != null) 4.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            FileNameText(name = name, color = nameColor, fontSize = 15.sp)
            // S8-A143 T8: no line at all when there is nothing to say (a note with no date), so the
            // name sits in the middle of the row.
            if (secondLine.isNotEmpty()) {
                Text(
                    text = secondLine,
                    color = c.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (marked) {
            val dotLabel = stringResource(R.string.file_panel_marked)
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(8.dp)
                    .background(c.accent, CircleShape)
                    .semantics { contentDescription = dotLabel },
            )
        }
        if (star != null) StarButton(star)
        if (hasMenu) {
            RowMenu(name, menu.orEmpty(), showButton = star == null && moreButton, open = menuOpen) { menuOpen = it }
        }
    }
}

/**
 * A row's ⋮ and its menu, anchored at the row's end. S8-A152: without [showButton] (a row with a star)
 * there is no ⋮; the menu still opens on long-press.
 */
@Composable
private fun RowMenu(
    name: String,
    menu: List<PanelMenuAction>,
    showButton: Boolean,
    open: Boolean,
    setOpen: (Boolean) -> Unit,
) {
    val c = mdColors()
    val moreLabel = stringResource(R.string.file_panel_row_more, name)
    Box {
        if (showButton) {
            ButtonName(moreLabel) {
                IconButton(onClick = { setOpen(true) }) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = moreLabel,
                        tint = c.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        DropdownMenu(
            expanded = open && menu.isNotEmpty(),
            onDismissRequest = { setOpen(false) },
            containerColor = c.secondarySurface,
            // M-308: the popup is a window of its own; say what it is, as the toolbar menu does.
            modifier = Modifier.semantics { paneTitle = moreLabel },
        ) {
            menu.forEach { item ->
                PanelMenuItem(item.label) {
                    setOpen(false)
                    item.onClick()
                }
            }
        }
    }
}

/** S8-A152: a row's favourite star: [starred] shows it filled in the accent; a tap calls [onToggle]. */
data class PanelStar(val starred: Boolean, val onToggle: () -> Unit)

/** The star, sized like the top bar's gear; TalkBack says what a tap does. */
@Composable
private fun StarButton(star: PanelStar) {
    val c = mdColors()
    val label = stringResource(
        if (star.starred) R.string.file_panel_remove_favorite else R.string.file_panel_add_favorite,
    )
    ButtonName(label) {
        IconButton(onClick = star.onToggle) {
            Icon(
                imageVector = if (star.starred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = label,
                tint = if (star.starred) c.accent else c.secondaryText,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** One item of a [PanelRow]'s ⋮ menu and of its TalkBack custom actions: what it says, what it does. */
data class PanelMenuAction(val label: String, val onClick: () -> Unit)

/** One item of a [PanelRow] menu, in the token colours. */
@Composable
private fun PanelMenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, color = mdColors().primaryText) }, onClick = onClick)
}
