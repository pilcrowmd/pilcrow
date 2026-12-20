// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.FolderMessage
import com.pilcrowmd.viewmodel.FolderRowUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S8-A143 T7: the My folders tab. Clicks call back directly, so `waitForIdle` is a real barrier. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelFoldersTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val notes = Uri.parse("content://p/tree/notes")
    private val calls = mutableListOf<String>()
    private val actions = FilePanelActions(
        onOpenFolder = { calls += "open $it" },
        onAddFolder = { calls += "add" },
        onRemoveFolder = { calls += "remove $it" },
        onFindFolderAgain = { calls += "find $it" },
    )

    private fun show(
        rows: List<FolderRowUi>,
        counts: Map<Uri, Int> = emptyMap(),
        message: FolderMessage? = null,
        tab: FilePanelTab = FilePanelTab.MY_FOLDERS,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = tab,
                    onSelect = {},
                    state = FilePanelState(folderRows = rows, folderCounts = counts, folderMessage = message),
                    actions = actions,
                )
            }
        }
    }

    private fun row(available: Boolean = true, storage: String? = "Internal storage", suffix: String? = null) =
        FolderRowUi(notes, "Notes", suffix, available, selected = false, storage = storage)

    @Test
    fun aRowSaysItsStorageAndHowManyFiles() {
        show(listOf(row()), counts = mapOf(notes to 660))
        composeRule.onNodeWithText("Internal storage · 660 files").assertExists()
    }

    @Test
    fun beforeItsCountARowShowsItsStorageAlone() {
        show(listOf(row()))
        composeRule.onNodeWithText("Internal storage").assertExists()
    }

    @Test
    fun twoFoldersOfOneNameSayWhereEachIs() {
        show(listOf(row(suffix = "Work")), counts = mapOf(notes to 1))
        composeRule.onNodeWithText("Work · Internal storage · 1 file").assertExists()
    }

    @Test
    fun aFolderWhosePlaceIsItsStorageSaysItOnce() {
        show(listOf(row(suffix = "Internal storage")), counts = mapOf(notes to 2))
        composeRule.onNodeWithText("Internal storage · 2 files").assertExists()
    }

    @Test
    fun tappingAFolderOpensIt() {
        show(listOf(row()))
        composeRule.onNodeWithText("Notes").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open $notes"), calls)
    }

    @Test
    fun removeFromMyFoldersAsksFirstAndSaysTheFilesStay() {
        show(listOf(row()))
        composeRule.onNodeWithText("Notes").performTouchInput { longClick() }
        composeRule.onNodeWithText("Find again").assertDoesNotExist()
        composeRule.onNodeWithText("Remove from My folders").performClick()
        composeRule.onNodeWithText("Remove Notes from My folders?").assertExists()
        composeRule.onNodeWithText("This only removes it from the list. The folder and its files stay on your device.")
            .assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNode(hasText("Remove from My folders")).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("remove $notes"), calls)
    }

    @Test
    fun aRowHasNoMoreButton() {
        // S8-A154: Remove was the ⋮'s only item; the swipe took its place.
        show(listOf(row()))
        composeRule.onNodeWithContentDescription("More options for Notes").assertDoesNotExist()
    }

    // S8-A154: the swipe, as on Recent; the clock is driven by hand.
    @Test
    fun swipingAFolderLeftHidesItWithUndoAndRemovesItOnlyWhenTheSnackbarEnds() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("Notes").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Notes").assertDoesNotExist()
        composeRule.onNodeWithText("Removed from My folders").assertExists()
        assertEquals(emptyList<String>(), calls)
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        assertEquals(listOf("remove $notes"), calls)
    }

    @Test
    fun undoBringsTheFolderBackAndNeverRemovesIt() {
        composeRule.mainClock.autoAdvance = false
        show(listOf(row()))
        composeRule.onNodeWithText("Notes").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.mainClock.advanceTimeBy(SNACKBAR_MS)
        composeRule.onNodeWithText("Notes").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aLostFolderSaysSoAndATapOffersFindAgain() {
        show(listOf(row(available = false)), counts = mapOf(notes to 3))
        composeRule.onNodeWithText("Internal storage · Can't open this folder").assertExists()
        composeRule.onNodeWithText("Notes").performClick()
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find $notes"), calls)
    }

    @Test
    fun theEmptyTabTeachesTheButtonAndAddFolderAddsAFolder() {
        show(emptyList())
        composeRule.onNodeWithText("Add the folders you use most. They stay one tap away.").assertExists()
        composeRule.onNodeWithText("Swipe left to clear it from this list. Nothing is deleted.").assertExists()
        composeRule.onNodeWithText("Add a folder to see all its Markdown files").assertExists()
        composeRule.onNodeWithText("Add folder").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("add"), calls)
    }

    @Test
    fun aRefusedPickIsSaid() {
        show(listOf(row()), message = FolderMessage.ALREADY_LISTED)
        composeRule.onNodeWithText("That folder is already in the list.").assertExists()
    }

    @Test
    fun otherTabsHaveNoAddFolder() {
        show(listOf(row()), tab = FilePanelTab.FAVORITES)
        composeRule.onNodeWithText("Add folder").assertDoesNotExist()
    }

    private companion object {
        /** Long enough for a swipe's slide to end. */
        const val SETTLE_MS = 1_000L

        /** Longer than a short snackbar (4 s). */
        const val SNACKBAR_MS = 5_000L
    }
}
