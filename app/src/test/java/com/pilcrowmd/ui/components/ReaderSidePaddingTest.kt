// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** S8-A144 T10, S8-A159: the side padding that centres the reader's text column. */
class ReaderSidePaddingTest {

    @Test
    fun theColumnIsTheTextWidthPlusThePageMarginOnBothSides() {
        // 650 px of text, + 2 x 40 margin = 730; (2000 - 730) / 2 = 635 each side.
        assertEquals(635, readerSidePaddingPx(2000, 650, 40))
    }

    @Test
    fun aNarrowListGetsNoPadding() {
        // The column (730) is wider than the list (600): the text takes the whole list.
        assertEquals(0, readerSidePaddingPx(600, 650, 40))
        assertEquals(0, readerSidePaddingPx(0, 650, 40))
    }

    @Test
    fun aListExactlyAsWideAsTheColumnGetsNoPadding() {
        assertEquals(0, readerSidePaddingPx(730, 650, 40))
    }

    @Test
    fun anOddRemainderIsDropped() {
        // (1905 - 730) / 2 = 587.5: each side gets 587.
        assertEquals(587, readerSidePaddingPx(1905, 650, 40))
    }
}
