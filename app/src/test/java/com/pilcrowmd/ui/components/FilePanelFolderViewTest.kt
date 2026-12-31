// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.pilcrowmd.storage.FavoriteSet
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

/** S8-A143 T8: inside a folder of My folders. Clicks call back directly, so `waitForIdle` is a real barrier. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelFolderViewTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L
    private val plan = Uri.parse("content://p/doc/plan")
    private val calls = mutableListOf<String>()
    private val actions = FilePanelActions(
        onOpenSubfolder = { calls += "into $it" },
        onFolderUp = { calls += "up" },
        onOpenNote = { calls += "open $it" },
        onAddFavorite = { uri, name -> calls += "star $uri $name" },
        onRemoveFavorite = { calls += "unstar $it" },
        onFindOpenFolderAgain = { calls += "find" },
        onRemoveOpenFolder = { calls += "remove" },
    )

    private val rows = listOf(
        PanelFolderRow.Folder("work", "Work", noteCount = 3, marked = false),
        PanelFolderRow.Note("plan", "plan.md", plan, now - HOUR, marked = true),
    )

    private fun show(folder: PanelFolderUi, starred: Set<Uri> = emptySet(), loading: Boolean = false) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(
                        openFolder = folder,
                        openFolderName = "Notes",
                        favoriteUris = FavoriteSet(starred),
                        isLoading = loading,
                        nowMillis = now,
                    ),
                    actions = actions,
                )
            }
        }
    }

    private fun shown(vararg names: String, rows: List<PanelFolderRow> = this.rows) =
        PanelFolderUi.Shown(names.toList(), names.drop(1).map { it.lowercase() }, rows)

    @Test
    fun thePathShowsWhereThePanelIsAndUpGoesUp() {
        show(shown("Notes", "Work"))
        composeRule.onNodeWithText("Notes › Work").assertExists()
        composeRule.onNodeWithContentDescription("Up a level").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("up"), calls)
    }

    // S8-A154: the whole header row is the up target, not only the arrow. The tap lands on the name's
    // own bounds, which before the change belonged to no click at all.
    @Test
    fun aTapOnTheFolderNameAlsoGoesUpAndTheRowIsATouchTarget() {
        show(shown("Notes", "Work"))
        composeRule.onNodeWithText("Notes › Work", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("up"), calls)
        composeRule.onNodeWithContentDescription("Up a level").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun theBottomBarStaysAndThereIsNoAddFolderInside() {
        show(shown("Notes"))
        composeRule.onNodeWithText("Recent").assertIsDisplayed()
        composeRule.onNodeWithText("Add folder").assertDoesNotExist()
    }

    @Test
    fun aSubfolderSaysHowManyFilesHasNoMenuAndOpensOnTap() {
        show(shown("Notes"))
        composeRule.onNodeWithText("3 files").assertExists()
        composeRule.onNodeWithContentDescription("More options for Work").assertDoesNotExist()
        composeRule.onNodeWithText("Work").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("into work"), calls)
        // No menu behind a long-press either.
        composeRule.onNodeWithText("Work").performTouchInput { longClick() }
        composeRule.onNodeWithText("Add to Favorites").assertDoesNotExist()
        composeRule.onNodeWithText("Remove from Favorites").assertDoesNotExist()
    }

    @Test
    fun aNoteShowsWhenItWasEditedAndItsDotAndOpensOnTap() {
        show(shown("Notes"))
        composeRule.onNodeWithText("Edited 1 hr. ago").assertExists()
        composeRule.onNode(hasText("plan.md") and hasContentDescription("New or changed")).assertExists()
        composeRule.onNodeWithText("plan.md").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open $plan"), calls)
    }

    @Test
    fun anUnmarkedNoteHasNoDot() {
        show(shown("Notes", rows = listOf(PanelFolderRow.Note("plan", "plan.md", plan, null, marked = false))))
        composeRule.onNodeWithContentDescription("New or changed").assertDoesNotExist()
    }

    @Test
    fun aNoteStarAddsItToFavoritesAndTheNoteHasNoMoreButton() {
        show(shown("Notes"))
        composeRule.onNodeWithContentDescription("More options for plan.md").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Remove from Favorites").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add to Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("star $plan plan.md"), calls)
    }

    @Test
    fun aStarredNoteStarRemovesItFromFavorites() {
        show(shown("Notes"), starred = setOf(plan))
        composeRule.onNodeWithContentDescription("Add to Favorites").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Remove from Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("unstar $plan"), calls)
    }

    @Test
    fun aNoteHasNoMenuBehindALongPress() {
        show(shown("Notes"))
        composeRule.onNodeWithText("plan.md").performTouchInput { longClick() }
        composeRule.onNodeWithText("Add to Favorites").assertDoesNotExist()
        composeRule.onNodeWithText("Remove from Favorites").assertDoesNotExist()
    }

    /** S8-A168 (F-27): while a file is loading a tap on a note opens neither the note nor a menu. */
    @Test
    fun aNoteDoesNotOpenWhileARestoreRuns() {
        show(shown("Notes"), loading = true)
        composeRule.onNodeWithText("plan.md").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithText("Add to Favorites").assertDoesNotExist()
    }

    @Test
    fun anEmptyFolderSaysSo() {
        // Not writable here (the default): the + line is FilePanelNewFileTest's.
        show(shown("Notes", rows = emptyList()))
        composeRule.onNodeWithText("No Markdown files in this folder yet.").assertExists()
    }

    @Test
    fun whileLoadingThePathShowsTheFolderName() {
        show(PanelFolderUi.Loading)
        composeRule.onNodeWithText("Notes").assertExists()
        composeRule.onNodeWithContentDescription("Loading").assertExists()
    }

    @Test
    fun aFolderThatCannotBeReadOffersFindAgainAndRemove() {
        show(PanelFolderUi.Unavailable)
        composeRule.onNodeWithText("Find again").performClick()
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("find", "remove"), calls)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }

    @Test
    fun aNewLevelStartsAtTheTopNotWhereTheLastOneWasScrolled() {
        fun notes(prefix: String) = (0 until 40).map {
            PanelFolderRow.Note(
                "$prefix$it",
                "$prefix$it.md",
                Uri.parse("content://p/doc/$prefix$it"),
                now,
                marked = false,
            )
        }
        var folder by mutableStateOf<PanelFolderUi>(shown("Notes", rows = notes("a")))
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(openFolder = folder, openFolderName = "Notes", nowMillis = now),
                    actions = actions,
                )
            }
        }
        composeRule.onNode(hasScrollAction()).performScrollToIndex(39)
        composeRule.onNodeWithText("a39.md").assertIsDisplayed()

        folder = shown("Notes", "Work", rows = notes("b"))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("b0.md").assertIsDisplayed()
    }

    // S8-A212: the list updates while it is on screen.
    private fun notesNamed(vararg names: String) =
        names.map { PanelFolderRow.Note(it, it, Uri.parse("content://p/doc/$it"), null, marked = false) }

    private val many = (10..49).map { "n$it.md" }.toTypedArray()

    private fun top(name: String) = composeRule.onNodeWithText(name).getUnclippedBoundsInRoot().top

    @Test
    fun aNewFirstRowIsShownWhenTheListIsAtItsTop() {
        var folder by mutableStateOf(shown("Notes", rows = notesNamed(*many)))
        showLive { folder }
        val first = top("n10.md")

        folder = shown("Notes", rows = notesNamed("aaa.md", *many))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("aaa.md").assertIsDisplayed()
        assertEquals("the new row is the first one", first, top("aaa.md"))
    }

    // A provider could give a folder and a file one ID.
    @Test
    fun aNewFirstFolderWithTheIdOfTheFirstNoteIsShownToo() {
        var folder by mutableStateOf(shown("Notes", rows = notesNamed(*many)))
        showLive { folder }

        folder = shown("Notes", rows = listOf(PanelFolderRow.Folder("n10.md", "Work", 1, false)) + notesNamed(*many))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Work").assertIsDisplayed()
    }

    @Test
    fun rowsThatComeAndGoAboveDoNotMoveAScrolledList() {
        var folder by mutableStateOf(shown("Notes", rows = notesNamed(*many)))
        showLive { folder }
        composeRule.onNode(hasScrollAction()).performScrollToIndex(20)
        val before = top("n32.md")

        folder = shown("Notes", rows = notesNamed("aaa.md", *many))
        composeRule.waitForIdle()
        assertEquals("a row came above", before, top("n32.md"))

        folder = shown("Notes", rows = notesNamed(*many.drop(5).toTypedArray()))
        composeRule.waitForIdle()
        assertEquals("rows went above", before, top("n32.md"))
    }

    // The place at the top is looked at when the rows change, not remembered from the time before.
    @Test
    fun aListScrolledSinceItsRowsLastChangedStaysWhereItIs() {
        var folder by mutableStateOf(shown("Notes", rows = notesNamed(*many)))
        showLive { folder }
        folder = shown("Notes", rows = notesNamed("aaa.md", *many))
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToIndex(20)
        val before = top("n32.md")

        folder = shown("Notes", rows = notesNamed("aa.md", "aaa.md", *many))
        composeRule.waitForIdle()

        assertEquals(before, top("n32.md"))
    }

    private fun showLive(folder: () -> PanelFolderUi) = composeRule.setContent {
        CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
            FilePanel(
                selected = FilePanelTab.MY_FOLDERS,
                onSelect = {},
                state = FilePanelState(openFolder = folder(), openFolderName = "Notes", nowMillis = now),
                actions = actions,
            )
        }
    }
}
