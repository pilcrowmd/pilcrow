// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.FolderRowUi
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A149: scrolled to the end, the last row's ⋮ (S8-A152: its star, on rows that have one) is clear of
 * the panel's buttons (S8-A157: labelled, in place of the +), on every tab that has them and inside a
 * folder, phone portrait and landscape, and in a long language at twice the font size. The list
 * is scrolled by Compose input and read back from the semantics tree, so `waitForIdle` after the scroll
 * is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PORTRAIT)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths, so a long label wraps and the buttons grow
class FilePanelFabClearanceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L
    private val count = 20
    private val lastName = "note${count - 1}.md"

    private fun show(tab: FilePanelTab, state: FilePanelState) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(selected = tab, onSelect = {}, state = state)
            }
        }
    }

    /** The top of the tab's buttons: the highest of the buttons labelled [labels]. */
    private fun buttonsTop(labels: List<String>): Float =
        labels.minOf { composeRule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }

    private fun scrollToEnd(lastIndex: Int) {
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(lastIndex)
        composeRule.waitForIdle()
    }

    /** S8-A154: a My folders row has no ⋮ (a swipe removes it); the last row itself ends above the buttons. */
    private fun assertLastRowClearOfButtons(case: String, labels: List<String>) {
        scrollToEnd(count - 1)
        val row = composeRule.onNodeWithText(lastName).fetchSemanticsNode().boundsInRoot
        val top = buttonsTop(labels)
        assertTrue("$case: last row $row must end above the buttons (top $top)", row.bottom <= top)
    }

    /**
     * S8-A152: Recent rows and a folder's notes have a star where the ⋮ was. Scrolled to the end, the
     * lowest star laid out is the last row's; it must end above the buttons. S8-A157: on Recent the
     * Browse all files line follows the last row, and it must end above them too.
     */
    private fun assertLastStarClearOfButtons(case: String, labels: List<String>, footer: String? = null) {
        scrollToEnd(if (footer != null) count else count - 1)
        val stars = composeRule
            .onAllNodesWithContentDescription(composeRule.activity.getString(R.string.file_panel_add_favorite))
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
        assertTrue("$case: no star laid out", stars.isNotEmpty())
        val star = stars.maxByOrNull { it.bottom }!!
        val top = buttonsTop(labels)
        assertTrue("$case: last row's star $star must end above the buttons (top $top)", star.bottom <= top)
        if (footer != null) {
            val line = composeRule.onNodeWithText(footer).fetchSemanticsNode().boundsInRoot
            assertTrue("$case: the line $line must end above the buttons (top $top)", line.bottom <= top)
        }
    }

    private fun text(id: Int) = composeRule.activity.getString(id)

    private fun recent() {
        val rows = List(count) { PanelRecentRow(Uri.parse("content://p/$it"), "note$it.md", "Notes", now, true) }
        show(FilePanelTab.RECENT, FilePanelState(recentRows = rows, nowMillis = now))
        assertLastStarClearOfButtons(
            "Recent",
            listOf(text(R.string.welcome_open_file), text(R.string.welcome_create_file)),
            footer = text(R.string.welcome_browse_all_files),
        )
    }

    private fun folders() {
        val rows = List(count) { FolderRowUi(Uri.parse("content://p/tree/$it"), "note$it.md", null, true, false) }
        show(FilePanelTab.MY_FOLDERS, FilePanelState(folderRows = rows, nowMillis = now))
        assertLastRowClearOfButtons("My folders", listOf(text(R.string.files_add_folder)))
    }

    private fun insideAFolder() {
        val rows = List(count) { PanelFolderRow.Note("n$it", "note$it.md", Uri.parse("content://p/$it"), now, false) }
        show(
            FilePanelTab.MY_FOLDERS,
            FilePanelState(openFolder = PanelFolderUi.Shown(listOf("Notes"), emptyList(), rows), nowMillis = now),
        )
        assertLastStarClearOfButtons("Inside a folder", listOf(text(R.string.file_panel_new_file_here)))
    }

    @Test
    fun recentPortrait() = recent()

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun recentLandscape() = recent()

    /** S8-A180: a low list has no room above the buttons; the Undo snackbar was squeezed to nothing there. */
    private fun undoIsWholeAndClearOfButtons() {
        composeRule.mainClock.autoAdvance = false
        val row = PanelRecentRow(Uri.parse("content://p/0"), lastName, "Notes", now, true)
        show(FilePanelTab.RECENT, FilePanelState(recentRows = listOf(row), nowMillis = now))
        composeRule.onNodeWithText(lastName).performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(1_000)

        val undo = composeRule.onNodeWithText(text(R.string.toolbar_undo)).fetchSemanticsNode()
        assertEquals("Undo is drawn whole", undo.size.height.toFloat(), undo.boundsInRoot.height, 0.5f)
        assertTrue("and has a height to tap", undo.boundsInRoot.height > 0)
        for (label in listOf(R.string.welcome_open_file, R.string.welcome_create_file)) {
            val button = composeRule.onNodeWithText(text(label)).fetchSemanticsNode().boundsInRoot
            assertFalse("Undo ${undo.boundsInRoot} must not touch $button", undo.boundsInRoot.overlaps(button))
        }
    }

    @Test
    fun undoPortrait() = undoIsWholeAndClearOfButtons()

    @Test
    @Config(qualifiers = LOW_LANDSCAPE)
    fun undoLandscape() = undoIsWholeAndClearOfButtons()

    @Test
    fun foldersPortrait() = folders()

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun foldersLandscape() = folders()

    @Test
    fun insideAFolderPortrait() = insideAFolder()

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun insideAFolderLandscape() = insideAFolder()

    // S8-A157: the labels make the buttons taller in a long language at a large font scale (a label
    // may wrap); the room under the list grows with them, so the last row still clears them.
    @Test
    @Config(qualifiers = "de-$PORTRAIT", fontScale = 2f)
    fun recentGermanAtTwiceTheFontSize() = recent()

    @Test
    @Config(qualifiers = "pl-$PORTRAIT", fontScale = 2f)
    fun insideAFolderPolishAtTwiceTheFontSize() = insideAFolder()
}

private const val PORTRAIT = "w411dp-h891dp-night-xxhdpi"
private const val LANDSCAPE = "w891dp-h411dp-night-xxhdpi"

/** What a phone of 360 x 780 dp has left on its side, under the status bar and above the gesture bar. */
private const val LOW_LANDSCAPE = "w780dp-h336dp-land-night-xxhdpi"
