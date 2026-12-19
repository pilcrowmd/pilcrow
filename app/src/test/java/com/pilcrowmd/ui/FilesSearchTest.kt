// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.pilcrowmd.screenshot.FilesSample
import com.pilcrowmd.ui.components.FilesScreen
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.ListingUi
import com.pilcrowmd.viewmodel.NotesFoldersUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Search on the Files screen: the loupe, the field, the results, and closing it again. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FilesSearchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<String>()
    private var backs = 0

    /** The screen with its search state held here, as the ViewModel holds it in the app. */
    private fun show(
        state: NotesFoldersUiState = FilesSample.loaded,
        openNoteId: String? = null,
        startSearch: String? = null,
    ) {
        composeRule.setContent {
            var search by remember { mutableStateOf(startSearch) }
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilesScreen(
                    state = state,
                    openNoteId = openNoteId,
                    onBack = { backs++ },
                    onOpenNote = { opened += it },
                    search = search,
                    searchResults = FilesSample.resultsFor(search),
                    onOpenSearch = { search = "" },
                    onSearchChange = { search = it },
                    onCloseSearch = { search = null },
                )
            }
        }
    }

    private fun openAndType(text: String) {
        composeRule.onNodeWithContentDescription("Search files").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput(text)
        composeRule.waitForIdle()
    }

    @Test
    fun the_loupe_shows_only_for_a_listed_folder() {
        show()
        composeRule.onNodeWithContentDescription("Search files").assertExists()
    }

    @Test
    fun no_loupe_while_the_folder_is_loading() {
        show(FilesSample.loaded.copy(listing = ListingUi.Loading))
        composeRule.onNodeWithContentDescription("Search files").assertDoesNotExist()
    }

    @Test
    fun no_loupe_for_an_unavailable_folder() {
        show(FilesSample.unavailable)
        composeRule.onNodeWithContentDescription("Search files").assertDoesNotExist()
    }

    @Test
    fun no_loupe_without_folders() {
        show(FilesSample.empty)
        composeRule.onNodeWithContentDescription("Search files").assertDoesNotExist()
    }

    @Test
    fun the_loupe_opens_a_focused_field_named_after_the_folder() {
        show()
        composeRule.onNodeWithContentDescription("Search files").performClick()

        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNodeWithText("Search Notes").assertExists()
        composeRule.onNodeWithText("My folders").assertDoesNotExist()
        // Nothing typed yet: the tree stays.
        composeRule.onNodeWithContentDescription("index.md").assertExists()
    }

    @Test
    fun typing_shows_matching_notes_of_every_subfolder_with_their_paths() {
        show()
        openAndType("plan")

        composeRule.onNodeWithText("3 MATCHING FILES").assertExists()
        composeRule.onNodeWithContentDescription("plan.md, updated, 1 hour ago, projects").assertExists()
        composeRule.onNodeWithContentDescription("trip plan.md, archive").assertExists()
        // Found though its folder is closed in the tree.
        composeRule.onNodeWithContentDescription("old plan.md, archive / 2025").assertExists()
        composeRule.onNodeWithContentDescription("index.md").assertDoesNotExist()
        composeRule.onNodeWithText("Folders".uppercase()).assertDoesNotExist()
    }

    @Test
    fun no_match_says_so() {
        show()
        openAndType("budget")

        composeRule.onNodeWithText("No matching files").assertExists()
    }

    @Test
    fun the_X_closes_search_and_brings_the_tree_back() {
        show()
        openAndType("plan")

        composeRule.onNodeWithContentDescription("Close search").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithText("My folders").assertExists()
        composeRule.onNodeWithContentDescription("index.md").assertExists()
        assertEquals("the screen stays", 0, backs)
    }

    @Test
    fun back_closes_search_before_the_screen() {
        show()
        openAndType("plan")

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("index.md").assertExists()
        assertEquals(0, backs)
    }

    @Test
    fun a_folder_unavailable_while_searching_says_so() {
        val state = FilesSample.unavailable
        show(state, startSearch = "plan")

        composeRule.onNodeWithText("Find again").assertExists()
    }

    @Test
    fun tapping_a_result_opens_the_note() {
        show()
        openAndType("old")

        composeRule.onNodeWithContentDescription("old plan.md, archive / 2025").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("old-plan"), opened)
    }

    @Test
    fun tapping_the_open_note_only_closes_files() {
        show(openNoteId = "plan")
        openAndType("plan")

        composeRule.onNodeWithContentDescription("plan.md, updated, 1 hour ago, projects").performClick()
        composeRule.waitForIdle()

        assertEquals(emptyList<String>(), opened)
        assertEquals(1, backs)
    }
}
