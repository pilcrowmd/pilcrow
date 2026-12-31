// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import com.pilcrowmd.domain.model.ReadingWidth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S8-A144 T10, T11: when the screen shows two panes, and how long a line of reader text may be. */
class PanelLayoutTest {

    private fun layout(smallest: Int, width: Int, height: Int, shown: Boolean, doc: Boolean) =
        panelLayoutFor(true, smallest, width, height, panelShown = shown, documentOpen = doc)

    @Test
    fun aPhoneInLandscapeStaysOnePane() {
        // S24+ sideways: 832 x 384 dp, smallest width 384.
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(true, 384, 832, 384))
    }

    @Test
    fun aTabletInLandscapeShowsTwoPanes() {
        // Pixel Tablet sideways: 1280 x 800 dp.
        assertEquals(PanelLayout.TWO_PANE, panelLayoutFor(true, 800, 1280, 800))
    }

    /** S8-A194 (F-10): sideways too, the document keeps its 400 dp beside the panel, or there is one pane. */
    @Test
    fun aNarrowTabletInLandscapeStaysOnePaneAsAPhoneDoes() {
        // 640 x 600 dp left the document 279 dp beside the panel; its toolbar needs up to 400.
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(true, 600, 640, 600))
        assertEquals("760 dp", PanelLayout.ONE_PANE, panelLayoutFor(true, 700, 760, 700))
        assertEquals("761 dp", PanelLayout.TWO_PANE, panelLayoutFor(true, 700, 761, 700))
        assertEquals("whatever the button said upright", PanelLayout.ONE_PANE, layout(600, 640, 600, true, true))
        assertFalse("no Files button either", panelToggleAvailableFor(true, 600, 640))
        assertFalse(panelHideableFor(true, 600, 640, 600, panelShown = true, documentOpen = true))
    }

    @Test
    fun aTabletInPortraitStaysOnePaneWithTheDefaults() {
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(true, 800, 800, 1280))
    }

    @Test
    fun aTabletInPortraitShowsTwoPanesOnlyWithTheButtonOnAndADocumentOpen() {
        assertEquals(
            PanelLayout.TWO_PANE,
            layout(800, 800, 1280, shown = true, doc = true),
        )
        assertEquals(
            "hidden by default beside a document",
            PanelLayout.ONE_PANE,
            layout(800, 800, 1280, shown = false, doc = true),
        )
        assertEquals(
            "no document: the panel alone, full screen",
            PanelLayout.ONE_PANE,
            layout(800, 800, 1280, shown = true, doc = false),
        )
    }

    @Test
    fun aTabletInLandscapeFollowsTheButtonBesideADocumentAndShowsThePanelWithoutOne() {
        // S8-A214
        assertEquals(PanelLayout.TWO_PANE, layout(800, 1280, 800, shown = true, doc = true))
        assertEquals(PanelLayout.ONE_PANE, layout(800, 1280, 800, shown = false, doc = true))
        assertEquals("no document", PanelLayout.TWO_PANE, layout(800, 1280, 800, shown = false, doc = false))
        assertEquals("no document", PanelLayout.TWO_PANE, layout(800, 1280, 800, shown = true, doc = false))
    }

    @Test
    fun aPhoneNeverShowsTwoPanesWhateverTheButtonSays() {
        // S24+: 384 x 832 dp upright, 832 x 384 sideways; smallest width 384.
        assertEquals(PanelLayout.ONE_PANE, layout(384, 384, 832, shown = true, doc = true))
        assertEquals(PanelLayout.ONE_PANE, layout(384, 832, 384, shown = true, doc = true))
    }

    @Test
    fun withTheFlagOffTheButtonChangesNothing() {
        assertEquals(
            PanelLayout.ONE_PANE,
            panelLayoutFor(false, 800, 800, 1280, panelShown = true, documentOpen = true),
        )
    }

    @Test
    fun theFilesButtonIsOnlyForATabletWithTheFlagOn() {
        assertTrue(panelToggleAvailableFor(true, 800, 800))
        assertTrue("landscape too (S8-A214)", panelToggleAvailableFor(true, 800, 1280))
        assertFalse("a phone", panelToggleAvailableFor(true, 384, 384))
        assertFalse("a phone sideways", panelToggleAvailableFor(true, 384, 832))
        assertFalse("flag off", panelToggleAvailableFor(false, 800, 800))
    }

    @Test
    fun backMayHideThePanelOnlyWhenTheButtonShowedItBesideADocument() {
        assertTrue(panelHideableFor(true, 800, 800, 1280, panelShown = true, documentOpen = true))
        assertFalse("landscape", panelHideableFor(true, 800, 1280, 800, panelShown = true, documentOpen = true))
        assertFalse("no document", panelHideableFor(true, 800, 800, 1280, panelShown = true, documentOpen = false))
        assertFalse("not shown", panelHideableFor(true, 800, 800, 1280, panelShown = false, documentOpen = true))
        assertFalse("a phone", panelHideableFor(true, 384, 384, 832, panelShown = true, documentOpen = true))
    }

    @Test
    fun aNarrowTabletKeepsTheDocumentItsToolbarWidthOrGetsNoButton() {
        // 360 (panel) + 1 (divider) + 400 (the editor bar with the Files button) = 761 dp.
        assertFalse("760 dp", panelToggleAvailableFor(true, 760, 760))
        assertTrue("761 dp", panelToggleAvailableFor(true, 761, 761))
        assertFalse(panelHideableFor(true, 760, 760, 1280, panelShown = true, documentOpen = true))
        assertTrue(panelHideableFor(true, 761, 761, 1280, panelShown = true, documentOpen = true))
        assertEquals("never squeezed", PanelLayout.ONE_PANE, layout(760, 760, 1280, shown = true, doc = true))
        assertEquals(PanelLayout.TWO_PANE, layout(761, 761, 1280, shown = true, doc = true))
    }

    @Test
    fun theButtonResetsOnlyWhenAnOpenDocumentCloses() {
        assertFalse("open -> closed: reset", panelShownAfter(wasOpen = true, isOpen = false, shown = true))
        assertTrue("open -> open (also a file opened from the panel): kept", panelShownAfter(true, true, true))
        assertTrue("closed -> open: kept", panelShownAfter(false, true, true))
        assertTrue("a cold restore: no document yet, the saved flag stands", panelShownAfter(false, false, true))
        assertFalse("hidden stays hidden", panelShownAfter(true, false, false))
        assertFalse(panelShownAfter(true, true, false))
    }

    @Test
    fun aSquareScreenIsNotLandscape() {
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(true, 800, 800, 800))
    }

    @Test
    fun withTheFlagOffATabletStaysOnePane() {
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(false, 800, 1280, 800))
    }

    @Test
    fun smallestWidthOf600IsATabletAnd599IsNot() {
        assertEquals(PanelLayout.TWO_PANE, panelLayoutFor(true, 600, 960, 600))
        assertEquals(PanelLayout.ONE_PANE, panelLayoutFor(true, 599, 960, 599))
    }

    @Test
    fun theReadingWidthSetsTheTabletColumnInAnyOrientation() {
        assertEquals(520, readerTextWidthDpFor(true, 800, ReadingWidth.NARROW))
        assertEquals(680, readerTextWidthDpFor(true, 800, ReadingWidth.MEDIUM))
        assertEquals(680, readerTextWidthDpFor(true, 600, ReadingWidth.MEDIUM))
        assertNull(readerTextWidthDpFor(true, 800, ReadingWidth.WIDE))
    }

    @Test
    fun theReaderKeepsItsFullWidthOnAPhoneOrWithTheFlagOff() {
        for (width in ReadingWidth.entries) {
            assertNull(readerTextWidthDpFor(true, 384, width))
            assertNull(readerTextWidthDpFor(true, 599, width))
            assertNull(readerTextWidthDpFor(false, 800, width))
        }
    }

    @Test
    fun readingWidthIsOfferedOnlyWhereTheReaderHasAColumn() {
        assertTrue(readingWidthAvailableFor(true, 600))
        assertTrue(readingWidthAvailableFor(true, 800))
        assertFalse(readingWidthAvailableFor(true, 599))
        assertFalse(readingWidthAvailableFor(true, 384))
        assertFalse(readingWidthAvailableFor(false, 800))
    }

    @Test
    fun aNewFileOverUnsavedEditsAsksToCloseFirst() {
        assertEquals(NewFileAction.ASK_TO_CLOSE, newFileAction(saving = false, dirty = true))
    }

    @Test
    fun aNewFileOverACleanDocumentIsCreated() {
        assertEquals(NewFileAction.CREATE, newFileAction(saving = false, dirty = false))
    }

    @Test
    fun aNewFileDuringASaveDoesNothing() {
        assertEquals(NewFileAction.IGNORE, newFileAction(saving = true, dirty = true))
        assertEquals(NewFileAction.IGNORE, newFileAction(saving = true, dirty = false))
    }
}
