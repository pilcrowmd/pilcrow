// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.ui.graphics.vector.ImageVector
import com.pilcrowmd.R

/**
 * The three lists of the file panel, in bottom-bar order (spec cofounder/file-panel.md). S8-A154: an
 * empty list says [emptyText] with [emptyHint] under it, and [addHint] by the + where the tab has one.
 */
enum class FilePanelTab(
    @StringRes val label: Int,
    @StringRes val emptyText: Int,
    @StringRes val emptyHint: Int,
    @StringRes val addHint: Int?,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    FAVORITES(
        R.string.file_panel_tab_favorites,
        R.string.file_panel_empty_favorites,
        R.string.file_panel_empty_favorites_hint,
        null,
        Icons.Outlined.StarOutline,
        Icons.Filled.Star,
    ),
    RECENT(
        R.string.file_panel_tab_recent,
        R.string.file_panel_empty_recent,
        R.string.file_panel_empty_recent_hint,
        R.string.file_panel_add_hint_recent,
        Icons.Outlined.History,
        Icons.Filled.History,
    ),
    MY_FOLDERS(
        R.string.file_panel_tab_folders,
        R.string.file_panel_empty_folders,
        R.string.file_panel_empty_folders_hint,
        R.string.file_panel_add_hint_folders,
        Icons.Outlined.Folder,
        Icons.Filled.Folder,
    ),
    ;

    companion object {
        /** The tab saved under [name]; Recent for a name no tab has (stale or damaged saved state). */
        fun fromName(name: String): FilePanelTab = entries.firstOrNull { it.name == name } ?: RECENT
    }
}
