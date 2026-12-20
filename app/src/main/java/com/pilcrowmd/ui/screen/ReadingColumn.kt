// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import com.pilcrowmd.domain.model.ReadingWidth

/**
 * S8-A159: the width of the reader's text on a tablet at Reading width Narrow, in dp: 65 characters of
 * Classic at the default text size (7.98 dp each, 519 dp), the column of 1.1.6.
 */
internal const val READER_TEXT_WIDTH_NARROW_DP = 520

/** S8-A159: the width of the reader's text on a tablet at Reading width Medium, the default, in dp. */
internal const val READER_TEXT_WIDTH_MEDIUM_DP = 680

/**
 * S8-A159: whether the reader has a text column to size, so Settings shows Reading width: the file panel
 * on and a tablet, in any orientation. A phone reads at the full width and does not show the setting.
 */
fun readingWidthAvailableFor(enabled: Boolean, smallestWidthDp: Int): Boolean =
    enabled && smallestWidthDp >= TABLET_SMALLEST_WIDTH_DP

/**
 * S8-A144 T10, S8-A159: the width of the reader's text on a tablet, in dp, at [readingWidth]; null (the
 * full width) at Wide and wherever [readingWidthAvailableFor] is false. A pane narrower than the column
 * gives the text the pane.
 */
fun readerTextWidthDpFor(enabled: Boolean, smallestWidthDp: Int, readingWidth: ReadingWidth): Int? =
    if (!readingWidthAvailableFor(enabled, smallestWidthDp)) {
        null
    } else {
        when (readingWidth) {
            ReadingWidth.NARROW -> READER_TEXT_WIDTH_NARROW_DP
            ReadingWidth.MEDIUM -> READER_TEXT_WIDTH_MEDIUM_DP
            ReadingWidth.WIDE -> null
        }
    }
