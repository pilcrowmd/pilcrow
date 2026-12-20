// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A157: every panel button carries its label in full. In a long language at twice the font size a
 * label may wrap or the button grow, but the label is never cut and the button stays inside the pane.
 * Read back from the laid-out semantics tree after `setContent`, which waits for layout. Native
 * graphics, so text is measured with real fonts (the legacy mode gives about 1 px per character).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilePanelButtonsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L

    private fun show(tab: FilePanelTab, state: FilePanelState) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(selected = tab, onSelect = {}, state = state)
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertWhole(id: Int) {
        val label = composeRule.activity.getString(id)
        val button = composeRule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val text = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        text.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertTrue("$label: no text layout", layouts.isNotEmpty())
        val layout = layouts.first()
        // Whole: every character laid out on some line (no max lines, no ellipsis), no line below the
        // text's box, and (below) the box inside its tap target and clear of every icon button.
        assertTrue(
            "$label: ends at ${layout.getLineEnd(layout.lineCount - 1)} of ${label.length}",
            layout.getLineEnd(layout.lineCount - 1) == label.length,
        )
        assertFalse("$label: lines below its box (${layout.lineCount} lines)", layout.didOverflowHeight)
        val box = text.boundsInRoot
        assertTrue("$label: tag $box must sit inside its tap target $button (sides)", box.left >= button.left)
        assertTrue("$label: tag $box must sit inside its tap target $button (sides)", box.right <= button.right)
        assertTrue("$label: tag $box must sit inside its tap target $button (top)", box.top >= button.top)
        assertTrue("$label: tag $box must sit inside its tap target $button (bottom)", box.bottom <= button.bottom)
        // Round 3 (19 Dec): the tag's pill never overlaps its button or the other one.
        val pill = pills().single { it.contains(box.center) }
        val icons = icons()
        assertTrue("$label: no icon buttons", icons.isNotEmpty())
        icons.forEach { icon ->
            assertFalse("$label: pill $pill overlaps an icon button $icon", pill.overlaps(icon))
        }
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$label: button $button must stay inside the pane $root",
            button.left >= root.left && button.right <= root.right,
        )
    }

    private fun icons(): List<Rect> = composeRule.onAllNodesWithTag(PANEL_BUTTON_TAG, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot }

    private fun pills(): List<Rect> = composeRule.onAllNodesWithTag(PANEL_TAG_PILL, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot }

    private fun assertEveryLabelWhole() {
        show(FilePanelTab.RECENT, FilePanelState(nowMillis = now))
        assertWhole(R.string.welcome_open_file)
        assertWhole(R.string.welcome_create_file)
    }

    private fun assertFolderLabelsWhole() {
        show(FilePanelTab.MY_FOLDERS, FilePanelState(nowMillis = now))
        assertWhole(R.string.files_add_folder)
    }

    private fun assertInsideAFolderLabelWhole() {
        val rows = listOf(PanelFolderRow.Note("n", "note.md", Uri.parse("content://p/n"), now, false))
        show(
            FilePanelTab.MY_FOLDERS,
            FilePanelState(openFolder = PanelFolderUi.Shown(listOf("Notes"), emptyList(), rows), nowMillis = now),
        )
        assertWhole(R.string.file_panel_new_file_here)
    }

    @Test
    @Config(qualifiers = "de-$PHONE", fontScale = 2f)
    fun recentGerman() = assertEveryLabelWhole()

    @Test
    @Config(qualifiers = "de-$PHONE", fontScale = 2f)
    fun myFoldersGerman() = assertFolderLabelsWhole()

    @Test
    @Config(qualifiers = "fr-$PHONE", fontScale = 2f)
    fun insideAFolderFrench() = assertInsideAFolderLabelWhole()

    @Test
    @Config(qualifiers = "pl-$PHONE", fontScale = 2f)
    fun recentPolish() = assertEveryLabelWhole()

    @Test
    @Config(qualifiers = "pl-$PHONE", fontScale = 2f)
    fun insideAFolderPolish() = assertInsideAFolderLabelWhole()
}

/** A small phone, where the labels have the least room. */
private const val PHONE = "w360dp-h640dp-night-xhdpi"
