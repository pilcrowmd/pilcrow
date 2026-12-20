// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.FolderRowUi
import com.pilcrowmd.viewmodel.PanelFavoriteRow
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A145 T12: what TalkBack gets from the file panel. Tabs are tabs with a selected state, the
 * panel title is a heading, every ⋮ is a button named after its row, every star a button that says what a
 * tap does, and each row's menu items are also the row's custom actions, so the long-press menu is
 * reachable from TalkBack's actions list.
 * Custom actions run their lambda synchronously and the panel calls back directly (no coroutine in
 * play), so `waitForIdle` after each is a real barrier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelAccessibilityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L
    private val trip = Uri.parse("content://p/trip")
    private val calls = mutableListOf<String>()

    private val actions = FilePanelActions(
        onRemoveRecent = { calls += "remove $it" },
        onAddFavorite = { uri, name -> calls += "fav $uri $name" },
        onRemoveFavorite = { calls += "unfav $it" },
    )

    private fun show(selected: FilePanelTab, state: FilePanelState) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(selected = selected, onSelect = {}, state = state, actions = actions)
            }
        }
    }

    private fun showRecent() = show(
        FilePanelTab.RECENT,
        FilePanelState(
            recentRows = listOf(PanelRecentRow(trip, "trip.md", "Notes", now - HOUR, true, false)),
            nowMillis = now,
        ),
    )

    /** The row itself: the clickable node holding the file name, not the ⋮ inside it. */
    private fun row(name: String): SemanticsNodeInteraction =
        composeRule.onNode(hasText(name) and hasClickAction(), useUnmergedTree = false)

    private fun customActionLabels(node: SemanticsNodeInteraction): List<String>? =
        node.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)?.map { it.label }

    private fun runCustomAction(node: SemanticsNodeInteraction, label: String) {
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
        composeRule.runOnUiThread { action.action() }
        composeRule.waitForIdle()
    }

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    @Test
    fun theTabsAreTabsAndSayWhichIsSelected() {
        showRecent()
        composeRule.onNodeWithText("Recent").assert(role(Role.Tab)).assertIsSelected()
        composeRule.onNodeWithText("Favorites").assert(role(Role.Tab)).assertIsNotSelected()
        composeRule.onNodeWithText("My folders").assert(role(Role.Tab)).assertIsNotSelected()
    }

    @Test
    fun thePanelTitleIsAHeading() {
        showRecent()
        composeRule.onNodeWithText("PilcrowMD").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun theMoreButtonIsAButtonNamedAfterItsRow() {
        // S8-A154: My folders rows lost their ⋮; a bare PanelRow with a menu still has it.
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                PanelRow(
                    icon = Icons.Outlined.Folder,
                    name = "Notes",
                    secondLine = "",
                    onClick = {},
                    menu = listOf(PanelMenuAction("Remove") {}),
                )
            }
        }
        composeRule.onNodeWithContentDescription("More options for Notes")
            .assert(role(Role.Button))
            .assert(hasClickAction())
    }

    @Test
    fun theStarIsAButtonThatSaysWhatATapDoes() {
        showRecent()
        composeRule.onNodeWithContentDescription("Add to Favorites")
            .assert(role(Role.Button))
            .assert(hasClickAction())
        composeRule.onNodeWithContentDescription("More options for trip.md").assertDoesNotExist()
    }

    @Test
    fun aRecentRowOffersRemoveAsItsCustomActionAndStarsThroughTheStar() {
        showRecent()
        assertEquals(listOf("Remove from Recent"), customActionLabels(row("trip.md")))
        composeRule.onNodeWithContentDescription("Add to Favorites").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("fav $trip trip.md"), calls)
    }

    @Test
    fun theRemoveCustomActionAsksFirstAsTheMenuDoes() {
        showRecent()
        runCustomAction(row("trip.md"), "Remove from Recent")
        // The same confirm sheet as the ⋮ menu; nothing is removed until it is confirmed.
        composeRule.onNodeWithText("Remove trip.md from Recent?").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aFavoriteRowOffersRemoveAsItsCustomActionAndItsStarSaysRemove() {
        show(
            FilePanelTab.FAVORITES,
            FilePanelState(
                favoriteRows = listOf(PanelFavoriteRow(trip, "trip.md", "Notes", now - HOUR, now - HOUR, true, false)),
                nowMillis = now,
            ),
        )
        // S8-A154: the swipe's counterpart for TalkBack.
        assertEquals(listOf("Remove from Favorites"), customActionLabels(row("trip.md")))
        composeRule.onNodeWithContentDescription("Remove from Favorites").assert(role(Role.Button))
    }

    @Test
    fun aRecentRowThatCannotBeStarredOffersOnlyRemove() {
        val gone = Uri.parse("content://p/gone")
        val lost = Uri.parse("content://p/lost")
        show(
            FilePanelTab.RECENT,
            FilePanelState(
                recentRows = listOf(
                    PanelRecentRow(trip, "trip.md", "Notes", now - HOUR, true, false),
                    PanelRecentRow(gone, "gone.md", "Notes", now - HOUR, true, true),
                    PanelRecentRow(lost, "lost.md", "Notes", now - HOUR, false, false),
                ),
                favoriteUris = FavoriteSet(setOf(trip)),
                nowMillis = now,
            ),
        )
        // Already starred, missing, lost grant: the menu is Remove only.
        listOf("trip.md", "gone.md", "lost.md").forEach {
            assertEquals(it, listOf("Remove from Recent"), customActionLabels(row(it)))
        }
        // The star: filled for the starred row; none for the missing and the lost-grant rows.
        composeRule.onAllNodesWithContentDescription("Remove from Favorites").assertCountEquals(1)
        composeRule.onAllNodesWithContentDescription("Add to Favorites").assertCountEquals(0)
    }

    @Test
    fun aFolderRowOffersFindAgainOnlyWhenItLostItsGrant() {
        val notes = Uri.parse("content://p/tree/notes")
        val old = Uri.parse("content://p/tree/old")
        val calls = mutableListOf<Uri>()
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(
                        folderRows = listOf(
                            FolderRowUi(notes, "Notes", null, available = true, selected = false),
                            FolderRowUi(old, "Old", null, available = false, selected = false),
                        ),
                    ),
                    actions = FilePanelActions(onFindFolderAgain = { calls += it }),
                )
            }
        }
        assertEquals(listOf("Remove from My folders"), customActionLabels(row("Notes")))
        assertEquals(listOf("Find again", "Remove from My folders"), customActionLabels(row("Old")))
        runCustomAction(row("Old"), "Find again")
        assertEquals(listOf(old), calls)
    }

    @Test
    fun aRowWithoutAMenuHasNoCustomActions() {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                PanelRow(
                    icon = Icons.Outlined.Folder,
                    name = "Work",
                    secondLine = "",
                    onClick = {},
                    menu = null,
                )
            }
        }
        assertNull(customActionLabels(row("Work")))
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
