// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.ui.theme.sourceSerif4Family

/**
 * S8-A154: the reading pane of two panes (tablet) while no file is open, which was blank: the pilcrow
 * mark in the accent (decoration, not read), the app's promise in the serif, how to start, and what
 * it does not do, in the serif and in falling shades ([EmptyFade]). A line at its top-left, in the
 * accent with the chalk arrow, points up-left at Settings, whose gear is at the panel's top bar.
 */
@Composable
fun ReadingPaneEmpty(modifier: Modifier = Modifier) {
    val c = mdColors()
    // The pointer has its own row above the block, so the two never collide in a short window or at a
    // large text size; the block scrolls when it no longer fits.
    Column(modifier = modifier.fillMaxSize().background(c.primaryBackground)) {
        // Owner 17 Dec: at the pane's top-left, pointing left to the panel's Settings gear.
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 18.dp, end = 24.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // S8-A154 item 9e: the chalk arrow turned half round, so it points up-left at the gear.
            ChalkArrow(Modifier.size(width = 48.dp, height = 32.dp).rotate(HALF_TURN))
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.reading_pane_settings_hint),
                color = c.footnoteMarker,
                fontFamily = sourceSerif4Family,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 18.dp),
            )
        }
        CenteredScroll(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp)) {
            Text(
                text = PILCROW,
                modifier = Modifier.clearAndSetSemantics {},
                color = c.accent,
                fontFamily = sourceSerif4Family,
                fontSize = 56.sp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.reading_pane_empty_title),
                color = c.primaryText.copy(alpha = EmptyFade.PANE_TITLE),
                fontFamily = sourceSerif4Family,
                fontSize = 26.sp,
                lineHeight = 34.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.reading_pane_empty_start),
                color = c.primaryText.copy(alpha = c.paneStartAlpha()),
                fontFamily = sourceSerif4Family,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.reading_pane_empty_promise),
                color = c.primaryText.copy(alpha = c.readableAlpha(EmptyFade.PANE_PROMISE)),
                fontFamily = sourceSerif4Family,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
        }
    }
}

private const val PILCROW = "¶"
private const val HALF_TURN = 180f
