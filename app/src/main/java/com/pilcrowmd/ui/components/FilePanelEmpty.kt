// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.ui.theme.sourceSerif4Family

/**
 * S8-A154: an empty tab: its bottom-bar icon in the accent (decoration, not read), the main line, and
 * a smaller line on how the list is cleared, in the serif and in falling shades of the text colour
 * ([EmptyFade]). The block starts just under the section label, leaving the middle free. On a tab
 * with buttons, a label in the accent sits beside them with a chalk arrow into them (S8-A157); it
 * has its own slot, so it never draws over the text, which scrolls when it no longer fits.
 * S8-A156: the room left between the text and that label holds [EmptyPicture].
 * S8-A157: [room] is the size of the tab's labelled buttons (PanelBody). Its height stays free at
 * the foot, and the label sits beside the buttons, left of their width, with the arrow curving into
 * the main one, so label and buttons share that height. [onBrowseAll] is Recent's "Browse all files"
 * line under the text, null where it is not offered. The label shows only while the buttons do
 * ([buttonsShown]), and only when it fits: the pane keeps [HINT_MIN_SPACE] of height beside [room]
 * for it and the text, and the width left of the buttons holds it. In phone landscape, or with wide
 * labels or a large font, it is left out; the labelled buttons already say what they do.
 * S8-A157 round 2: it is also left out when it would cost the picture (the picture fits without it,
 * not with it). What goes first when room is short: the label, then the picture; never the text or
 * the buttons.
 */
@Composable
internal fun EmptyTab(tab: FilePanelTab, room: DpSize, buttonsShown: Boolean, onBrowseAll: (() -> Unit)?) {
    val minSpace = HINT_MIN_SPACE * LocalDensity.current.fontScale
    SubcomposeLayout(modifier = Modifier.fillMaxSize()) { constraints ->
        val pane = DpSize(constraints.maxWidth.toDp(), constraints.maxHeight.toDp())
        val hintFits = pane.height - room.height >= minSpace &&
            pane.width - room.width >= ADD_HINT_START + ADD_HINT_WIDTH + ADD_HINT_GAP
        // S8-A157 round 2 (18 Dec): the label goes first when room is short. Measure the text and
        // the foot with the label, unseen; when the label would push the picture under its floor and the
        // picture fits without it, leave the label out. The picture's width rule cannot decide this: the
        // shots are wider than tall, so it passes on any pane over about 260 dp, and the label needs more.
        // Favorites decides by its own text too: its label is never seen, so its picture comes first, even
        // where that leaves it a few dp off Recent's (a language whose two texts differ in height).
        val showHint = if (!hintFits) {
            false
        } else {
            val free = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            val (text, foot) = subcompose(EmptySlot.PROBE) {
                Box(Modifier.clearAndSetSemantics {}) { EmptyText(tab, onBrowseAll, Modifier) }
                Box(Modifier.clearAndSetSemantics {}) { EmptyFoot(tab, room, hintShown = true, buttonsShown) }
            }.map { it.measure(free).height.toDp() }
            val slotWith = pane.height - foot - text
            val slotWithout = pane.height - room.height - text
            pictureFitsHeight(slotWith) || !pictureFitsHeight(slotWithout)
        }
        val content = subcompose(EmptySlot.CONTENT) {
            EmptyTabColumn(tab, room, showHint, buttonsShown, onBrowseAll)
        }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) { content.forEach { it.place(0, 0) } }
    }
}

private enum class EmptySlot { PROBE, CONTENT }

@Composable
private fun EmptyTabColumn(
    tab: FilePanelTab,
    room: DpSize,
    hintShown: Boolean,
    buttonsShown: Boolean,
    onBrowseAll: (() -> Unit)?,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // S8-A156: inside this weighted slot the text block, not weighted, takes what it needs (scrolling
        // when it is taller) and the picture gets the rest. Keep the wrapper: in one flat Column the text,
        // measured first, could take the AddHint's room as well.
        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
            EmptyText(tab, onBrowseAll, Modifier.verticalScroll(rememberScrollState()))
            EmptyPicture(tab, Modifier.weight(1f).fillMaxWidth())
        }
        EmptyFoot(tab, room, hintShown, buttonsShown)
    }
}

/** The tab's icon, its two lines, and on Recent the "Browse all files" line. */
@Composable
private fun EmptyText(tab: FilePanelTab, onBrowseAll: (() -> Unit)?, modifier: Modifier) {
    val c = mdColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .padding(start = 32.dp, end = 32.dp, top = EMPTY_TOP, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            tint = c.accent.copy(alpha = EmptyFade.ICON),
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(tab.emptyText),
            color = c.primaryText.copy(alpha = EmptyFade.MAIN),
            fontFamily = sourceSerif4Family,
            fontSize = 20.sp,
            lineHeight = 27.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(tab.emptyHint),
            color = c.primaryText.copy(alpha = c.readableAlpha(EmptyFade.SECOND)),
            fontFamily = sourceSerif4Family,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
        )
        if (tab != FilePanelTab.MY_FOLDERS) {
            // S8-A157: Recent's "Browse all files" line. Favorites, and Recent during a restore,
            // keep its room empty (unread, untouchable), so the pictures still line up.
            Spacer(Modifier.height(4.dp))
            BrowseAllFiles(
                onClick = onBrowseAll,
                textAlign = TextAlign.Center,
                modifier = if (onBrowseAll != null) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
            )
        }
    }
}

