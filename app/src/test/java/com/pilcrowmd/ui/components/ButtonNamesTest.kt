// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.pilcrowmd.R
import com.pilcrowmd.domain.model.HeadingNode
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.testing.readerModelFor
import com.pilcrowmd.ui.screen.TransientBanner
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.ListingUi
import com.pilcrowmd.viewmodel.NotesFoldersUiState
import com.pilcrowmd.viewmodel.PanelRecentRow
import com.pilcrowmd.viewmodel.RecentFileUi
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A174 (GitHub #56): a long-press on any icon-only button shows its name and does not trigger it. Each
 * test goes through every icon-only button of one screen: the ones listed, which must be all the screen
 * has ([iconOnly] finds them in the semantics tree), so a button added later without a name fails here.
 * Native graphics: real text heights, so the reader has something to scroll.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h1200dp-night-mdpi")
class ButtonNamesTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val call: () -> Unit = { calls += "called" }

    /** A button TalkBack names from its description, with no text drawn beside its icon. */
    private val iconOnly = SemanticsMatcher("an icon-only button") {
        val texts = it.config.getOrElse(SemanticsProperties.Text) { emptyList() }
        SemanticsActions.OnClick in it.config && SemanticsProperties.ContentDescription in it.config && texts.isEmpty()
    }

    /** A licence's row: a button, unlike the Close arrow without a description. */
    private val licenseRow = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and
        SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                Box(Modifier.fillMaxSize().background(DarkColorScheme.primaryBackground)) { content() }
            }
        }
    }

    private fun names(): List<String> = composeRule.onAllNodes(iconOnly).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].single() }

    private fun tooltips(name: String): Int =
        composeRule.onAllNodes(hasText(name)).fetchSemanticsNodes(atLeastOneRootRequired = false).size

    private fun assertLongPressNames(button: SemanticsNodeInteraction, name: String) {
        // Not always 0: the Files screen's text also has an "Add folder" of its own.
        val before = tooltips(name)
        button.performTouchInput { longClick() }
        assertEquals("$name: not shown by a long-press", before + 1, tooltips(name))
        // Its own time runs out before the next button.
        composeRule.mainClock.advanceTimeBy(TOOLTIP_GONE_MS)
        assertEquals("$name: stays", before, tooltips(name))
    }

    /** Every icon-only button on screen is one of [expected], shows its name, and is not triggered by that. */
    private fun assertNames(vararg expected: String) {
        assertEquals(expected.toList().sorted(), names().sorted())
        // Nothing added for TalkBack: the tooltip library's own input would put a long-press action on a
        // node of its own around each button.
        val added = SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and
            SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick)
        val addedNodes = composeRule.onAllNodes(added, useUnmergedTree = true)
        assertEquals(0, addedNodes.fetchSemanticsNodes(atLeastOneRootRequired = false).size)
        expected.forEach { name ->
            assertLongPressNames(composeRule.onNodeWithContentDescription(name), name)
        }
        assertEquals("a long-press triggered a button", emptyList<String>(), calls)
    }

    @Composable
    private fun Toolbar(mode: ViewMode, saving: Boolean = false, undoRedo: UndoRedoState = UndoRedoState(true, true)) {
        val editing = mode == ViewMode.EDITOR
        PilcrowToolbar(
            currentMode = mode,
            onModeSelected = { call() },
            onSave = call,
            onClose = call,
            onSearch = call,
            onTOC = call,
            onExportPdf = call,
            isSaving = saving,
            onUndo = call.takeIf { editing },
            onRedo = call.takeIf { editing },
            undoRedo = undoRedo,
            onMenuOpenChanged = { if (it) call() },
            starred = false,
            onToggleStar = call,
            onTogglePanel = call,
        )
    }

    @Test
    fun topBarInReadMode() {
        // Below the tooltip's place, so it is drawn over the bar as on a phone with its status bar.
        show { Box(Modifier.padding(top = 100.dp)) { Toolbar(ViewMode.READER) } }
        assertNames(
            "Show files",
            "Edit",
            "Favorite",
            "Search",
            "Contents",
            "Export as PDF",
            "More actions",
            "Close file",
        )
    }

    @Test
    fun topBarInEditMode() {
        show { Toolbar(ViewMode.EDITOR) }
        assertNames("Show files", "Read", "Search", "Contents", "Save", "Undo", "Redo", "More actions", "Close file")
    }

    @Test
    fun disabledTopBarButtonsAnswerToo() {
        show { Toolbar(ViewMode.EDITOR, saving = true, undoRedo = UndoRedoState(canUndo = false, canRedo = false)) }
        composeRule.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Close file").assertIsNotEnabled()
        assertNames("Show files", "Read", "Search", "Contents", "Saving", "Undo", "Redo", "More actions", "Close file")
    }

    @Test
    fun formattingBar() {
        show {
            Box(Modifier.padding(top = 300.dp)) {
                FormattingBar(
                    onAction = { call() },
                    onUndo = call,
                    onRedo = call,
                    undoRedo = UndoRedoState(canUndo = false, canRedo = true),
                )
            }
        }
        composeRule.onNodeWithContentDescription("More formatting").performClick()
        assertNames(
            "Bold", "Italic", "Heading", "Bulleted list", "Checkbox", "Link",
            "Inline code", "Quote", "Table", "Strikethrough", "Divider", "Outdent", "Indent",
            "Undo", "Redo", "More formatting",
        )
    }

    @Test
    fun searchBarWithNoMatchToGoTo() {
        show { SearchBar(query = "x", matchCount = 0, onPrevious = call, onNext = call, onClose = call) }
        composeRule.onNodeWithContentDescription("Next match").assertIsNotEnabled()
        assertNames("Previous match", "Next match", "Close search")
    }

    @Test
    fun contentsFoldArrows() {
        val headings = listOf(HeadingNode(1, "Guide", 0), HeadingNode(2, "Reading", 1), HeadingNode(3, "Themes", 2))
        show { HeadingsDrawer(headings = headings, onHeadingSelected = { call() }) }
        assertNames("Collapse Guide", "Collapse Reading")
    }

    @Test
    fun diagramViewer() {
        show { DiagramViewer(ImageBitmap(20, 10), onClose = call) }
        assertNames("Close diagram")
    }

    @Test
    fun filePanelRows() {
        val now = 1_800_000_000_000L
        val row = PanelRecentRow(Uri.parse("content://p/trip"), "trip.md", "Notes", now, available = true)
        show {
            FilePanel(
                selected = FilePanelTab.RECENT,
                onSelect = {},
                state = FilePanelState(recentRows = listOf(row), showUpdateNote = true, nowMillis = now),
                actions = FilePanelActions(
                    onOpenSettings = call,
                    onAddFavorite = { _, _ -> call() },
                    onOpenRecent = { call() },
                    onDismissUpdateNote = call,
                ),
            )
        }
        assertNames("Settings", "Dismiss update note", "Add to Favorites")
        // Not the row's menu, which a long-press elsewhere on the row still opens.
        assertEquals(0, tooltips("Remove from Recent"))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        assertEquals(1, tooltips("Remove from Recent"))
    }

    @Test
    fun aRowsMoreButton() {
        val menu = listOf(PanelMenuAction("Do it") { call() })
        show {
            Box(Modifier.padding(top = 100.dp)) {
                PanelRow(Icons.Outlined.Description, "trip.md", "Notes", onClick = call, menu = menu)
            }
        }
        assertNames("More options for trip.md")
        assertEquals("the row's menu opened", 0, tooltips("Do it"))
    }

    @Test
    fun filesScreenWithNoFolderTicked() {
        val noFolders = NotesFoldersUiState(emptyList(), ListingUi.NoFolders, null)
        show { FilesScreen(noFolders, onBack = call, onAddFolder = call) }
        composeRule.onNodeWithContentDescription("More actions").assertIsNotEnabled()
        assertNames("Back", "Add folder", "More actions")
    }

    @Test
    fun settings() {
        show {
            SettingsScreen(
                onClose = call,
                onPreviewFontScaleChanged = { call() },
                onEditorFontScaleChanged = { call() },
            )
        }
        // The two text size rows have the same pair of names.
        assertEquals(
            listOf("Close Settings", "Larger text", "Larger text", "Smaller text", "Smaller text"),
            names().sorted(),
        )
        listOf("Close Settings", "Smaller text", "Larger text").forEach { name ->
            val all = composeRule.onAllNodes(iconOnly and hasDescription(name))
            repeat(all.fetchSemanticsNodes().size) { assertLongPressNames(all[it].performScrollTo(), name) }
        }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun licensesAndALicensesPage() {
        show { LicensesScreen(onClose = call) }
        assertNames("Close")
        composeRule.onAllNodes(licenseRow).onFirst().performClick()
        assertNames("Back")
    }

    @Test
    fun noticeBanner() {
        show { Box(Modifier.padding(top = 100.dp)) { TransientBanner(onClick = call, onClose = call) } }
        assertNames("Close notice")
    }

    @Test
    fun welcomeScreen() {
        val recent = RecentFileUi(Uri.parse("content://p/trip"), "trip.md", 0L, available = true)
        show {
            WelcomeScreen(
                recentFiles = listOf(recent),
                onOpenRecent = { call() },
                onRemoveRecent = { call() },
                onOpenSettings = call,
            )
        }
        assertNames("Settings", "Remove from Recent")
    }

    @Test
    @Config(qualifiers = "w384dp-h832dp-night-mdpi")
    fun jumpButtonsAndTheFootnoteArrow() {
        // With touch exploration the jump buttons stay on screen; without, they go 1.5 s after a scroll.
        val accessibility = composeRule.activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(accessibility).setEnabled(true)
        shadowOf(accessibility).setTouchExplorationEnabled(true)
        val text = (1..60).joinToString("\n\n") { "Paragraph $it." } + "\n\nRef[^1].\n\n[^1]: The note.\n"
        show {
            val context = LocalContext.current
            val renderer = remember { MarkwonRenderer(context) }
            MarkdownPreview(
                model = remember { renderer.readerModelFor(text) },
                renderer = renderer,
                mermaidRenderer = NullMermaidRenderer,
            )
        }
        assertNames("Scroll to top", "Scroll to bottom")
        assertTrue("the end was reached by a long-press", backArrow() == null)

        composeRule.onNodeWithContentDescription("Scroll to bottom").performClick()
        composeRule.waitForIdle()
        val arrow = backArrow()
        assertNotNull("precondition: the note's arrow is on screen", arrow)
        val name = "Back to the footnote reference"
        assertEquals(0, tooltips(name))
        composeRule.runOnUiThread { assertTrue("the arrow took the long-press", arrow!!.performLongClick()) }
        composeRule.waitForIdle()
        assertEquals(1, tooltips(name))
        // TalkBack is offered no long-press on it, as before.
        assertFalse(arrow!!.createAccessibilityNodeInfo().isLongClickable)
    }

    @Test
    fun aTapStillTriggersTheButtonAndShowsNoName() {
        show { Toolbar(ViewMode.READER) }
        composeRule.onNodeWithContentDescription("Search").performClick()
        assertEquals(listOf("called"), calls)
        assertEquals(0, tooltips("Search"))
    }

    @Test
    fun aSwipeThatStartsOnAButtonStillScrollsTheFormattingBar() {
        show {
            Box(Modifier.padding(top = 300.dp, end = 500.dp)) {
                FormattingBar(onAction = { call() }, onUndo = call, onRedo = call)
            }
        }
        val before = composeRule.onNodeWithContentDescription("Bold").fetchSemanticsNode().positionInRoot.x
        composeRule.onNodeWithContentDescription("Italic").performTouchInput {
            down(center)
            repeat(DRAG_STEPS) { moveBy(Offset(-DRAG_STEP_PX, 0f)) }
            // Longer than a long-press, with the finger still down.
            advanceEventTime(HOLD_MS)
            up()
        }
        composeRule.waitForIdle()
        val after = composeRule.onNodeWithContentDescription("Bold").fetchSemanticsNode().positionInRoot.x
        assertTrue("the bar did not scroll ($before to $after)", after < before)
        assertEquals(0, tooltips("Italic"))
        assertEquals(emptyList<String>(), calls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aHoveringMouseShowsTheName() {
        show { Toolbar(ViewMode.READER) }
        composeRule.onNodeWithContentDescription("Contents").performMouseInput { enter(center) }
        composeRule.waitForIdle()
        assertEquals(1, tooltips("Contents"))
    }

    private fun hasDescription(name: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(name))

    private fun backArrow(): View? {
        fun find(view: View): View? = when {
            view.id == R.id.footnote_back_link && view.isShown -> view
            view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        return find(composeRule.activity.window.decorView)
    }

    private companion object {
        const val TOOLTIP_GONE_MS = 3_000L
        const val DRAG_STEPS = 8
        const val DRAG_STEP_PX = 20f
        const val HOLD_MS = 900L
    }
}
