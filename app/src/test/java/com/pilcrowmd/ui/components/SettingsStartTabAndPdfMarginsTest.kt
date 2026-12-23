// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S8-A171: the "Start tab" and "PDF margins" rows of Settings. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class SettingsStartTabAndPdfMarginsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val tabs = mutableListOf<StartTab>()
    private val margins = mutableListOf<PdfMargins>()

    private fun show(showStartTab: Boolean = true) {
        composeRule.setContent {
            Box(Modifier.fillMaxSize().background(DarkColorScheme.primaryBackground)) {
                CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                    SettingsScreen(
                        showStartTab = showStartTab,
                        startTab = StartTab.FAVORITES,
                        onStartTabSelected = { tabs += it },
                        pdfMargins = PdfMargins.NARROW,
                        onPdfMarginsSelected = { margins += it },
                        appVersion = "1.0.0",
                    )
                }
            }
        }
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val isRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    /** One TalkBack stop that reads the name, then the current value, as a button. */
    @Test
    fun `each row is read as one button with its name and value`() {
        show()
        composeRule.onNodeWithText("Start tab").assert(isButton).assertTextEquals("Start tab", "Favorites")
        composeRule.onNodeWithText("PDF margins").assert(isButton).assertTextEquals("PDF margins", "Narrow")
    }

    @Test
    fun `the start tab dialog marks the current tab and reports a new one`() {
        show()
        composeRule.onNodeWithText("Start tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Favorites") and isRadio).assertIsSelected()
        composeRule.onNode(hasText("Recent") and isRadio).assertIsDisplayed()
        composeRule.onNode(hasText("My folders") and isRadio).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(StartTab.MY_FOLDERS), tabs)
        composeRule.onAllNodes(isRadio and hasText("My folders")).assertCountEquals(0)
    }

    @Test
    fun `the margins dialog marks the current choice and reports a new one`() {
        show()
        composeRule.onNodeWithText("PDF margins").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Narrow") and isRadio).assertIsSelected()
        composeRule.onNode(hasText("Normal") and isRadio).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(PdfMargins.NORMAL), margins)
    }

    @Test
    fun `a build without the file panel has no start tab row`() {
        show(showStartTab = false)
        composeRule.onAllNodesWithText("Start tab").assertCountEquals(0)
        composeRule.onNodeWithText("PDF margins").assertExists()
    }
}
