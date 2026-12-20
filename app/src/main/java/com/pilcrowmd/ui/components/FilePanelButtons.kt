// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.PanelFolderUi

/**
 * S8-A157: the labelled buttons a tab shows, bottom right (spec, 18 Dec): Recent has Open file
 * and, above it, a smaller New file; My folders has Add folder; inside a folder, New file here.
 * Favorites has none.
 */
internal enum class FilePanelButtons { RECENT, ADD_FOLDER, NEW_FILE_HERE }

/**
 * The buttons whose height [tab] keeps free under its list, or null where nothing uses that room (the
 * Favorites list, a folder still loading or lost). The empty Favorites tab has no buttons but keeps
 * Recent's room, so its picture sits where Recent's does (S8-A156, 18 Dec).
 */
internal fun buttonRoomOf(tab: FilePanelTab, state: FilePanelState): FilePanelButtons? = when (tab) {
    FilePanelTab.RECENT -> FilePanelButtons.RECENT
    FilePanelTab.FAVORITES -> if (state.favoriteRows.isEmpty()) FilePanelButtons.RECENT else null
    FilePanelTab.MY_FOLDERS -> when (state.openFolder) {
        null -> FilePanelButtons.ADD_FOLDER
        is PanelFolderUi.Shown -> FilePanelButtons.NEW_FILE_HERE
        else -> null
    }
}

/** The buttons [tab] shows now: none while a restore runs (M-115), nor before a folder's level is shown. */
internal fun shownButtonsOf(tab: FilePanelTab, state: FilePanelState): FilePanelButtons? = when (tab) {
    FilePanelTab.FAVORITES -> null
    FilePanelTab.RECENT -> if (state.isLoading) null else FilePanelButtons.RECENT
    FilePanelTab.MY_FOLDERS -> when {
        state.openFolder == null -> FilePanelButtons.ADD_FOLDER
        state.openFolder is PanelFolderUi.Shown && !state.isLoading -> FilePanelButtons.NEW_FILE_HERE
        else -> null
    }
}

/**
 * The tab's list (or empty state) with its buttons over it, bottom right. The labels make the buttons'
 * size depend on the language and the font scale, so it is measured first and handed to [list] as
 * the room they take: the lists keep its height free at their foot, so the last row scrolls clear of
 * the buttons (S8-A149), and an empty tab puts its label beside them, left of their width. Where no
 * buttons are shown (Favorites, a restore running), the room is measured from a copy of the buttons
 * the tab keeps room for, never placed (so never drawn or touched) and cleared for TalkBack: hiding
 * the buttons moves nothing. The buttons read only
 * [FilePanelState.openFolderWritable] and [actions], so other state changes do not rebuild them.
 */
@Composable
internal fun PanelBody(
    selected: FilePanelTab,
    state: FilePanelState,
    actions: FilePanelActions,
    list: @Composable (room: DpSize) -> Unit,
) {
    val roomOf = buttonRoomOf(selected, state)
    val shown = shownButtonsOf(selected, state)
    val writable = state.openFolderWritable
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // The buttons keep BUTTONS_START free on their left, so a long label wraps before it crosses it.
        val loose = constraints.copy(
            minWidth = 0,
            minHeight = 0,
            maxWidth = (constraints.maxWidth - BUTTONS_START.roundToPx()).coerceAtLeast(0),
        )
        val buttons = subcompose(BodySlot.BUTTONS) {
            if (shown != null) ButtonStack(shown, writable, actions)
        }.map { it.measure(loose) }
        val measured = when {
            shown != null -> buttons
            roomOf == null -> emptyList()
            else -> subcompose(BodySlot.ROOM) {
                Box(Modifier.clearAndSetSemantics {}) { ButtonStack(roomOf, writable, FilePanelActions()) }
            }.map { it.measure(loose) }
        }
        val room = DpSize(
            (measured.maxOfOrNull { it.width } ?: 0).toDp(),
            (measured.maxOfOrNull { it.height } ?: 0).toDp(),
        )
        val content = subcompose(BodySlot.LIST) { list(room) }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            content.forEach { it.place(0, 0) }
            buttons.forEach { it.place(constraints.maxWidth - it.width, constraints.maxHeight - it.height) }
        }
    }
}

