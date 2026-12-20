// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A144 T11: the Files button at the start of the reader's top bar. It exists only when the caller
 * gives a callback (a tablet held upright, file panel on) and names the action it will do. Clicks are
 * synchronous Compose input, so `waitForIdle` is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
class ToolbarPanelButtonTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var toggles = 0

    private fun show(shown: Boolean, withButton: Boolean = true, saving: Boolean = false) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                PilcrowToolbar(
                    panelShown = shown,
                    isSaving = saving,
                    onTogglePanel = if (withButton) ({ toggles++ }) else null,
                )
            }
        }
    }

    @Test
    fun noButtonWithoutACallback() {
        show(shown = false, withButton = false)
        composeRule.onNodeWithContentDescription("Show files").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Hide files").assertDoesNotExist()
    }

    @Test
    fun aHiddenPanelOffersToShowItAndTheTapToggles() {
        show(shown = false)
        composeRule.onNodeWithContentDescription("Hide files").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Show files").performClick()
        composeRule.waitForIdle()
        assertEquals(1, toggles)
    }

    @Test
    fun theButtonStillWorksDuringASave() {
        show(shown = true, saving = true)
        composeRule.onNodeWithContentDescription("Hide files").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, toggles)
    }

    @Test
    fun aShownPanelOffersToHideIt() {
        show(shown = true)
        composeRule.onNodeWithContentDescription("Show files").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Hide files").performClick()
        composeRule.waitForIdle()
        assertEquals(1, toggles)
    }
}
