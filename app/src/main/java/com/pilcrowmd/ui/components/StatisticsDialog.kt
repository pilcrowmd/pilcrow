// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.ui.theme.mdColors
import java.text.NumberFormat
import java.util.Locale

/**
 * The Statistics dialog (issue #51): one row per count, the name on the left in the quieter colour and
 * the number on the right, a note on what was counted, and Close. [stats] null: still counting. A row
 * that does not apply (Headings in plain text) is left out. TalkBack reads each row as one item, name
 * and value together.
 */
@Composable
internal fun StatisticsDialog(stats: DocumentStats?, onDismiss: () -> Unit) {
    val c = mdColors()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.secondarySurface,
        titleContentColor = c.primaryText,
        textContentColor = c.secondaryText,
        title = { Text(stringResource(R.string.statistics_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (stats == null) {
                    Text(stringResource(R.string.statistics_counting), color = c.secondaryText)
                } else {
                    StatisticsRows(stats, numbers::format)
                    Spacer(Modifier.height(16.dp))
                    val note = when {
                        stats.tooLargeForMarkdown -> R.string.statistics_note_large
                        stats.headings == null -> R.string.statistics_note_plain
                        else -> R.string.statistics_note_markdown
                    }
                    Text(
                        stringResource(note, numbers.format(DocumentStats.WORDS_PER_MINUTE)),
                        color = c.secondaryText,
                        fontSize = 13.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.main_action_close), color = c.primaryText)
            }
        },
    )
}

@Composable
private fun StatisticsRows(stats: DocumentStats, number: (Long) -> String) {
    StatisticsRow(stringResource(R.string.statistics_words), number(stats.words.toLong()))
    StatisticsRow(stringResource(R.string.statistics_characters), number(stats.characters.toLong()))
    StatisticsRow(
        stringResource(R.string.statistics_characters_without_spaces),
        number(stats.charactersWithoutSpaces.toLong()),
    )
    StatisticsRow(stringResource(R.string.statistics_paragraphs), number(stats.paragraphs.toLong()))
    StatisticsRow(stringResource(R.string.statistics_lines), number(stats.lines.toLong()))
    stats.headings?.let { StatisticsRow(stringResource(R.string.statistics_headings), number(it.toLong())) }
    StatisticsRow(
        stringResource(R.string.statistics_reading_time),
        readingTime(stats.readingMinutes, number, spoken = false),
        readingTime(stats.readingMinutes, number, spoken = true),
    )
}

/**
 * One count: [label] left, [value] right; TalkBack reads both as one item, the value as [spokenValue].
 * When the two do not fit on one line (a large text size, a long name), the value goes under its name,
 * at the right, so neither is broken inside a word to make room for the other.
 */
@Composable
private fun StatisticsRow(label: String, value: String, spokenValue: String = value) {
    val c = mdColors()
    val description = stringResource(R.string.statistics_row_description, label, spokenValue)
    Layout(
        content = {
            Text(label, color = c.secondaryText)
            Text(value, color = c.primaryText, textAlign = TextAlign.End)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = description },
    ) { measurables, constraints ->
        val (labelText, valueText) = measurables
        val width = constraints.maxWidth
        val gap = ROW_GAP.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val valueWidth = valueText.maxIntrinsicWidth(Constraints.Infinity)
        if (labelText.maxIntrinsicWidth(Constraints.Infinity) + gap + valueWidth <= width) {
            val v = valueText.measure(loose)
            val l = labelText.measure(loose.copy(maxWidth = (width - gap - v.width).coerceAtLeast(0)))
            val height = maxOf(l.height, v.height)
            layout(width, height) {
                l.placeRelative(0, (height - l.height) / 2)
                v.placeRelative(width - v.width, (height - v.height) / 2)
            }
        } else {
            val l = labelText.measure(loose)
            val v = valueText.measure(loose)
            layout(width, l.height + v.height) {
                l.placeRelative(0, 0)
                v.placeRelative(width - v.width, l.height)
            }
        }
    }
}

/** "< 1 min", "12 min", "3 h 48 min"; [spoken]: the same in words, for TalkBack. */
@Composable
private fun readingTime(minutes: Int, number: (Long) -> String, spoken: Boolean): String {
    if (minutes == 0) {
        return stringResource(
            if (spoken) R.string.statistics_under_a_minute_spoken else R.string.statistics_under_a_minute,
        )
    }
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    val minutesText = pluralStringResource(
        if (spoken) R.plurals.statistics_minutes_spoken else R.plurals.statistics_minutes,
        rest,
        number(rest.toLong()),
    )
    if (hours == 0) return minutesText
    val hoursText = pluralStringResource(
        if (spoken) R.plurals.statistics_hours_spoken else R.plurals.statistics_hours,
        hours,
        number(hours.toLong()),
    )
    return if (rest == 0) hoursText else stringResource(R.string.statistics_hours_and_minutes, hoursText, minutesText)
}

private const val MINUTES_PER_HOUR = 60
private val ROW_GAP = 16.dp
