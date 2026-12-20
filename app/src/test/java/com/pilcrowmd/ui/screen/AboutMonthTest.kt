// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import com.pilcrowmd.domain.model.utcMidnightMillis
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import java.util.TimeZone

/** S8-A113: the About month as each app language writes it mid-sentence, through Android's ICU. */
@RunWith(RobolectricTestRunner::class)
class AboutMonthTest {

    private val defaultZone = TimeZone.getDefault()
    private val defaultIcuZone = android.icu.util.TimeZone.getDefault()

    // ICU keeps its own default zone, and its setDefault is hidden from the SDK stubs.
    private fun setIcuDefault(zone: android.icu.util.TimeZone) {
        android.icu.util.TimeZone::class.java
            .getMethod("setDefault", android.icu.util.TimeZone::class.java)
            .invoke(null, zone)
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(defaultZone)
        setIcuDefault(defaultIcuZone)
    }

    @Test
    fun `the About month is cased as mid-sentence in each app language`() {
        val dec = utcMidnightMillis("2026-12-01")!!
        val expected = mapOf(
            "en" to "December 2026",
            "de" to "Dezember 2026",
            "it" to "dicembre 2026",
            "fr" to "décembre 2026",
            "es" to "diciembre 2026",
            "uk" to "грудень 2026",
            "zh-CN" to "十二月 2026",
            "hi" to "दिसंबर 2026",
            "pl" to "grudzień 2026",
        )
        expected.forEach { (tag, month) ->
            assertEquals(tag, month, aboutMonthYear(dec, Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun `a month the device ICU titlecases takes each language's mid-sentence case`() {
        // The S24+ ICU gives these titlecased in every pattern, middle-of-sentence context or not.
        val expected = mapOf(
            "it" to ("Dicembre 2026" to "dicembre 2026"),
            "fr" to ("Décembre 2026" to "décembre 2026"),
            "es" to ("Diciembre 2026" to "diciembre 2026"),
            "uk" to ("Грудень 2026" to "грудень 2026"),
            "en" to ("December 2026" to "December 2026"),
            "de" to ("Dezember 2026" to "Dezember 2026"),
            "zh-CN" to ("十二月 2026" to "十二月 2026"),
            "hi" to ("दिसंबर 2026" to "दिसंबर 2026"),
            "pl" to ("Grudzień 2026" to "grudzień 2026"),
        )
        expected.forEach { (tag, case) ->
            assertEquals(tag, case.second, midSentenceCase(case.first, Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun `the month is taken in UTC, not the device timezone`() {
        // 1 December at UTC midnight is still 30 November in Los Angeles: a month formatted in the
        // device's zone would say novembre.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        setIcuDefault(android.icu.util.TimeZone.getTimeZone("America/Los_Angeles"))
        assertEquals("dicembre 2026", aboutMonthYear(utcMidnightMillis("2026-12-01")!!, Locale.ITALIAN))
    }
}
