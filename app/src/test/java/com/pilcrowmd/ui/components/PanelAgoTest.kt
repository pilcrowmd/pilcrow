// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.text.format.DateUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import java.util.TimeZone

/**
 * S8-A145 T12: the panel's "how long ago" inside a row's second line. Android words a relative time
 * as the start of a sentence ("Il y a 7 min", "Hace 10 min", "Yesterday"), which reads wrong after
 * "ouvert" / "abierto" / "Opened" (seen on the emulator in French, Spanish and German). A relative
 * time therefore starts in lower case; a date (a week or more away, past or future) keeps Android's
 * own case. Android counts days in the default time zone, so the tests pin it to UTC.
 */
@RunWith(RobolectricTestRunner::class)
class PanelAgoTest {

    private val savedLocale = Locale.getDefault()
    private val savedZone = TimeZone.getDefault()
    private val now = 1_800_000_000_000L

    @Before
    fun pinTimeZone() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restore() {
        Locale.setDefault(savedLocale)
        TimeZone.setDefault(savedZone)
    }

    private fun android(time: Long) = DateUtils.getRelativeTimeSpanString(
        time,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()

    @Test
    fun yesterdayIsLowerCaseInsideALine() {
        Locale.setDefault(Locale.US)
        // The fixture: Android itself capitalises it, so the helper is what decides the case.
        assertEquals("Yesterday", android(now - 30 * HOUR))
        assertEquals("yesterday", panelAgo(now - 30 * HOUR, now))
    }

    @Test
    fun aFrenchRelativeTimeIsLowerCaseInsideALine() {
        Locale.setDefault(Locale.FRENCH)
        val raw = android(now - 7 * MINUTE)
        assertTrue("Android starts it with a capital: $raw", raw.first().isUpperCase())
        assertEquals(raw.replaceFirstChar { it.lowercase(Locale.FRENCH) }, panelAgo(now - 7 * MINUTE, now))
    }

    @Test
    fun aDateAWeekOrMoreAgoKeepsItsCase() {
        Locale.setDefault(Locale.US)
        val time = now - 10 * DAY
        assertTrue(android(time).first().isUpperCase())
        assertEquals(android(time), panelAgo(time, now))
    }

    @Test
    fun exactlyAWeekAgoIsADateAndKeepsItsCase() {
        Locale.setDefault(Locale.US)
        val time = now - 7 * DAY
        assertTrue(android(time).first().isUpperCase())
        assertEquals(android(time), panelAgo(time, now))
    }

    @Test
    fun aDateAWeekOrMoreAheadKeepsItsCase() {
        // A clock that is wrong can put a file in the future; Android then gives a date too.
        Locale.setDefault(Locale.US)
        val time = now + 10 * DAY
        assertTrue(android(time).first().isUpperCase())
        assertEquals(android(time), panelAgo(time, now))
    }

    @Test
    fun aRelativeTimeAheadIsLowerCase() {
        Locale.setDefault(Locale.US)
        val raw = android(now + 5 * MINUTE)
        assertTrue("Android starts it with a capital: $raw", raw.first().isUpperCase())
        assertEquals(raw.replaceFirstChar { it.lowercase(Locale.US) }, panelAgo(now + 5 * MINUTE, now))
    }

    @Test
    fun anEnglishHoursAgoIsUnchanged() {
        Locale.setDefault(Locale.US)
        assertEquals("2 hr. ago", panelAgo(now - 2 * HOUR, now))
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