/** The foot: the buttons' height at least; the label beside them, when [hintShown], can make it taller. */
@Composable
private fun EmptyFoot(tab: FilePanelTab, room: DpSize, hintShown: Boolean, buttonsShown: Boolean) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = room.height)) {
        if (hintShown) {
            val addHint = tab.addHint
            // S8-A156, 18 Dec: a tab with no buttons (Favorites) keeps Recent's label in place, unseen
            // (and [room] is Recent's), so its picture sits where Recent's does; a tab whose buttons a
            // restore hides keeps its own, so nothing moves and no arrow points at nothing.
            val seen = addHint != null && buttonsShown
            AddHint(
                text = stringResource(addHint ?: R.string.file_panel_add_hint_recent),
                buttonsWidth = room.width,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (seen) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}),
            )
        }
    }
}

/**
 * The label beside the buttons and its chalk arrow (as by the + of S8-A154): the label centred over the
 * arrow, which starts under its centre and curves down to the right, ending just left of the buttons
 * ([buttonsWidth] from the pane's edge) and level with the main button's middle.
 */
@Composable
private fun AddHint(text: String, buttonsWidth: Dp, modifier: Modifier) {
    val c = mdColors()
    Column(
        modifier = modifier
            .padding(start = ADD_HINT_START, top = 8.dp, end = buttonsWidth + ADD_HINT_GAP, bottom = ADD_HINT_BOTTOM)
            .width(ADD_HINT_WIDTH),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            // The purple of text, not the accent fill: the accent reads 4.0:1 on Dark (EmptyFadeContrastTest).
            color = c.footnoteMarker,
            fontFamily = sourceSerif4Family,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        // Half the slot wide and at the drawable's own shape, so its tail starts under the label's
        // centre and its head ends at the slot's edge, beside the main button.
        ChalkArrow(Modifier.align(Alignment.End).fillMaxWidth(0.5f).aspectRatio(ARROW_ASPECT))
    }
}

/** S8-A154: the hand-drawn arrow, top-left to bottom-right, in the accent. Decoration, not read. */
@Composable
internal fun ChalkArrow(modifier: Modifier) {
    Icon(
        painter = painterResource(R.drawable.ic_chalk_arrow),
        contentDescription = null,
        tint = mdColors().accent,
        modifier = modifier,
    )
}

/**
 * S8-A154: [content] centred in the space it is given, scrolling once it is taller than that space,
 * so the tablet's empty pane never clips on a short window.
 */
@Composable
internal fun CenteredScroll(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/**
 * S8-A154: the empty screens' text shades, as alphas over the theme's primary text, so every theme
 * gets them. Owner 17 Dec: the explanatory lines one tone darker than the main lines ([SECOND],
 * [PANE_START], [PANE_PROMISE]), but never under 4.5:1: [readableAlpha] raises a shade on a theme
 * where it would fall below (the light theme), and [paneStartAlpha] keeps the step between the
 * pane's two lower lines. EmptyFadeContrastTest holds both.
 */
internal object EmptyFade {
    const val ICON = 0.85f
    const val MAIN = 0.85f
    const val SECOND = 0.62f
    const val PANE_TITLE = 0.88f
    const val PANE_START = 0.70f
    const val PANE_PROMISE = 0.62f

    /** The step between the pane's "Open a file" line and its "No account" line. */
    const val PANE_STEP = 0.08f

    /** The body-text floor every shade keeps on every theme's page. */
    const val MIN_CONTRAST = 4.5
}

/** [alpha], raised in small steps until the primary text at it reads [EmptyFade.MIN_CONTRAST] on the page. */
internal fun PilcrowColorScheme.readableAlpha(alpha: Float): Float {
    var a = alpha
    while (a < 1f && contrastOnPage(a) < EmptyFade.MIN_CONTRAST) a = minOf(1f, a + EMPTY_ALPHA_STEP)
    return a
}

/** The pane's "Open a file" shade: its own, or one step above a raised "No account" line. */
internal fun PilcrowColorScheme.paneStartAlpha(): Float = maxOf(
    readableAlpha(EmptyFade.PANE_START),
    readableAlpha(EmptyFade.PANE_PROMISE) + EmptyFade.PANE_STEP,
)

/** The contrast of the primary text at [alpha] against the page. */
internal fun PilcrowColorScheme.contrastOnPage(alpha: Float): Double {
    val text = primaryText.copy(alpha = alpha).compositeOver(primaryBackground)
    val lighter = maxOf(text.luminance(), primaryBackground.luminance()) + LUMINANCE_OFFSET
    val darker = minOf(text.luminance(), primaryBackground.luminance()) + LUMINANCE_OFFSET
    return (lighter / darker).toDouble()
}

private const val EMPTY_ALPHA_STEP = 0.01f
private const val LUMINANCE_OFFSET = 0.05f

/** The empty block's distance under the section label: with the label's own 8 dp and the icon's inset, about 40 dp. */
private val EMPTY_TOP = 24.dp

/**
 * The height the empty tab needs above its buttons' room to show the label beside them as well as its
 * text, at font scale 1; it grows linearly with the font scale, as the label and the text do (a size in sp
 * would not: Android 14 scales large sp values less than small ones).
 */
private val HINT_MIN_SPACE = 240.dp

/** The label's margin from the pane's left edge, and its gap to the buttons. */
private val ADD_HINT_START = 20.dp
private val ADD_HINT_GAP = 4.dp

/**
 * The arrow's foot, as by the + of S8-A154. Its tip sits about 10 dp up inside the drawn arrow (y 52.6
 * of the drawable's 64, drawn 56 dp tall), so it ends about 50 dp up, near the main button's middle
 * (16 dp margin + 28 dp = 44 dp).
 */
private val ADD_HINT_BOTTOM = 40.dp
private val ADD_HINT_WIDTH = 168.dp

/** The chalk arrow drawable's width over its height (96 x 64). */
private const val ARROW_ASPECT = 1.5f
