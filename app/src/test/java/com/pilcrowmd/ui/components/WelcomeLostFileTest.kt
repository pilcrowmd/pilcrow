// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.RecentFileUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S8-A211: a grey Recent row on the start screen says why it does not open, as in the file panel. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class WelcomeLostFileTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val plan = Uri.parse("content://chat/1/plan.md")
    private val calls = mutableListOf<String>()

    private fun show(hasCopy: Boolean = false, isLoading: Boolean = false, canFind: Boolean = true) {
        val find: (Uri) -> Unit = { calls += "find $it" }
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                WelcomeScreen(
                    recentFiles = listOf(RecentFileUi(plan, "plan.md", 1L, available = false, hasCopy = hasCopy)),
                    isLoading = isLoading,
                    onOpenRecent = { calls += "open $it" },
                    onRemoveRecent = { calls += "remove $it" },
                    onFindFileAgain = find.takeIf { canFind },
                )
            }
        }
        composeRule.onNodeWithText("plan.md").performScrollTo()
    }

    private fun tap(text: String) {
        composeRule.onNodeWithText(text).performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun aTapSaysWhyAndTheFileCanBeFoundAgain() {
        show()
        tap("plan.md")
        composeRule.onNodeWithText("PilcrowMD no longer has access to this file", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        tap("Find again")
        assertEquals(listOf("find $plan"), calls)
    }

    @Test
    fun theRowCanBeRemovedFromTheSheet() {
        show()
        tap("plan.md")
        tap("Remove from Recent")
        assertEquals(listOf("remove $plan"), calls)
    }

    @Test
    fun aBuildWithoutTheFileFinderOffersOnlyRemove() {
        show(canFind = false)
        tap("plan.md")
        composeRule.onNodeWithText("Remove from Recent").assertIsDisplayed()
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
    }

    @Test
    fun aRowWithASavedCopyOpensAndTalkBackSaysSo() {
        show(hasCopy = true)
        val config = composeRule.onNodeWithText("plan.md").fetchSemanticsNode().config
        assertEquals("Saved copy", config.getOrNull(SemanticsProperties.StateDescription))
        tap("plan.md")
        assertEquals(listOf("open $plan"), calls)
    }

    @Test
    fun whileAFileLoadsATapDoesNothing() {
        show(isLoading = true)
        tap("plan.md")
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }
}
