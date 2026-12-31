// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A142 T4: the Recent tab of the file panel. Clicks are synchronous Compose input and the panel
 * calls back directly (no coroutine in play), so `waitForIdle` after each is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelRecentTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L
    private val trip = Uri.parse("content://p/trip")
    private val gone = Uri.parse("content://p/gone")
    private val calls = mutableListOf<String>()

    private val actions = FilePanelActions(
        onOpenRecent = { calls += "open $it" },
        onRemoveRecent = { calls += "remove $it" },
        onFindFileAgain = { calls += "find $it" },
        onAddFavorite = { uri, name -> calls += "fav $uri $name" },
        onRemoveFavorite = { calls += "unfav $it" },
        onSwipeHintShown = { calls += "hint" },
        onNewFile = { calls += "new" },
        onOpenFile = { calls += "pick" },
        onOpenAnyFile = { calls += "any" },
    )

    private fun show(
        rows: List<PanelRecentRow>,
        favorites: Set<Uri> = emptySet(),
        isLoading: Boolean = false,
        swipeHintPending: Boolean = false,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(
                        recentRows = rows,
                        favoriteUris = FavoriteSet(favorites),
                        isLoading = isLoading,
                        swipeHintPending = swipeHintPending,
                        nowMillis = now,
                    ),
                    actions = actions,
                )
            }
        }
    }

    private fun row(
        uri: Uri = trip,
        name: String = "trip.md",
        folder: String? = "Notes",
        available: Boolean = true,
        missing: Boolean = false,
    ) = PanelRecentRow(uri, name, folder, now - 2 * HOUR, available, missing)

    /** S8-A165: rows that change while a test runs, as the store's would. */
    private fun showChanging(initial: List<PanelRecentRow>): (List<PanelRecentRow>) -> Unit {
        var rows by mutableStateOf(initial)
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(recentRows = rows, nowMillis = now),
                    actions = actions,
                )
            }
        }
        // A write from the test thread reaches the composition once its apply notice is sent.
        return {
            rows = it
            Snapshot.sendApplyNotifications()
        }
    }

    @Test
    fun aRowShowsItsFolderAndWhenItWasOpened() {
        show(listOf(row(), row(gone, "plan.md", folder = null)))
        composeRule.onNodeWithText("trip.md").assertExists()
        composeRule.onNodeWithText("Notes · opened 2 hr. ago").assertExists()
        composeRule.onNodeWithText("Opened 2 hr. ago").assertExists()
    }

    @Test
    fun tappingARowOpensIt() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open $trip"), calls)
    }

    @Test
    fun aRowHasAStarAtItsEndInsteadOfAMoreButton() {
        show(listOf(row()))
        composeRule.onNodeWithContentDescription("More options for trip.md").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add to Favorites").assertExists()
    }

    @Test
    fun longPressOffersRemoveFromRecentOnly() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Recent").assertExists()
        composeRule.onAllNodesWithText("Add to Favorites").assertCountEquals(0)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aStarredFileLongPressStillOffersOnlyRemoveFromRecent() {
        show(listOf(row()), favorites = setOf(trip))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onAllNodesWithText("Add to Favorites").assertCountEquals(0)
        composeRule.onNodeWithText("Remove from Recent").assertExists()
    }

    @Test
    fun removeAsksFirstAndSaysTheFileStays() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Recent").performClick()
        composeRule.onNodeWithText(REMOVE_NOTE).assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNode(hasText("Remove from Recent")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun cancelRemovesNothing() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Recent").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aRowThatNeedsReopeningSaysSoAndATapSaysWhy() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("Notes · opened 2 hr. ago · needs reopening").assertExists()
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("PilcrowMD no longer has access to this file", substring = true).assertIsDisplayed()
        assertEquals("nothing opens and nothing is removed", emptyList<String>(), calls)
    }

    @Test
    fun `S8-A211 - the file of a row that needs reopening can be found again`() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find $trip"), calls)
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
    }

    @Test
    fun `S8-A211 - a row with a saved copy opens, and only TalkBack says what it opens`() {
        show(listOf(row(available = false).copy(hasCopy = true), row(gone, "plan.md")))
        val state = { name: String ->
            composeRule.onNodeWithText(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        }
        assertEquals("Saved copy", state("trip.md"))
        assertEquals("the file itself", null, state("plan.md"))
        composeRule.onNodeWithText("Saved copy", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open $trip"), calls)
    }

    @Test
    fun `S8-A211 - while a file loads, a tap on a row that needs reopening does nothing`() {
        show(listOf(row(available = false)), isLoading = true)
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    /** S8-A217: opens the Remove sheet of trip.md and checks that its body is [note] and no other. */
    private fun assertRemoveSays(row: PanelRecentRow, note: String) {
        show(listOf(row), favorites = setOf(trip))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Recent").performClick()
        for (each in listOf(REMOVE_NOTE, REMOVE_COPY_NOTE, REMOVE_LOST_NOTE)) {
            composeRule.onAllNodesWithText(each).assertCountEquals(if (each == note) 1 else 0)
        }
    }

    @Test
    fun `S8-A217 - removing a row says that its saved copy goes too`() =
        assertRemoveSays(row(available = false).copy(hasCopy = true), REMOVE_COPY_NOTE)

    @Test
    fun `S8-A217 - so it does when the file itself still opens`() =
        assertRemoveSays(row().copy(hasCopy = true), REMOVE_COPY_NOTE)

    @Test
    fun `S8-A217 - a file that opens and has no copy stays on the device`() = assertRemoveSays(row(), REMOVE_NOTE)

    @Test
    fun `S8-A217 - of a file out of reach nothing is said about the device`() =
        assertRemoveSays(row(available = false), REMOVE_LOST_NOTE)

    // S8-A142 T5
    @Test
    fun aMissingFileSaysSoAndATapOffersRemove() {
        show(listOf(row(missing = true)))
        composeRule.onNodeWithText("Can't find this file").assertExists()
        composeRule.onNodeWithText("Notes · opened 2 hr. ago").assertDoesNotExist()
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText(REMOVE_LOST_NOTE).assertExists()
        composeRule.onNode(hasText("Remove from Recent")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun `S8-A197 - a missing Recent file can be found again from the same sheet`() {
        show(listOf(row(missing = true)))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find $trip"), calls)
    }

    @Test
    fun aMissingFileHasNoStar() {
        show(listOf(row(missing = true)))
        composeRule.onAllNodesWithContentDescription("Add to Favorites").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Remove from Favorites").assertCountEquals(0)
    }

    @Test
    fun aRowThatNeedsReopeningHasNoStarButCanBeRemoved() {
        show(listOf(row(available = false)))
        composeRule.onAllNodesWithContentDescription("Add to Favorites").assertCountEquals(0)
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Remove from Recent").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun longPressWorksOnARowThatCannotOpen() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Recent").assertExists()
    }

    @Test
    fun theUpdateNoteSitsAboveTheList() {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(recentRows = listOf(row()), showUpdateNote = true, nowMillis = now),
                    actions = actions.copy(onDismissUpdateNote = { calls += "note" }),
                )
            }
        }
        composeRule.onNodeWithContentDescription(UPDATE_NOTE_DISMISS).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("note"), calls)
    }

    // S8-A157 (18 Dec): two labelled buttons in place of the + and its sheet.
    @Test
    fun recentShowsOpenFileAndNewFileButtonsAndNoSheet() {
        show(listOf(row()))
        composeRule.onNodeWithText("Open file").assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithText("New file").assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithContentDescription("New or open a file").assertDoesNotExist()
        // The New file button sits above Open file.
        val open = composeRule.onNodeWithText("Open file").fetchSemanticsNode().boundsInRoot
        val new = composeRule.onNodeWithText("New file").fetchSemanticsNode().boundsInRoot
        assertTrue("New file $new must sit above Open file $open", new.bottom <= open.top)
    }

    @Test
    fun openFileOpensThePickerInOneTapAndNewFileStartsANewFile() {
        show(emptyList())
        composeRule.onNodeWithText("Open file").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("pick"), calls)
        // No sheet came up: nothing else to pick from.
        composeRule.onNodeWithText("Can't see your file? Browse all files").assertIsDisplayed()
        composeRule.onAllNodesWithText("Open file").assertCountEquals(1)
        composeRule.onNodeWithText("New file").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("pick", "new"), calls)
    }

    @Test
    fun browseAllFilesIsReachableAtTheFootOfTheList() {
        show(List(30) { row(Uri.parse("content://p/$it"), "note$it.md") })
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Can't see your file? Browse all files"))
        val last = composeRule.onNodeWithText("note29.md").fetchSemanticsNode().boundsInRoot
        val line = composeRule.onNodeWithText("Can't see your file? Browse all files")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the line $line must follow the last row $last", line.top >= last.bottom)
        composeRule.onNodeWithText("Can't see your file? Browse all files").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("any"), calls)
    }

    @Test
    fun browseAllFilesIsOnTheEmptyRecentTab() {
        show(emptyList())
        composeRule.onNodeWithText("Can't see your file? Browse all files").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("any"), calls)
    }

    // TalkBack reads each button's label once: the icon says nothing, so the button's merged node
    // holds the label alone, and it is a button.
    @Test
    fun eachButtonReadsItsLabelOnce() {
        show(listOf(row()))
        listOf("Open file", "New file").forEach { label ->
            val config = composeRule.onNodeWithText(label).fetchSemanticsNode().config
            assertEquals(label, listOf(label), config.getOrNull(SemanticsProperties.Text)?.map { it.text })
            assertEquals(label, null, config.getOrNull(SemanticsProperties.ContentDescription))
            assertEquals(label, Role.Button, config.getOrNull(SemanticsProperties.Role))
            // One focus stop: the tag is not a node of its own, it is read with its button.
            composeRule.onAllNodesWithText(label).assertCountEquals(1)
            composeRule.onNode(
                hasTestTag(PANEL_BUTTON_TAG) and hasAnyAncestor(hasClickAction() and hasAnyDescendant(hasText(label))),
                useUnmergedTree = true,
            ).assertExists()
        }
    }

    private fun icons(): List<Rect> = composeRule.onAllNodesWithTag(PANEL_BUTTON_TAG, useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot }

    /** The pill around [label]'s tag: the pill node holding its text. */
    private fun pillOf(label: String): Rect {
        val text = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return composeRule.onAllNodesWithTag(PANEL_TAG_PILL, useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot }.single { it.contains(text.center) }
    }

    // S8-A157 round 3 (19 Dec): icon-only buttons at the old + size, each with a text tag on its
    // left, vertically centred on it and clear of both buttons.
    @Test
    fun recentShowsTwoIconButtonsEachWithATag() {
        show(listOf(row()))
        val icons = icons()
        assertEquals("two icon buttons", 2, icons.size)
        val sides = with(composeRule.density) { icons.map { it.width.toDp().value }.sorted() }
        assertEquals(42f, sides[0], 0.5f)
        assertEquals(56f, sides[1], 0.5f)
        icons.forEach { assertEquals("a square button $it", it.width, it.height, 0.5f) }
        val pairs = listOf("New file" to icons.minBy { it.width }, "Open file" to icons.maxBy { it.width })
        pairs.forEach { (label, icon) ->
            val tag = pillOf(label)
            assertTrue("$label: pill $tag must sit left of its button $icon", tag.right <= icon.left)
            assertEquals("$label: pill centred on its button", icon.center.y, tag.center.y, 1f)
            icons.forEach { assertFalse("$label: pill $tag overlaps $it", tag.overlaps(it)) }
        }
    }

    @Test
    fun tappingATagRunsItsAction() {
        show(listOf(row()))
        assertEquals(2, icons().size)
        listOf("Open file" to "pick", "New file" to "new").forEach { (label, call) ->
            val tag = composeRule.onNodeWithText(label, useUnmergedTree = true)
            val box = tag.fetchSemanticsNode().boundsInRoot
            // The tap lands on the tag, outside every button.
            icons().forEach { assertFalse("$label: tag $box is inside a button $it", it.contains(box.center)) }
            tag.performClick()
            composeRule.waitForIdle()
            assertEquals(call, calls.last())
        }
        assertEquals(listOf("pick", "new"), calls)
    }

    @Test
    fun tappingAnIconButtonRunsItsAction() {
        show(listOf(row()))
        val buttons = composeRule.onAllNodesWithTag(PANEL_BUTTON_TAG, useUnmergedTree = true)
        val byWidth = buttons.fetchSemanticsNodes().indices.sortedBy {
            buttons[it].fetchSemanticsNode().boundsInRoot.width
        }
        assertEquals(2, byWidth.size)
        // The smaller button is New file, the larger Open file.
        buttons[byWidth[0]].performClick()
        composeRule.waitForIdle()
        buttons[byWidth[1]].performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("new", "pick"), calls)
    }

    /** S8-A168 (F-27): while a file is loading a tap on a row does nothing, whatever the row is. */
    @Test
    fun aTapWhileAFileLoadsDoesNothingAndALongPressStillOpensTheMenu() {
        val lost = Uri.parse("content://p/lost")
        show(
            listOf(row(), row(gone, "gone.md", missing = true), row(lost, "lost.md", available = false)),
            isLoading = true,
        )
        for (name in listOf("trip.md", "gone.md", "lost.md")) {
            composeRule.onNodeWithText(name).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Remove from Recent").assertDoesNotExist()
        }
        assertEquals(emptyList<String>(), calls)

        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove from Recent").assertIsDisplayed()
    }

    // An empty Recent during a restore: no buttons, so no Browse all files line and no label pointing
    // at them (their room stays, so nothing moves when they come back).
    @Test
    fun anEmptyRecentShowsNoButtonsNoBrowseAllAndNoLabelWhileARestoreRuns() {
        show(emptyList(), isLoading = true)
        listOf(
            "Open file",
            "New file",
            "Can't see your file? Browse all files",
            "Open a Markdown file or start a new one",
        ).forEach { composeRule.onNodeWithText(it).assertDoesNotExist() }
        composeRule.onNodeWithText("Files you open show up here.").assertIsDisplayed()
    }

    @Test
    fun noButtonsAndNoBrowseAllWhileARestoreRuns() {
        show(listOf(row()), isLoading = true)
        composeRule.onNodeWithText("Open file").assertDoesNotExist()
        composeRule.onNodeWithText("New file").assertDoesNotExist()
        composeRule.onNodeWithText("Can't see your file? Browse all files").assertDoesNotExist()
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun theStarAddsAnUnstarredRowToFavorites() {
        show(listOf(row()))
        composeRule.onNodeWithContentDescription("Add to Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("fav $trip trip.md"), calls)
    }

    @Test
    fun theStarRemovesAStarredRowFromFavoritesAndSaysSo() {
        show(listOf(row()), favorites = setOf(trip))
        composeRule.onNodeWithContentDescription("Add to Favorites").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Remove from Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("unfav $trip"), calls)
    }

    // S8-A152: the swipe. The clock is driven by hand: the snackbar's 4 s are only a delay, so the test
    // decides when they have passed. Each assertion reads state the swipe actually publishes.
    @Test
    fun swipingARowLeftHidesItWithAnUndoSnackbarAndRemovesNothingYet() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row(), row(gone, "plan.md", folder = null)))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        composeRule.onNodeWithText("plan.md").assertExists()
        composeRule.onNodeWithText("Removed from Recent").assertExists()
        composeRule.onNodeWithText("Undo").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun nothingSitsBehindARowAtRestForTalkBackOrTheEye() {
        // "Remove" under a row is drawn (and reachable) only while the row moves.
        show(listOf(row()))
        composeRule.onNodeWithText("Remove", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun undoBringsTheRowBackAndNeverRemovesIt() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        composeRule.onNodeWithText("trip.md").assertExists()
        composeRule.onNodeWithText("Removed from Recent").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    /**
     * S8-A165 (F-13): the file opened again (Open file) while its snackbar is up has a new time in
     * Recent. That is the user's latest word, so the swipe's removal does not run.
     */
    @Test
    fun aRowOpenedAgainWhileItsSnackbarIsUpIsNotRemoved() {
        composeRule.mainClock.autoAdvance = false
        val setRows = showChanging(listOf(row(), row(gone, "plan.md")))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Removed from Recent").assertExists() // precondition: pending
        setRows(listOf(row().copy(lastOpened = now), row(gone, "plan.md")))
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithText("trip.md").assertExists()
    }

    /**
     * S8-A165: a check that lands while the snackbar is up (the file found missing, its grant gone)
     * changes the row but is not the user's doing: the removal still runs.
     */
    @Test
    fun aRowWhoseCheckLandsWhileItsSnackbarIsUpIsStillRemoved() {
        composeRule.mainClock.autoAdvance = false
        val setRows = showChanging(listOf(row(), row(gone, "plan.md")))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        setRows(listOf(row(missing = true), row(gone, "plan.md")))
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Removed from Recent").assertExists() // still pending
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun aSwipedRowIsRemovedOnceTheSnackbarEndsWithoutUndo() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals(emptyList<String>(), calls)
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(listOf("remove $trip"), calls)
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
    }

    @Test
    fun aSecondSwipeRemovesTheFirstForGoodAndUndoRestoresOnlyTheSecond() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row(), row(gone, "plan.md", folder = null)))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithText("plan.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        // The first row is removed for good the moment the second is swiped; the second waits.
        assertEquals(listOf("remove $trip"), calls)
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        composeRule.onNodeWithText("plan.md").assertDoesNotExist()
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        composeRule.onNodeWithText("plan.md").assertExists()
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun leavingTheListWhileASwipedRowWaitsRemovesItOnce() {
        composeRule.mainClock.autoAdvance = false
        var tab by mutableStateOf(FilePanelTab.RECENT)
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = tab,
                    onSelect = {},
                    state = FilePanelState(recentRows = listOf(row()), nowMillis = now),
                    actions = actions,
                )
            }
        }
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Undo").assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.runOnUiThread {
            tab = FilePanelTab.FAVORITES
            Snapshot.sendApplyNotifications()
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf("remove $trip"), calls)
        // The snackbar's own end must not tell the ViewModel a second time.
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(listOf("remove $trip"), calls)
    }

    @Test
    fun theHintShowsOnceAndATapOnItClosesIt() {
        var pending by mutableStateOf(true)
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(recentRows = listOf(row()), swipeHintPending = pending, nowMillis = now),
                    actions = actions,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertExists()
        assertEquals(listOf("hint"), calls)
        // The ViewModel flips the flag once told; the tip stays until closed and nothing is told twice.
        pending = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertExists()
        composeRule.onNodeWithText(SWIPE_TIP).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertDoesNotExist()
        assertEquals(listOf("hint"), calls)
    }

    @Test
    fun noHintWhenItWasShownBefore() {
        show(listOf(row()), swipeHintPending = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aSwipeClosesTheHint() {
        show(listOf(row(), row(gone, "plan.md", folder = null)), swipeHintPending = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertExists()
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(SWIPE_TIP).assertDoesNotExist()
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val SWIPE_TIP = "Swipe a row left to remove it from this list."

        /** The swipe's settling and the snackbar showing, in main-clock ms. */
        const val SETTLE_MS = 1_000L

        /** Past SnackbarDuration.Short (4 s) from the settle point, with margin. */
        const val SNACKBAR_MS = 5_000L
        const val UPDATE_NOTE_DISMISS = "Dismiss update note"
        const val REMOVE_NOTE = "This only removes it from the list. The file stays on your device."
        const val REMOVE_COPY_NOTE =
            "This removes it from the list and deletes the saved copy. The original is not touched."
        const val REMOVE_LOST_NOTE = "This only removes it from the list. No file is deleted."
    }
}