private enum class BodySlot { ROOM, BUTTONS, LIST }

/** The buttons, right-aligned, the main one lowest; a long label wraps instead of being cut. */
@Composable
private fun ButtonStack(buttons: FilePanelButtons, writable: Boolean, actions: FilePanelActions) {
    Column(
        modifier = Modifier.padding(top = BUTTONS_TOP, end = BUTTONS_MARGIN, bottom = BUTTONS_MARGIN),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(BUTTONS_GAP),
    ) {
        when (buttons) {
            FilePanelButtons.RECENT -> {
                SecondaryButton(R.string.welcome_create_file, Icons.AutoMirrored.Outlined.NoteAdd, actions.onNewFile)
                MainButton(R.string.welcome_open_file, Icons.Outlined.FolderOpen, actions.onOpenFile)
            }
            FilePanelButtons.ADD_FOLDER ->
                MainButton(R.string.files_add_folder, Icons.Outlined.CreateNewFolder, actions.onAddFolder)
            // A read-only folder keeps the button, dimmed and marked disabled; the reason is said under the path.
            FilePanelButtons.NEW_FILE_HERE -> MainButton(
                R.string.file_panel_new_file_here,
                Icons.AutoMirrored.Outlined.NoteAdd,
                actions.onNewFileHere,
                enabled = writable,
            )
        }
    }
}

/**
 * The main button: the old +'s size and shape (56 dp, 16 dp corners), icon only, in the accent, with
 * its tag beside it (S8-A157 round 3, 19 Dec). Not [enabled]: dimmed, a tap does nothing, and
 * TalkBack says it is disabled.
 */
@Composable
private fun MainButton(@StringRes label: Int, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true) {
    val c = mdColors()
    TaggedButton(
        label = label,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        container = if (enabled) c.accent else c.secondarySurface,
        content = if (enabled) c.onAccent else c.secondaryText.copy(alpha = DISABLED_ACTION_ALPHA),
        size = MAIN,
        // Off, it sits on the near-page surface with no shadow: the border keeps its outline (AMOLED).
        border = if (enabled) null else BorderStroke(1.dp, c.border),
    )
}

/** The smaller button above the main one: the same shape language, on the secondary surface. */
@Composable
private fun SecondaryButton(@StringRes label: Int, icon: ImageVector, onClick: () -> Unit) {
    val c = mdColors()
    // The border keeps its outline where the surface is close to the page and a shadow does not show
    // (AMOLED's near-black card, M-92).
    TaggedButton(
        label = label,
        icon = icon,
        onClick = onClick,
        enabled = true,
        container = c.secondarySurface,
        content = c.primaryText,
        size = SECONDARY,
        border = BorderStroke(1.dp, c.border),
    )
}

/** An icon button's measures: side, corner, icon and shadow. */
private class ButtonSize(val side: Dp, val corner: Dp, val icon: Dp, val elevation: Dp)

private val MAIN = ButtonSize(side = 56.dp, corner = 16.dp, icon = 24.dp, elevation = 6.dp)
private val SECONDARY = ButtonSize(side = 42.dp, corner = 12.dp, icon = 20.dp, elevation = 3.dp)

/**
 * The icon button with its text tag on the left, toward the pane's centre, vertically centred on it.
 * Tag and button are one clickable node: a tap on either runs [onClick], and TalkBack stops once and
 * reads the tag's text once (the icon says nothing). The press shows on the button. A long tag wraps
 * and never pushes into its button, which keeps its size. A smaller button is centred over the main
 * one, as in the mockup.
 */
