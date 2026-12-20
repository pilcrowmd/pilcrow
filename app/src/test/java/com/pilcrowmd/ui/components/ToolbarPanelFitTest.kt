// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.pilcrowmd.ui.screen.MIN_DOCUMENT_PANE_WIDTH
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A144 T11: the narrowest document pane beside the shown file panel, [MIN_DOCUMENT_PANE_WIDTH], is wide
 * enough for the widest reader toolbar with the panel button: every action keeps its full 42 dp width and
 * Close file ends inside the bar. The bar is laid out at exactly that width in a wider window, so only the
 * constant decides. Editor: Read, Files, Save, Undo, Redo, Search, Contents, More, Close. Reader: Edit,
 * Files, Favorite, Search, Contents, Export, More, Close.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1000dp-h1280dp-night-xxhdpi")
class ToolbarPanelFitTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(mode: ViewMode, starred: Boolean?) {
        val editing = mode == ViewMode.EDITOR
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                Box(Modifier.width(MIN_DOCUMENT_PANE_WIDTH)) {
                    PilcrowToolbar(
                        currentMode = mode,
                        onUndo = if (editing) ({}) else null,
                        onRedo = if (editing) ({}) else null,
                        starred = starred,
                        onTogglePanel = {},
                    )
                }
            }
        }
    }

    private fun assertEveryActionFits(labels: List<String>) {
        labels.forEach { label ->
            composeRule.onNodeWithContentDescription(label).assertIsDisplayed().assertWidthIsAtLeast(42.dp)
        }
        val right = composeRule.onNodeWithContentDescription("Close file").getUnclippedBoundsInRoot().right
        assertTrue("Close file right edge $right must be <= $MIN_DOCUMENT_PANE_WIDTH", right <= MIN_DOCUMENT_PANE_WIDTH)
    }

    @Test
    fun theEditorBarWithTheFilesButtonFits() {
        show(ViewMode.EDITOR, starred = null)
        assertEveryActionFits(
            listOf("Read", "Show files", "Save", "Undo", "Redo", "Search", "Contents", "More actions", "Close file"),
        )
    }

    @Test
    fun theReaderBarWithTheStarAndTheFilesButtonFits() {
        show(ViewMode.READER, starred = false)
        assertEveryActionFits(
            listOf("Edit", "Show files", "Favorite", "Search", "Contents", "Export as PDF", "More actions") +
                "Close file",
        )
    }
}
