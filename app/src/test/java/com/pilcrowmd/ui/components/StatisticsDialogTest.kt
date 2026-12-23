// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Statistics dialog (issue #51): each row is ONE item for TalkBack (name and value in a single
 * content description, the visible texts cleared from the merged tree), the reading time is spoken in
 * words, the Headings row is left out for plain text, and the numbers and plurals follow the locale.
 * Expected German and Polish texts are copied from `values-de` and `values-pl`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class StatisticsDialogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var dismissals = 0

    private fun show(stats: DocumentStats?) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                StatisticsDialog(stats = stats, onDismiss = { dismissals++ })
            }
        }
        composeRule.waitForIdle()
    }

    private val markdown = DocumentStats(
        words = 1234,
        characters = 5678,
        charactersWithoutSpaces = 4567,
        paragraphs = 28,
        lines = 64,
        headings = 7,
        readingWords = 1234,
    )

    private fun readingTime(minutes: Int, headings: Int? = 7) =
        markdown.copy(headings = headings, readingWords = DocumentStats.WORDS_PER_MINUTE * minutes)

    private fun descriptionStartsWith(prefix: String) = SemanticsMatcher("content description starts with $prefix") {
        it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { text -> text.startsWith(prefix) } == true
    }

    // --- rows ---

    @Test
    fun `a markdown document shows each count as one item with its name and value`() {
        show(markdown)
        listOf(
            "Words: 1,234",
            "Characters: 5,678",
            "Characters without spaces: 4,567",
            "Paragraphs: 28",
            "Lines: 64",
            "Headings: 7",
            "Reading time: 6 minutes",
        ).forEach { composeRule.onNodeWithContentDescription(it).assertExists() }
        // One item for TalkBack: the visible label is cleared from the merged tree ...
        composeRule.onAllNodesWithText("Words").assertCountEquals(0)
        // ... while it is still drawn, next to its value.
        composeRule.onAllNodesWithText("Words", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("1,234", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("Counts the text as Read mode shows it. Reading time: 230 words a minute.")
            .assertExists()
    }

    @Test
    fun `plain text leaves the Headings row out and says it counts the text as written`() {
        show(markdown.copy(headings = null))
        composeRule.onNodeWithContentDescription("Words: 1,234").assertExists()
        composeRule.onAllNodes(descriptionStartsWith("Headings")).assertCountEquals(0)
        composeRule.onAllNodesWithText("Headings", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithText("Counts the text as written. Reading time: 230 words a minute.").assertExists()
    }

    @Test
    fun `Markdown too long to count as Read mode shows it says it was counted as written`() {
        show(markdown.copy(headings = null, tooLargeForMarkdown = true))
        composeRule.onAllNodes(descriptionStartsWith("Headings")).assertCountEquals(0)
        composeRule.onNodeWithText(
            "This file is too long to count as Read mode shows it, so the text is counted as written. " +
                "Reading time: 230 words a minute.",
        ).assertExists()
    }

    @Test
    fun `while counting the dialog says so and shows no numbers`() {
        show(null)
        composeRule.onNodeWithText("Counting…").assertExists()
        composeRule.onAllNodes(descriptionStartsWith("Words")).assertCountEquals(0)
        composeRule.onAllNodes(descriptionStartsWith("Reading time")).assertCountEquals(0)
    }

    // --- reading time ---

    @Test
    fun `under 230 words the reading time is under a minute`() {
        show(markdown.copy(readingWords = DocumentStats.WORDS_PER_MINUTE - 1))
        composeRule.onNodeWithContentDescription("Reading time: under a minute").assertExists()
        composeRule.onAllNodesWithText("< 1 min", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `twelve minutes read as minutes only`() {
        show(readingTime(minutes = 12))
        composeRule.onNodeWithContentDescription("Reading time: 12 minutes").assertExists()
        composeRule.onAllNodesWithText("12 min", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `228 minutes read as hours and minutes`() {
        show(readingTime(minutes = 228))
        composeRule.onNodeWithContentDescription("Reading time: 3 hours 48 minutes").assertExists()
        composeRule.onAllNodesWithText("3 h 48 min", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `120 minutes read as whole hours`() {
        show(readingTime(minutes = 120))
        composeRule.onNodeWithContentDescription("Reading time: 2 hours").assertExists()
        composeRule.onAllNodesWithText("2 h", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `61 minutes use the singular for both parts`() {
        show(readingTime(minutes = 61))
        composeRule.onNodeWithContentDescription("Reading time: 1 hour 1 minute").assertExists()
        composeRule.onAllNodesWithText("1 h 1 min", useUnmergedTree = true).assertCountEquals(1)
    }

    // --- Close ---

    @Test
    fun `Close calls onDismiss once`() {
        show(markdown)
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissals)
    }

    // --- languages ---

    @Test
    @Config(qualifiers = "de-$PHONE")
    fun `German names the row and groups digits with a full stop`() {
        show(markdown)
        composeRule.onNodeWithContentDescription("Wörter: 1.234").assertExists()
        composeRule.onNodeWithContentDescription("Zeichen ohne Leerzeichen: 4.567").assertExists()
    }

    @Test
    @Config(qualifiers = "pl-$PHONE")
    fun `Polish reads 228 minutes with the few and many forms`() {
        show(readingTime(minutes = 228))
        composeRule.onNodeWithContentDescription("Czas czytania: 3 godziny 48 minut").assertExists()
    }

    @Test
    @Config(qualifiers = "pl-$PHONE")
    fun `Polish reads 61 minutes with the singular forms`() {
        show(readingTime(minutes = 61))
        composeRule.onNodeWithContentDescription("Czas czytania: 1 godzina 1 minuta").assertExists()
    }

    @Test
    @Config(qualifiers = "pl-$PHONE")
    fun `Polish reads 5 minutes with the many form`() {
        show(readingTime(minutes = 5))
        composeRule.onNodeWithContentDescription("Czas czytania: 5 minut").assertExists()
    }
}

private const val PHONE = "w384dp-h832dp-night-xxhdpi"
