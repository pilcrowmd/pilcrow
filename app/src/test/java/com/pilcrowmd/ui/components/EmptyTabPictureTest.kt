// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * S8-A156: an empty tab shows its tilted picture when the room between its text and the label beside
 * its buttons (S8-A157: labelled buttons, in place of the "Tap +" label and the +) allows, between the
 * two and never over either or over the buttons, and the label sits left of the buttons; on a short
 * window (phone landscape) it is left out.
 * The picture is decoration: it carries no description for TalkBack.
 */
@RunWith(RobolectricTestRunner::class)
class EmptyTabPictureTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var selected by mutableStateOf<FilePanelTab?>(null)
    private var colors = DarkColorScheme

    /** Sets the content once, then switches tabs by state (a rule takes one setContent). */
    private fun show(tab: FilePanelTab) {
        if (selected == null) {
            composeRule.setContent {
                CompositionLocalProvider(LocalMDColors provides colors) {
                    selected?.let { FilePanel(selected = it, onSelect = {}, state = FilePanelState()) }
                }
            }
        }
        selected = tab
        composeRule.waitForIdle()
    }

    private fun text(id: Int) = composeRule.activity.getString(id)

    /**
     * The box around all of [tab]'s buttons, each displayed: the widest gives its left edge (the label
     * must end left of it), the top one its top (the picture must end above it).
     */
    private fun buttonsBounds(tab: FilePanelTab): Rect = tabButtons.getValue(tab)
        .map { composeRule.onNodeWithText(text(it)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        .reduce { a, b ->
            Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
        }

    /**
     * On every tab the picture is there, is decoration (no description, no focus, no click), and what
     * it draws (its bounds after the tilt) sits between the hint text and the label and above the buttons,
     * and the label sits beside the buttons, left of them (S8-A157).
     */
    private fun assertPictureBetweenTextAndLabel() {
        FilePanelTab.entries.forEach { tab ->
            show(tab)
            val picture = composeRule.onNodeWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true).fetchSemanticsNode()
            val described = picture.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
            assertNull("$tab: picture must not be described", described)
            assertFalse("$tab: picture must not take focus", picture.config.contains(SemanticsProperties.Focused))
            assertFalse("$tab: picture must not be clickable", picture.config.contains(SemanticsActions.OnClick))
            val box = picture.boundsInRoot
            val hint = composeRule.onNodeWithText(text(tab.emptyHint)).fetchSemanticsNode().boundsInRoot
            assertTrue("$tab: picture $box must start under the text $hint", box.top >= hint.bottom)
            tab.addHint?.let {
                val label = composeRule.onNodeWithText(text(it)).fetchSemanticsNode().boundsInRoot
                assertTrue("$tab: picture $box must end above the label $label", box.bottom <= label.top)
                val button = buttonsBounds(tab)
                assertTrue("$tab: label $label must end left of the buttons $button", label.right <= button.left)
                assertTrue("$tab: picture $box must end above the buttons $button", box.bottom <= button.top)
            }
        }
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun portraitShowsThePictureBetweenTheTextAndTheLabel() = assertPictureBetweenTextAndLabel()

    /** A narrower phone: the slot, not the width, sizes the picture, so the tilt maths decides the fit. */
    @Test
    @Config(qualifiers = NARROW_PORTRAIT)
    fun narrowPortraitStillFitsThePictureBetweenTheTextAndTheLabel() = assertPictureBetweenTextAndLabel()

    /**
     * S8-A157: on a 360 x 640 dp phone the labelled buttons (taller than the +) leave the picture close
     * to its 100 dp floor, so whether it shows depends on the tab's text. Wherever it shows, it stays
     * between the text and the label and above the buttons, and the label stays left of the buttons.
     * Round 2: where the picture does not fit even without the label, the label stays (it goes first only
     * when that saves the picture).
     */
    @Test
    @Config(qualifiers = SHORT_PORTRAIT)
    fun aShortPhoneNeverDrawsThePictureOverTheTextTheLabelOrTheButtons() {
        FilePanelTab.entries.forEach { tab ->
            show(tab)
            val picture = composeRule.onAllNodesWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes().singleOrNull()?.boundsInRoot
            val hint = composeRule.onNodeWithText(text(tab.emptyHint)).fetchSemanticsNode().boundsInRoot
            picture?.let { assertTrue("$tab: picture $it must start under the text $hint", it.top >= hint.bottom) }
            tab.addHint?.let {
                val label = composeRule.onNodeWithText(text(it)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val button = buttonsBounds(tab)
                picture?.let { p ->
                    assertTrue("$tab: picture $p must end above the label $label", p.bottom <= label.top)
                    assertTrue("$tab: picture $p must end above the buttons $button", p.bottom <= button.top)
                }
                assertTrue("$tab: label $label must end left of the buttons $button", label.right <= button.left)
            }
        }
    }

    /**
     * S8-A157, seen on the S24+ emulator: with the label stacked above the taller labelled buttons, the
     * picture on Recent and Favorites fell under its 100 dp floor and was left out. With the label beside
     * the buttons it shows again on every tab. Native graphics, so the text takes its real height.
     */
    @Test
    @Config(qualifiers = S24_PORTRAIT)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun anS24SizedWindowShowsThePictureOnEveryTab() = assertPictureBetweenTextAndLabel()

    /**
     * S8-A157 round 2 (18 Dec): German on the S24+ fills Recent with a 2-line title, a
     * 3-line body and a 3-line label, which left the picture under its floor. The label goes first: the
     * picture shows, the label does not, the buttons stay. Native graphics, so the text takes its real height.
     * Robolectric lays the same text out about 50 dp shorter than the S24+ emulator did, so the pane is
     * shortened to put the picture where it was on the device: under its floor with the label, over it without.
     */
    @Test
    @Config(qualifiers = "de-$GERMAN_SHORT_PORTRAIT")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aShortPaneDropsTheLabelToKeepThePicture() {
        show(FilePanelTab.RECENT)
        composeRule.onNodeWithText(text(R.string.file_panel_add_hint_recent)).assertDoesNotExist()
        val picture = pictureBounds()
        val button = buttonsBounds(FilePanelTab.RECENT)
        val hint = composeRule.onNodeWithText(text(FilePanelTab.RECENT.emptyHint)).fetchSemanticsNode().boundsInRoot
        assertTrue("picture $picture must start under the text $hint", picture.top >= hint.bottom)
        assertTrue("picture $picture must end above the buttons $button", picture.bottom <= button.top)
    }

    /**
     * Round 2: Favorites keeps Recent's label unseen and decides by its own text whether to keep it. In
     * Polish its text is 27 dp taller than Recent's; at this height Recent keeps its label and picture,
     * and Favorites drops the unseen label to keep its picture, its foot a few dp from Recent's (no more
     * than the label's extra height over the buttons).
     */
    @Test
    @Config(qualifiers = "pl-$SPLIT_PORTRAIT")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun favoritesKeepsItsPictureWhereOnlyItsOwnTextIsTooTallForTheLabel() {
        show(FilePanelTab.RECENT)
        composeRule.onNodeWithText(text(R.string.file_panel_add_hint_recent)).assertIsDisplayed()
        val recent = pictureBounds()
        show(FilePanelTab.FAVORITES)
        val favorites = pictureBounds()
        val tolerance = SPLIT_SHIFT_DP * composeRule.activity.resources.displayMetrics.density
        // Here each picture fills its slot, so its top follows its own text; its foot is what the label moves.
        assertTrue(
            "Favorites bottom ${favorites.bottom} must stay near Recent's ${recent.bottom}",
            abs(favorites.bottom - recent.bottom) <= tolerance,
        )
    }

    /** The same German Recent in a taller pane has room for both: nothing is left out. */
    @Test
    @Config(qualifiers = "de-$TALL_PORTRAIT")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aTallPaneShowsTheLabelAndThePicture() {
        show(FilePanelTab.RECENT)
        composeRule.onNodeWithText(text(R.string.file_panel_add_hint_recent)).assertIsDisplayed()
        composeRule.onNodeWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = NARROW_PORTRAIT)
    fun lightThemeFitsThePictureToo() {
        colors = LightColorScheme
        assertPictureBetweenTextAndLabel()
    }

    /**
     * Owner, 18 Dec (rc120): Favorites has no label above buttons, and its picture had sunk to the bottom bar. It
     * now sits where Recent's does, at Recent's size: switching between the two tabs leaves it in place.
     */
    private fun pictureBounds() =
        composeRule.onNodeWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun assertFavoritesPictureWhereRecentsIs() {
        show(FilePanelTab.RECENT)
        val recent = pictureBounds()
        show(FilePanelTab.FAVORITES)
        val favorites = pictureBounds()
        val tolerance = SAME_PLACE_DP * composeRule.activity.resources.displayMetrics.density
        assertTrue(
            "Favorites top ${favorites.top} must match Recent's ${recent.top}",
            abs(favorites.top - recent.top) <= tolerance,
        )
        assertTrue(
            "Favorites height ${favorites.height} must match Recent's ${recent.height}",
            abs(favorites.height - recent.height) <= tolerance,
        )
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun favoritesPictureSitsWhereRecentsDoes() = assertFavoritesPictureWhereRecentsIs()

    @Test
    @Config(qualifiers = NARROW_PORTRAIT)
    fun favoritesPictureSitsWhereRecentsDoesOnANarrowPhone() = assertFavoritesPictureWhereRecentsIs()

    @Test
    @Config(qualifiers = SHORT_PORTRAIT, fontScale = 2f)
    fun largeFontLeavesTheLabelOutAndKeepsThePictureClearOfTheButtons() {
        // S8-A157: at twice the font size on a small phone the label would squeeze the text out, so it
        // is left out; the picture may take the room it leaves, and still ends above the buttons.
        listOf(FilePanelTab.RECENT, FilePanelTab.MY_FOLDERS).forEach { tab ->
            show(tab)
            composeRule.onNodeWithText(text(tab.addHint!!)).assertDoesNotExist()
            val button = buttonsBounds(tab)
            val hint = composeRule.onNodeWithText(text(tab.emptyHint)).fetchSemanticsNode().boundsInRoot
            composeRule.onAllNodesWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true).fetchSemanticsNodes()
                .singleOrNull()?.boundsInRoot?.let {
                    assertTrue("$tab: picture $it must start under the text $hint", it.top >= hint.bottom)
                    assertTrue("$tab: picture $it must end above the buttons $button", it.bottom <= button.top)
                }
        }
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun landscapeLeavesThePictureOut() {
        FilePanelTab.entries.forEach { tab ->
            show(tab)
            composeRule.onNodeWithTag(EMPTY_PICTURE_TAG, useUnmergedTree = true).assertDoesNotExist()
        }
    }
}

/** The buttons of each tab that has them (S8-A157). */
private val tabButtons = mapOf(
    FilePanelTab.RECENT to listOf(R.string.welcome_create_file, R.string.welcome_open_file),
    FilePanelTab.MY_FOLDERS to listOf(R.string.files_add_folder),
)

private const val PORTRAIT = "w411dp-h891dp-night-xxhdpi"
private const val NARROW_PORTRAIT = "w360dp-h800dp-night-xhdpi"

/** The S24+'s app window in portrait (1080 x 2340 px at 450 dpi, less the status and gesture bars). */
private const val S24_PORTRAIT = "w384dp-h780dp-night-xxhdpi"
private const val GERMAN_SHORT_PORTRAIT = "w384dp-h720dp-night-xxhdpi"

/** Polish: Recent's picture fits with the label; Favorites' own text fits it only without (Robolectric). */
private const val SPLIT_PORTRAIT = "w384dp-h707dp-night-xxhdpi"
private const val TALL_PORTRAIT = "w384dp-h960dp-night-xxhdpi"
private const val SHORT_PORTRAIT = "w360dp-h640dp-night-xhdpi"
private const val LANDSCAPE = "w891dp-h411dp-night-xxhdpi"

/** How far, in dp, Favorites' picture may move from Recent's when only Favorites drops the label (measured 4.7). */
private const val SPLIT_SHIFT_DP = 8f

/** How far apart, in dp, the two tabs' pictures may be and still be in the same place. */
private const val SAME_PLACE_DP = 4f
