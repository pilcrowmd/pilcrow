// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pilcrowmd.R
import java.util.Locale
import kotlin.math.abs

/**
 * [panelAgo] as it stands after "Opened", "Edited" or "Added": a date gets the preposition or article
 * the app's language needs there ("geöffnet am 3. Dezember", "ouvert le 3 décembre"; S8-A195).
 */
@Composable
internal fun panelWhen(time: Long, now: Long): String {
    val ago = panelAgo(time, now)
    return if (isRelative(time, now)) ago else stringResource(R.string.file_panel_on_date, ago)
}

/** Android words a time as relative within a week, and as a date past that. */
private fun isRelative(time: Long, now: Long): Boolean = abs(now - time) < DateUtils.WEEK_IN_MILLIS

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
    return if (isRelative(time, now)) {
        ago.replaceFirstChar { it.lowercase(Locale.getDefault()) }
    } else {
        ago
    }
}
