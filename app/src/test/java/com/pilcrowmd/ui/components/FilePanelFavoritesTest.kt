// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.app.Activity
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.PanelFavoriteRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** S8-A142 T6: the Favorites tab. Clicks call back directly, so `waitForIdle` is a real barrier. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelFavoritesTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L
    private val trip = Uri.parse("content://p/trip")
    private val calls = mutableListOf<String>()
    private val actions = FilePanelActions(
        onOpenRecent = { calls += "open $it" },
        onRemoveFavorite = { calls += "unstar $it" },
        onFindFileAgain = { calls += "find $it" },
    )

    private fun show(rows: List<PanelFavoriteRow>, isLoading: Boolean = false) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.FAVORITES,
                    onSelect = {},
                    state = FilePanelState(favoriteRows = rows, nowMillis = now, isLoading = isLoading),
                    actions = actions,
                )
            }
        }
    }

    private fun row(
        folder: String? = "Notes",
        lastModified: Long? = now - HOUR,
        available: Boolean = true,
        missing: Boolean = false,
        addedAt: Long = now - 3 * HOUR,
    ) = PanelFavoriteRow(trip, "trip.md", folder, addedAt, lastModified, available, missing)

    @Test
    fun aRowShowsItsFolderAndWhenItWasEdited() {
        show(listOf(row()))
        composeRule.onNodeWithText("Notes · edited 1 hr. ago").assertExists()
    }

    @Test
    fun withoutAnEditedTimeTheFolderAlone() {
        show(listOf(row(lastModified = null)))
        composeRule.onNodeWithText("Notes").assertExists()
    }

    @Test
    fun withoutAnEditedTimeOrAFolderWhenItWasAdded() {
        show(listOf(row(folder = null, lastModified = null)))
        composeRule.onNodeWithText("Added 3 hr. ago").assertExists()
    }

    @Test
    fun tappingARowOpensIt() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open $trip"), calls)
    }

    /** S8-A168 (F-27): while a file is loading a tap on a row opens no menu and no Remove sheet. */
    @Test
    fun aTapWhileAFileLoadsDoesNothingAndALongPressStillOpensTheMenu() {
        val gone = Uri.parse("content://p/gone")
        val lost = Uri.parse("content://p/lost")
        show(
            listOf(
                row(),
                row(missing = true).copy(uri = gone, name = "gone.md"),
                row(available = false).copy(uri = lost, name = "lost.md"),
            ),
            isLoading = true,
        )
        for (name in listOf("trip.md", "gone.md", "lost.md")) {
            composeRule.onNodeWithText(name).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Remove from Favorites").assertDoesNotExist()
        }
        assertEquals(emptyList<String>(), calls)

        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove from Favorites").assertExists()
    }

    @Test
    fun theFilledStarRemovesFromFavoritesAtOnceWithoutAsking() {
        show(listOf(row()))
        composeRule.onNodeWithContentDescription("More options for trip.md").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add to Favorites").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Remove from Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("unstar $trip"), calls)
        composeRule.onNodeWithText(REMOVE_NOTE)
            .assertDoesNotExist()
    }

    @Test
    fun longPressOnARowOffersRemoveFromFavorites() {
        // S8-A154: the swipe's counterpart, also TalkBack's action; it asks first, as on Recent.
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Favorites").performClick()
        composeRule.onNodeWithText("Remove trip.md from Favorites?").assertExists()
        composeRule.onNodeWithText(REMOVE_NOTE).assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    // S8-A154: the swipe, as on Recent. The clock is driven by hand so the test decides when the
    // snackbar's time has passed; each assertion reads state the swipe actually publishes.
    @Test
    fun swipingAFavoriteLeftHidesItWithUndoAndRemovesItOnlyWhenTheSnackbarEnds() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        composeRule.onNodeWithText("Removed from Favorites").assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(listOf("unstar $trip"), calls)
    }

    @Test
    fun undoBringsTheFavoriteBackAndNeverRemovesIt() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        composeRule.onNodeWithText("trip.md").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    /**
     * S8-A165 (F-13): in two panes the toolbar star stays usable while the snackbar is up. Unstarring
     * and starring the file again there is the user's latest word, so the swipe's removal must not
     * run when the snackbar ends. Each step changes the rows the panel is given, as the store would.
     * A second favorite keeps the list on screen: an emptied list is left, and leaving it commits.
     */
    @Test
    fun aFavoriteStarredAgainWhileItsSnackbarIsUpIsNotRemoved() {
        composeRule.mainClock.autoAdvance = false
        val other = row().copy(uri = Uri.parse("content://p/other"), name = "other.md")
        var rows by mutableStateOf(listOf(row(), other))
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.FAVORITES,
                    onSelect = {},
                    state = FilePanelState(favoriteRows = rows, nowMillis = now),
                    actions = actions,
                )
            }
        }
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Removed from Favorites").assertExists() // precondition: pending
        // A write from the test thread reaches the composition once its apply notice is sent.
        rows = listOf(other) // unstarred from the toolbar
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("other.md").assertExists() // the list is still on screen
        rows = listOf(row(addedAt = now), other) // starred again
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithText("trip.md").assertExists()
    }

    /** Swipes trip.md away and builds the screen again, as a rotation does or as leaving it and coming back does. */
    private fun swipeThenBuildTheScreenAgain(rotated: Boolean, betweenMs: Long = 0, otherLayout: Boolean = false) {
        composeRule.mainClock.autoAdvance = false
        val screen = StateRestorationTester(composeRule)
        // Plain values, read as the new screen is built.
        var twoPanes = false
        var waitMs = 0L
        val panel = @Composable {
            FilePanel(
                selected = FilePanelTab.FAVORITES,
                onSelect = {},
                state = FilePanelState(favoriteRows = listOf(row()), nowMillis = now),
                actions = actions,
            )
        }
        screen.setContent {
            if (waitMs > 0) SystemClock.sleep(waitMs) // the paused clock: it moves on, nobody waits
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                if (twoPanes) Row { Box { panel() } } else panel()
            }
        }
        composeRule.onNodeWithText("trip.md").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Removed from Favorites").assertExists() // precondition: pending
        // What Android sets on an activity it is about to build again.
        ReflectionHelpers.setField(Activity::class.java, composeRule.activity, "mChangingConfigurations", rotated)
        composeRule.mainClock.autoAdvance = true // or the old screen never goes
        twoPanes = otherLayout
        waitMs = betweenMs
        screen.emulateSavedInstanceStateRestore()
        composeRule.mainClock.autoAdvance = false
        ReflectionHelpers.setField(Activity::class.java, composeRule.activity, "mChangingConfigurations", false)
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
    }

    @Test
    fun rotatingWhileTheSnackbarIsUpKeepsUndo() {
        swipeThenBuildTheScreenAgain(rotated = true)

        assertEquals("nothing is removed yet", emptyList<String>(), calls)
        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        composeRule.onNodeWithText("trip.md").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    /** One pane to two: the panel is in another place on the new screen. */
    @Test
    fun rotatingIntoAnotherLayoutKeepsUndo() {
        swipeThenBuildTheScreenAgain(rotated = true, otherLayout = true)

        composeRule.onNodeWithText("trip.md").assertDoesNotExist()
        composeRule.onNodeWithText("Undo").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    /** The panel was closed by the rotation and opened later: by then the row has come back, and stays. */
    @Test
    fun aRowThatHasComeBackIsNotRemovedLater() {
        swipeThenBuildTheScreenAgain(rotated = true, betweenMs = 11_000)

        composeRule.onNodeWithText("trip.md").assertExists()
        composeRule.onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun afterRotatingTheRemovalStillEndsWithTheSnackbar() {
        swipeThenBuildTheScreenAgain(rotated = true)

        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)

        assertEquals(listOf("unstar $trip"), calls)
    }

    @Test
    fun leavingTheListStillMakesTheRemovalFinal() {
        swipeThenBuildTheScreenAgain(rotated = false)

        assertEquals(listOf("unstar $trip"), calls)
    }

    @Test
    fun `S8-A197 - a missing favorite can be found again from the sheet`() {
        show(listOf(row(missing = true)))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find $trip"), calls)
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
    }

    @Test
    fun `S8-A197 - so can one that needs reopening`() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find $trip"), calls)
    }

    @Test
    fun `S8-A197 - a favorite that opens is not offered Find again`() {
        show(listOf(row()))
        composeRule.onNodeWithText("trip.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Remove from Favorites").performClick()
        composeRule.onNodeWithText("Remove trip.md from Favorites?").assertExists()
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
    }

    @Test
    fun aMissingFavoriteSaysSoAndATapOffersRemove() {
        show(listOf(row(missing = true)))
        composeRule.onNodeWithText("Can't find this file").assertExists()
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText(REMOVE_LOST_NOTE).assertExists()
        composeRule.onNode(hasText("Remove from Favorites")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("unstar $trip"), calls)
    }

    @Test
    fun aFavoriteThatLostItsGrantOffersRemoveOnATap() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("trip.md").performClick()
        composeRule.onNodeWithText(REMOVE_LOST_NOTE).assertExists()
        composeRule.onNodeWithText("Remove trip.md from Favorites?").assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNode(hasText("Remove from Favorites")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("unstar $trip"), calls)
    }

    @Test
    fun aFavoriteThatLostItsGrantNeedsReopening() {
        show(listOf(row(available = false)))
        composeRule.onNodeWithText("Notes · edited 1 hr. ago · needs reopening").assertExists()
    }

    @Test
    fun theEmptyTabTeachesTheStarAndHasNoButtons() {
        show(emptyList())
        composeRule.onNodeWithText("Star a file to keep it here.").assertExists()
        composeRule.onNodeWithText("Swipe left or tap the star to remove.").assertExists()
        // S8-A157: Recent's buttons and its Browse all files line are only measured or laid out here
        // for their room; TalkBack (which reads the merged tree) must find none of them.
        listOf("Open file", "New file", "Can't see your file? Browse all files").forEach {
            composeRule.onNodeWithText(it).assertDoesNotExist()
        }
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val REMOVE_NOTE = "This only removes it from the list. The file stays on your device."
        const val REMOVE_LOST_NOTE = "This only removes it from the list. No file is deleted."

        /** Long enough for a swipe's slide to end. */
        const val SETTLE_MS = 1_000L

        /** Longer than a short snackbar (4 s). */
        const val SNACKBAR_MS = 5_000L
    }
}
