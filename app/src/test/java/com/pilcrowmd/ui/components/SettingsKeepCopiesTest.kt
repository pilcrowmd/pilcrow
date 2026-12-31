// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S8-A211: switching "Keep copies" off deletes the copies, so it asks first when there are any, and only then. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class SettingsKeepCopiesTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val changes = mutableListOf<Boolean>()

    private fun showAndTapTheSwitch(keepCopies: Boolean, hasSavedCopies: Boolean) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                SettingsScreen(
                    keepCopies = keepCopies,
                    hasSavedCopies = hasSavedCopies,
                    onKeepCopiesChanged = { changes += it },
                )
            }
        }
        composeRule.onNodeWithText("Keep copies of notes from other apps").performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun withCopiesOffAsksFirstAndDeleteSwitchesOff() {
        showAndTapTheSwitch(keepCopies = true, hasSavedCopies = true)
        composeRule.onNodeWithText("Delete saved copies?").assertExists()
        assertEquals("nothing before the answer", emptyList<Boolean>(), changes)
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), changes)
        composeRule.onNodeWithText("Delete saved copies?").assertDoesNotExist()
    }

    @Test
    fun cancelLeavesTheSwitchOn() {
        showAndTapTheSwitch(keepCopies = true, hasSavedCopies = true)
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete saved copies?").assertDoesNotExist()
        assertEquals(emptyList<Boolean>(), changes)
    }

    @Test
    fun withoutCopiesThereIsNothingToAsk() {
        showAndTapTheSwitch(keepCopies = true, hasSavedCopies = false)
        composeRule.onNodeWithText("Delete saved copies?").assertDoesNotExist()
        assertEquals(listOf(false), changes)
    }

    @Test
    fun switchingOnNeverAsks() {
        showAndTapTheSwitch(keepCopies = false, hasSavedCopies = true)
        composeRule.onNodeWithText("Delete saved copies?").assertDoesNotExist()
        assertEquals(listOf(true), changes)
    }
}
