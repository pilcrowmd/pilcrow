// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A144 T11: the panel the reader's Files button showed is still shown after the Activity is recreated
 * (a rotation), through [rememberUprightPanelShown] and the real [PanelScaffold]. A tablet upright, a document
 * open. Taps are synchronous Compose input, so `waitForIdle` is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
class PanelShownRotationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun showScreen(restoration: StateRestorationTester) {
        restoration.setContent {
            var shown by rememberUprightPanelShown()
            PanelScaffold(
                enabled = true,
                panel = { Text("the panel", modifier = it) },
                panelShown = shown,
                documentOpen = true,
            ) { modifier, _ ->
                Text("Files button", modifier = Modifier.clickable { shown = !shown }.then(modifier))
            }
        }
    }

    @Test
    fun theShownPanelSurvivesARotation() {
        val restoration = StateRestorationTester(composeRule)
        showScreen(restoration)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("the panel").assertDoesNotExist()

        composeRule.onNodeWithText("Files button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("the panel").assertExists()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("the panel").assertExists()
    }

    @Test
    fun aHiddenPanelStaysHiddenAfterARotation() {
        // THE CONTROL: the restored state is the saved one, not "shown" for every restore.
        val restoration = StateRestorationTester(composeRule)
        showScreen(restoration)
        composeRule.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("the panel").assertDoesNotExist()
    }
}
