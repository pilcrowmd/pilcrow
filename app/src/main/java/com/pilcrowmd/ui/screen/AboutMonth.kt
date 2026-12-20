// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.icu.text.DisplayContext
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.util.Date
import java.util.Locale

/** App languages that write a month in lowercase mid-sentence (S8-A113). */
private val LOWERCASE_MONTH_LANGUAGES = setOf("it", "fr", "es", "uk", "pl")

/**
 * The release month and year for Settings → About, e.g. `dicembre 2026`, in UTC. Standalone month
 * (`LLLL`), which Ukrainian needs (`грудень`), cased as mid-sentence in [locale]. The S24+'s ICU
 * titlecases the Italian month in every pattern and ignores the middle-of-sentence context
 * (`Dicembre`, measured S8-A113), so the languages that write months in lowercase lowercase the first
 * letter themselves; en and de keep their capital, zh and hi have no case.
 */
fun aboutMonthYear(millis: Long, locale: Locale): String {
    val format = SimpleDateFormat("LLLL yyyy", ULocale.forLocale(locale))
    format.timeZone = TimeZone.getTimeZone("UTC")
    format.setContext(DisplayContext.CAPITALIZATION_FOR_MIDDLE_OF_SENTENCE)
    return midSentenceCase(format.format(Date(millis)), locale)
}

/** [monthYear] with its first letter lowercased in the [LOWERCASE_MONTH_LANGUAGES], else as is. */
internal fun midSentenceCase(monthYear: String, locale: Locale): String {
    if (locale.language !in LOWERCASE_MONTH_LANGUAGES || monthYear.isEmpty()) return monthYear
    val first = monthYear.codePointAt(0)
    val rest = monthYear.substring(Character.charCount(first))
    return String(Character.toChars(first)).lowercase(Locale.ROOT) + rest
}