@Suppress("LongParameterList") // the button's parts, each a plain value
@Composable
private fun TaggedButton(
    @StringRes label: Int,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean,
    container: Color,
    content: Color,
    size: ButtonSize,
    border: BorderStroke?,
) {
    val c = mdColors()
    val press = remember { MutableInteractionSource() }
    val pill = if (enabled) c.accent.copy(alpha = TAG_TINT).compositeOver(c.secondarySurface) else c.secondarySurface
    Row(
        modifier = Modifier
            // Outside the clickable, so the touch area and TalkBack's frame end at the button's edge.
            .padding(end = (MAIN.side - size.side) / 2)
            .clickable(
                interactionSource = press,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            // The 42 dp button still gets a 48 dp tall touch target (Material's minimum).
            .heightIn(min = MIN_TOUCH),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Off (a read-only folder), the pill drops its accent tint and takes the off button's outline.
        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .testTag(PANEL_TAG_PILL)
                .background(pill, TAG_SHAPE)
                .then(if (enabled) Modifier else Modifier.border(1.dp, c.border, TAG_SHAPE))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(label),
                color = if (enabled) c.primaryText else c.secondaryText.copy(alpha = DISABLED_ACTION_ALPHA),
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
            )
        }
        Spacer(Modifier.width(TAG_GAP))
        Surface(
            shape = RoundedCornerShape(size.corner),
            color = container,
            contentColor = content,
            shadowElevation = if (enabled) size.elevation else 0.dp,
            border = border,
            modifier = Modifier.size(size.side).testTag(PANEL_BUTTON_TAG),
        ) {
            Box(Modifier.indication(centredPresses(press, size.side), ripple()), contentAlignment = Alignment.Center) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(size.icon))
            }
        }
    }
}

/**
 * The row's presses, sent again at the button's centre for its ripple. The row reports a press where
 * the finger was, in the row's own space; the button would read that as a point in its own space,
 * which on the button lies off its right edge (the tag comes first) and on the tag lands anywhere.
 */
@Composable
private fun centredPresses(row: MutableInteractionSource, side: Dp): MutableInteractionSource {
    val button = remember { MutableInteractionSource() }
    val centre = with(LocalDensity.current) { side.toPx() / 2 }
    LaunchedEffect(row, centre) {
        val sent = mutableMapOf<PressInteraction.Press, PressInteraction.Press>()
        row.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    val atCentre = PressInteraction.Press(Offset(centre, centre))
                    sent[interaction] = atCentre
                    button.emit(atCentre)
                }
                is PressInteraction.Release ->
                    sent.remove(interaction.press)?.let { button.emit(PressInteraction.Release(it)) }
                is PressInteraction.Cancel ->
                    sent.remove(interaction.press)?.let { button.emit(PressInteraction.Cancel(it)) }
                else -> button.emit(interaction)
            }
        }
    }
    return button
}

/** Test tag of each text tag's pill, so tests measure the pill and not only its text. */
internal const val PANEL_TAG_PILL = "panel_tag_pill"

/** Test tag of each icon button, so tests can tell the button from its text tag. */
internal const val PANEL_BUTTON_TAG = "panel_icon_button"

/** The tag's soft pill: the accent at this alpha over the secondary surface, opaque over the list. */
private const val TAG_TINT = 0.16f
private val TAG_SHAPE = RoundedCornerShape(10.dp)
private val TAG_GAP = 8.dp
private val MIN_TOUCH = 48.dp

/**
 * The "Can't see your file? Browse all files" line, for providers that mislabel `.md`: at the foot of
 * the Recent list and on the empty Recent tab (S8-A157; it was the foot of the + sheet). No [onClick]:
 * laid out only for its room, not a button.
 */
@Composable
internal fun BrowseAllFiles(onClick: (() -> Unit)?, textAlign: TextAlign, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.welcome_browse_all_files),
        color = mdColors().secondaryText,
        fontSize = 13.sp,
        textAlign = textAlign,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

/** Room on the buttons' left, so a long label wraps before it crosses the list's left half. */
private val BUTTONS_START = 72.dp
private val BUTTONS_TOP = 8.dp
private val BUTTONS_MARGIN = 16.dp
private val BUTTONS_GAP = 12.dp
