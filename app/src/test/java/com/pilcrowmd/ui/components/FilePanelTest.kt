// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pilcrowmd.BuildConfig
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A139 T1: the file panel shell. Three bottom tabs, Recent selected first, each tab showing only
 * its empty state, and a Settings button that calls back; and the build flag that shows it, on by
 * default since S8-A148 T13. Clicks are synchronous Compose input, so
 * `waitForIdle` is a real barrier here and no coroutine is in play.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var settingsOpened = 0

    private fun show() {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                // The caller owns the selected tab, as MainScreen does.
                var selected by remember { mutableStateOf(FilePanelTab.RECENT) }
                FilePanel(selected = selected, onSelect = {
                    selected = it
                }, actions = FilePanelActions(onOpenSettings = { settingsOpened++ }))
            }
        }
    }

    @Test
    fun recentIsSelectedFirstAndTheOtherTwoTabsAreThere() {
        show()
        composeRule.onNodeWithText("Recent").assertIsSelected()
        composeRule.onNodeWithText("Favorites").assertIsNotSelected()
        composeRule.onNodeWithText("My folders").assertIsNotSelected()
    }

    @Test
    fun theFirstTabShowsTheRecentEmptyStateOnly() {
        show()
        composeRule.onNodeWithText("Files you open show up here.").assertExists()
        composeRule.onNodeWithText("Swipe left to clear it from this list. The file is not deleted.").assertExists()
        composeRule.onNodeWithText("Open a Markdown file or start a new one").assertExists()
        composeRule.onAllNodesWithText("Star a file to keep it here.").assertCountEquals(0)
        composeRule.onAllNodesWithText("Add the folders you use most. They stay one tap away.").assertCountEquals(0)
    }

    // S8-A154: on a phone in landscape the empty text and the label above the buttons must not draw
    // over each other. S8-A157: the labelled buttons are taller than the +, and there the label would
    // squeeze the text out, so it is left out: the text shows whole, above the buttons. Native
    // graphics, so the text wraps as it does on a phone.
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-night-xxhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun inAShortWindowTheLabelIsLeftOutAndTheTextShowsAboveTheButtons() {
        show()
        composeRule.onNodeWithText("Open a Markdown file or start a new one").assertDoesNotExist()
        val slot = composeRule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val main = composeRule.onNodeWithText("Files you open show up here.").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val buttons = composeRule.onNodeWithText("New file").fetchSemanticsNode().boundsInRoot
        assertTrue("the main line $main must show whole in its slot $slot", main.bottom <= slot.bottom)
        assertTrue("the text slot $slot must end above the buttons $buttons", slot.bottom <= buttons.top)
    }

    // S8-A157: the label sits left of the buttons only when that width holds it. On a 360 dp phone the
    // German Open file button is wide enough that it does not (the height alone would allow it), so it
    // is left out and the buttons show. Native graphics, so the label's width is real.
    @Test
    @Config(qualifiers = "de-w360dp-h800dp-night-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aWideButtonOnASmallPhoneLeavesTheLabelOut() {
        show()
        composeRule.onNodeWithText("Öffnen Sie eine Markdown-Datei oder legen Sie eine neue an").assertDoesNotExist()
        composeRule.onNodeWithText("Datei öffnen").assertIsDisplayed()
        composeRule.onNodeWithText("Neue Datei").assertIsDisplayed()
    }

    @Test
    fun aTabShowsItsOwnEmptyStateWhenSelected() {
        show()
        composeRule.onNodeWithText("Favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Favorites").assertIsSelected()
        composeRule.onNodeWithText("Recent").assertIsNotSelected()
        composeRule.onNodeWithText("Star a file to keep it here.").assertExists()
        composeRule.onAllNodesWithText("Files you open show up here.").assertCountEquals(0)
        // No buttons on Favorites, so no label for them.
        composeRule.onAllNodesWithText("Open a Markdown file or start a new one").assertCountEquals(0)

        composeRule.onNodeWithText("My folders").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("My folders").assertIsSelected()
        composeRule.onNodeWithText("Add the folders you use most. They stay one tap away.").assertExists()
    }

    @Test
    fun theSettingsButtonOpensSettings() {
        show()
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitForIdle()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun anUnknownSavedTabNameFallsBackToRecent() {
        assertEquals(FilePanelTab.RECENT, FilePanelTab.fromName("NO_SUCH_TAB"))
        assertEquals(FilePanelTab.FAVORITES, FilePanelTab.fromName("FAVORITES"))
    }

    @Test
    fun theBuildFlagIsOnUnlessABuildAsksForItOff() {
        // S8-A148 T13 (the flip): build.gradle.kts hands the test JVM the raw -Ppilcrow.filePanel value,
        // empty when the build asked for nothing. The default build, the one the gate and every release
        // take, asks for nothing and must carry the panel; a build run with -Ppilcrow.filePanel=false
        // must not.
        val requested = System.getProperty("pilcrow.filePanel").orEmpty()
        val expected = requested != "false" // the build's own rule: only the exact value false turns it off
        assertEquals("FILE_PANEL must follow -Ppilcrow.filePanel, default true", expected, BuildConfig.FILE_PANEL)
    }
}
