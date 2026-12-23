// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import com.pilcrowmd.storage.PanelButton
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A174: the label beside a file panel button shows until that button was tapped once: it stays under
 * the finger and is gone the next time the panel shows, each button on its own. TalkBack always gets
 * the name, once. What is kept across a restart: LocalPanelHintStoreTest, FilePanelViewModelTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelButtonLabelsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var tapped by mutableStateOf<Set<PanelButton>?>(emptySet())
    private var tab by mutableStateOf(FilePanelTab.RECENT)
    private var writable by mutableStateOf(true)
    private var openFolder by mutableStateOf<PanelFolderUi?>(null)
    private val calls = mutableListOf<String>()

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
            FilePanel(
                selected = tab,
                onSelect = {},
                state = FilePanelState(
                    tappedButtons = tapped,
                    openFolder = openFolder,
                    openFolderWritable = writable,
                    nowMillis = 0L,
                ),
                actions = FilePanelActions(
                    onOpenFile = { calls += "open" },
                    onNewFile = { calls += "new" },
                    onAddFolder = { calls += "folder" },
                    onNewFileHere = { calls += "here" },
                    onButtonTapped = { tapped = tapped?.plus(it) },
                ),
            )
        }
    }

    /** The app is left (a picker, Home) and comes back. */
    private fun leaveAndReturn() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    private fun button(name: String) = composeRule.onNode(clickable and (hasText(name) or hasContentDescription(name)))

    private val clickable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

    private fun labels(): List<String> = composeRule.onAllNodesWithTag(PANEL_TAG_PILL, useUnmergedTree = true)
        .fetchSemanticsNodes(atLeastOneRootRequired = false)
        .map { it.children.single().config[SemanticsProperties.Text].single().text }

    private fun icons() = composeRule.onAllNodesWithTag(PANEL_BUTTON_TAG, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot }

    /** What TalkBack reads for the panel's buttons, in its order: each stop's text and description. */
    private fun spoken(): List<String> = composeRule.onAllNodes(clickable).fetchSemanticsNodes()
        .map { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } +
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        }
        .filter { said -> said.any { it in NAMES } }
        .map { it.joinToString() }

    @Test
    fun aFirstTapTakesThatLabelAwayTheNextTimeThePanelShows() {
        show()
        assertEquals(listOf("New file", "Open file"), labels())

        button("Open file").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open"), calls)
        assertEquals("not under the finger", listOf("New file", "Open file"), labels())

        val places = icons()
        leaveAndReturn()
        assertEquals("only the tapped one's", listOf("New file"), labels())
        assertEquals("the buttons keep their places", places, icons())

        button("New file").performClick()
        leaveAndReturn()
        assertEquals(emptyList<String>(), labels())
        assertEquals("the buttons keep their places", places, icons())

        // Without its label the button works as before.
        button("Open file").performClick()
        assertEquals(listOf("open", "new", "open"), calls)
    }

    @Test
    fun anotherTabAndBackIsNotShowingThePanelAgain() {
        show()
        button("Open file").performClick()
        tab = FilePanelTab.MY_FOLDERS
        composeRule.waitForIdle()
        assertEquals("precondition: the other tab", listOf("Add folder"), labels())
        tab = FilePanelTab.RECENT
        composeRule.waitForIdle()
        assertEquals(listOf("New file", "Open file"), labels())
    }

    @Test
    fun theFolderButtonsCountOnTheirOwn() {
        tab = FilePanelTab.MY_FOLDERS
        show()
        assertEquals(listOf("Add folder"), labels())
        button("Add folder").performClick()
        leaveAndReturn()
        assertEquals(emptyList<String>(), labels())

        val rows = listOf(PanelFolderRow.Note("n", "note.md", Uri.parse("content://p/n"), 0L, false))
        openFolder = PanelFolderUi.Shown(listOf("Notes"), emptyList(), rows)
        composeRule.waitForIdle()
        assertEquals(listOf("New file here"), labels())
        button("New file here").performClick()
        leaveAndReturn()
        assertEquals(emptyList<String>(), labels())
        assertEquals(listOf("folder", "here"), calls)
    }

    @Test
    fun noLabelFlashesBeforeTheStoreHasAnswered() {
        tapped = null
        show()
        assertEquals(emptyList<String>(), labels())
        tapped = setOf(PanelButton.OPEN_FILE)
        composeRule.waitForIdle()
        assertEquals(listOf("New file"), labels())
    }

    @Test
    fun talkBackReadsEachButtonOnceInTheSameOrderWithAndWithoutLabels() {
        show()
        assertEquals(listOf("New file", "Open file"), spoken())
        tapped = setOf(PanelButton.OPEN_FILE, PanelButton.NEW_FILE)
        leaveAndReturn()
        assertEquals("precondition: no labels", emptyList<String>(), labels())
        assertEquals(listOf("New file", "Open file"), spoken())
    }

    @Test
    fun aLongPressShowsTheNameWithoutTappingAlsoWhenDisabled() {
        tapped = PanelButton.entries.toSet()
        show()
        listOf("New file", "Open file").forEach(::assertNamed)

        tab = FilePanelTab.MY_FOLDERS
        composeRule.waitForIdle()
        assertNamed("Add folder")

        val rows = listOf(PanelFolderRow.Note("n", "note.md", Uri.parse("content://p/n"), 0L, false))
        openFolder = PanelFolderUi.Shown(listOf("Notes"), emptyList(), rows)
        writable = false
        composeRule.waitForIdle()
        button("New file here").assertIsNotEnabled()
        assertNamed("New file here")
        assertEquals(emptyList<String>(), calls)
    }

    private fun assertNamed(name: String) {
        fun shown() = composeRule.onAllNodes(hasText(name)).fetchSemanticsNodes(atLeastOneRootRequired = false).size
        assertEquals(0, shown())
        button(name).performTouchInput { longClick() }
        assertEquals("$name: not shown by a long-press", 1, shown())
    }

    private companion object {
        val NAMES = setOf("New file", "Open file")
    }
}
