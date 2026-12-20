// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.text.format.DateUtils
import java.util.Locale
import kotlin.math.abs

/**
 * How long ago [time] was, worded by Android (abbreviated, to the minute), for use inside a file
 * panel row's second line ("<folder> · opened 2 hr. ago"). Android words a relative time as the start
 * of a sentence ("Il y a 7 min", "Hace 10 min", "Yesterday"), which reads wrong after "ouvert",
 * "abierto" or "Opened", so a relative time starts in lower case here (S8-A145). Android gives a
 * relative time only within a week; past that it gives a date ("Dec 5"), which keeps its own case.
 */
internal fun panelAgo(time: Long, now: Long): String {
    val ago = DateUtils.getRelativeTimeSpanString(
        time,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
    return if (abs(now - time) < DateUtils.WEEK_IN_MILLIS) {
        ago.replaceFirstChar { it.lowercase(Locale.getDefault()) }
    } else {
        ago
    }
}
