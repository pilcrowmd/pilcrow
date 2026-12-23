// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.ui.theme.sourceSerif4Family
import java.util.Locale

/**
 * The file panel (S8-A139 step T1): the shell that will replace [WelcomeScreen] when no document is
 * open. A top bar with the app name and Settings, one list at a time chosen by a BOTTOM navigation bar.
 * Recent is selected first. S8-A142 T4: the Recent tab lists its files; T6: the Favorites tab lists
 * the starred files. S8-A143 T7: My folders lists the added folders; T8: a tap opens a folder inside
 * the tab, one level at a time; T9: a new file can be made there. S8-A157: each action is a labelled
 * button (Open file and New file, Add folder, New file here; none on Favorites), see PanelBody.
 * Colours come from the token layer only.
 *
 * The selected tab is owned by the caller ([selected], [onSelect]): the panel leaves composition when
 * Settings opens over it, and state kept here would reset to Recent on return.
 */
@Composable
fun FilePanel(
    selected: FilePanelTab,
    onSelect: (FilePanelTab) -> Unit,
    modifier: Modifier = Modifier,
    state: FilePanelState = FilePanelState(),
    actions: FilePanelActions = FilePanelActions(),
) {
    val c = mdColors()

    val title = stringResource(R.string.file_panel_title)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.primaryBackground)
            // M-309: TalkBack speaks the pane title when the screen appears, as Welcome does.
            .semantics { paneTitle = title },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // S8-A145 T12: the panel's one heading above the tabs' lists (the top bar holds nothing else,
            // spec), so a TalkBack heading jump lands just above the list; inside a folder the path is
            // the next heading.
            PanelTitle(title, Modifier.weight(1f))
            ButtonName(stringResource(R.string.welcome_settings_description)) {
                IconButton(onClick = actions.onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.welcome_settings_description),
                        tint = c.secondaryText,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        // S8-A152: a thin line under the top bar, from the theme's secondary text.
        HorizontalDivider(thickness = 1.dp, color = c.secondaryText.copy(alpha = DIVIDER_ALPHA))
        Spacer(Modifier.height(12.dp))

        // Spec: the rating card or the update note sits between the top bar and the list, one at a time,
        // under the same rules as on Welcome (decided in WelcomePromptsViewModel).
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            PromptSlot(
                showUpdateNote = state.showUpdateNote,
                showRatingCard = state.showRatingCard,
                onDismissUpdateNote = actions.onDismissUpdateNote,
                onRatingNotNow = actions.onRatingNotNow,
                onRatingRate = actions.onRatingRate,
            )
            state.loadErrorMessage?.let {
                Text(text = it, color = c.error, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
            state.notReopenedMessage?.let {
                Text(text = it, color = c.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
            val anyNotice = state.loadErrorMessage != null || state.notReopenedMessage != null
            if (state.showUpdateNote || state.showRatingCard || anyNotice) {
                Spacer(Modifier.height(12.dp))
            }
        }

        // S8-A152: the tab's name as a small caps label above its list; inside a folder it stays, above
        // the path. The bottom bar names the tab for TalkBack already, so the label is not read twice.
        SectionLabel(selected)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // S8-A157: labelled buttons on Recent, My folders and inside a folder, none on Favorites.
            // Leaving the tab drops them and any dialog they opened.
            PanelBody(selected = selected, state = state, actions = actions) { room ->
                TabList(selected = selected, state = state, actions = actions, room = room)
            }
            // T9: New file here's dialog, while its button is there and on (not during a restore, M-115).
            val newFileHereShown = shownButtonsOf(selected, state) == FilePanelButtons.NEW_FILE_HERE
            if (newFileHereShown && state.newFileOpen && state.openFolderWritable) {
                NewFileDialog(
                    state = state.newNote,
                    onCreate = actions.onCreateNote,
                    onEdited = actions.onNewNoteEdited,
                    onDismiss = actions.onNewFileDismiss,
                )
            }
            FolderMessageToast(state.folderMessage, actions.onFolderMessageShown, Modifier.align(Alignment.Center))
        }

        NavigationBar(containerColor = navBarColor(c), contentColor = c.secondaryText) {
            FilePanelTab.entries.forEach { tab ->
                val isSelected = tab == selected
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelect(tab) },
                    icon = {
                        Icon(
                            imageVector = if (isSelected) tab.selectedIcon else tab.icon,
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = c.onAccent,
                        selectedTextColor = navSelectedLabelColor(c),
                        indicatorColor = c.accent,
                        unselectedIconColor = c.secondaryText,
                        unselectedTextColor = c.secondaryText,
                    ),
                )
            }
        }
    }
}

/** S8-A152: the app name, "MD" in the accent as the + button; the panel's one heading (T12). */
@Composable
private fun PanelTitle(title: String, modifier: Modifier) {
    val c = mdColors()
    val split = if (title.endsWith(TITLE_ACCENT)) title.length - TITLE_ACCENT.length else title.length
    Text(
        text = buildAnnotatedString {
            append(title.substring(0, split))
            withStyle(SpanStyle(color = c.accent)) { append(title.substring(split)) }
        },
        modifier = modifier.semantics { heading() },
        color = c.primaryText,
        fontFamily = sourceSerif4Family,
        fontSize = 22.sp,
    )
}

/** S8-A152: the tab's name in small caps; not read by TalkBack, as the bottom bar names the tab. */
@Composable
private fun SectionLabel(tab: FilePanelTab) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    Text(
        text = stringResource(tab.label).uppercase(locale),
        color = mdColors().secondaryText,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier
            .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
            .clearAndSetSemantics {},
    )
}

private const val TITLE_ACCENT = "MD"

/** S8-A152: the selected tab's label on the bottom bar: primary text, as the accent read 3.7:1 there. */
internal fun navSelectedLabelColor(c: PilcrowColorScheme): Color = c.primaryText

/** The bottom bar's own colour, which [navSelectedLabelColor] is read against. */
internal fun navBarColor(c: PilcrowColorScheme): Color = c.secondarySurface

/** The top bar's line: secondary text at this alpha over the background. */
internal const val DIVIDER_ALPHA = 0.2f

/**
 * The selected tab's list, or its empty state, which teaches how the list fills. [room] is the size
 * of the tab's buttons (PanelBody): the lists keep its height free at their foot, and the empty state
 * puts its label beside them.
 */
@Composable
private fun TabList(selected: FilePanelTab, state: FilePanelState, actions: FilePanelActions, room: DpSize) {
    val full = Modifier.fillMaxSize()
    when {
        selected == FilePanelTab.RECENT && state.recentRows.isNotEmpty() ->
            RecentList(state = state, actions = actions, buttons = room, modifier = full)
        selected == FilePanelTab.FAVORITES && state.favoriteRows.isNotEmpty() ->
            FavoritesList(state = state, actions = actions, modifier = full)
        selected == FilePanelTab.MY_FOLDERS && state.openFolder != null ->
            FolderView(state.openFolder, state = state, actions = actions, clearance = room.height, modifier = full)
        selected == FilePanelTab.MY_FOLDERS && state.folderRows.isNotEmpty() ->
            FoldersList(state = state, actions = actions, buttons = room, modifier = full)
        else -> EmptyTab(
            tab = selected,
            room = room,
            buttonsShown = shownButtonsOf(selected, state) != null,
            // The fallback for providers that mislabel `.md`; off while a restore runs, as the rows are.
            onBrowseAll = if (selected == FilePanelTab.RECENT && !state.isLoading) actions.onOpenAnyFile else null,
        )
    }
}
