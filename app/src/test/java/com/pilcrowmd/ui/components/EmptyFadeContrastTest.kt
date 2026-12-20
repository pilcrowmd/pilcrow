// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S8-A154 item 9b: the empty screens fade their text in steps, as alphas over each theme's primary
 * text. Every step, the faintest included, must still read at 4.5:1 or more on the page of every
 * theme the app offers.
 */
class EmptyFadeContrastTest {

    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return (maxOf(la, lb) / minOf(la, lb)).toDouble()
    }

    private val themes = mapOf("dark" to DarkColorScheme, "amoled" to AmoledColorScheme, "light" to LightColorScheme)

    @Test
    fun everyShadeReadsAtLeast4p5To1OnEveryTheme() {
        themes.forEach { (theme, c) ->
            mapOf(
                "main" to c.readableAlpha(EmptyFade.MAIN),
                "second" to c.readableAlpha(EmptyFade.SECOND),
                "pane title" to c.readableAlpha(EmptyFade.PANE_TITLE),
                "pane start" to c.paneStartAlpha(),
                "pane promise" to c.readableAlpha(EmptyFade.PANE_PROMISE),
            ).forEach { (shade, alpha) ->
                val r = ratio(c.primaryText.copy(alpha = alpha).compositeOver(c.primaryBackground), c.primaryBackground)
                assertTrue("$theme $shade reads ${"%.2f".format(r)}:1", r >= MIN_BODY)
            }
        }
    }

    // Owner 17 Dec: one tone darker where 4.5:1 allows. Dark and AMOLED take the darker tone as it is;
    // light cannot, so its lines stop at the floor, just above 4.5:1, not at the old shade.
    @Test
    fun theDarkerToneIsKeptWhereItReadsAndRaisedOnlyOnLight() {
        listOf(DarkColorScheme, AmoledColorScheme).forEach { c ->
            assertEquals(EmptyFade.SECOND, c.readableAlpha(EmptyFade.SECOND), 0.001f)
            assertEquals(EmptyFade.PANE_PROMISE, c.readableAlpha(EmptyFade.PANE_PROMISE), 0.001f)
        }
        val light = LightColorScheme.readableAlpha(EmptyFade.SECOND)
        assertTrue("light was raised", light > EmptyFade.SECOND)
        assertTrue("light stops at the floor", LightColorScheme.contrastOnPage(light - 0.01f) < MIN_BODY)
    }

    @Test
    fun thePaneKeepsItsStepBetweenStartAndPromiseOnEveryTheme() {
        themes.values.forEach { c ->
            val step = c.paneStartAlpha() - c.readableAlpha(EmptyFade.PANE_PROMISE)
            assertTrue("step $step", step >= EmptyFade.PANE_STEP - 0.001f)
        }
    }

    /** The + labels and the Settings line are purple text: the text purple, never the accent fill. */
    @Test
    fun thePurpleTextReadsAtLeast4p5To1OnEveryTheme() {
        themes.forEach { (theme, c) ->
            val r = ratio(c.footnoteMarker, c.primaryBackground)
            assertTrue("$theme purple text reads ${"%.2f".format(r)}:1", r >= MIN_BODY)
        }
    }

    private companion object {
        const val MIN_BODY = 4.5
    }
}
