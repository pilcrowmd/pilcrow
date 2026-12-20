// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A142 T6: the Favorites star in the reader top bar. A toggle TalkBack reads as "Favorite" with
 * its state; Read mode only; absent when the caller gives no state (file panel off). Clicks are
 * synchronous Compose input, so `waitForIdle` is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w384dp-h832dp-night-xxhdpi")
class ToolbarStarTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var toggles = 0

    private fun show(starred: Boolean?, mode: ViewMode = ViewMode.READER) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                PilcrowToolbar(currentMode = mode, starred = starred, onToggleStar = { toggles++ })
            }
        }
    }

    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun anUnstarredFileShowsAnOffStarThatSaysSoAndToggles() {
        show(starred = false)
        composeRule.onNodeWithContentDescription("Favorite").assertIsOff().assert(state("Not in Favorites"))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, toggles)
    }

    @Test
    fun aStarredFileShowsAnOnStar() {
        show(starred = true)
        composeRule.onNodeWithContentDescription("Favorite").assertIsOn().assert(state("In Favorites"))
    }

    @Test
    fun noStarWithoutAState() {
        show(starred = null)
        composeRule.onNodeWithContentDescription("Favorite").assertDoesNotExist()
    }

    @Test
    fun noStarInEditMode() {
        show(starred = true, mode = ViewMode.EDITOR)
        composeRule.onNodeWithContentDescription("Favorite").assertDoesNotExist()
    }
}
