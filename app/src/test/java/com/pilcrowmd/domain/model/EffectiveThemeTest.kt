// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** S8-A116: Follow system picks Light by day and the chosen night theme by night. */
class EffectiveThemeTest {

    @Test
    fun `following the system, a light system gives Light whatever the night theme`() {
        assertEquals(ThemeMode.LIGHT, effectiveTheme(ThemeMode.DARK, true, ThemeMode.DARK, systemDark = false))
        assertEquals(ThemeMode.LIGHT, effectiveTheme(ThemeMode.DARK, true, ThemeMode.AMOLED, systemDark = false))
    }

    @Test
    fun `following the system, a dark system gives the chosen night theme`() {
        assertEquals(ThemeMode.DARK, effectiveTheme(ThemeMode.LIGHT, true, ThemeMode.DARK, systemDark = true))
        assertEquals(ThemeMode.AMOLED, effectiveTheme(ThemeMode.LIGHT, true, ThemeMode.AMOLED, systemDark = true))
    }

    @Test
    fun `not following the system, the chosen theme stays whatever the system does`() {
        for (chosen in ThemeMode.entries) {
            for (systemDark in listOf(false, true)) {
                assertEquals(chosen, effectiveTheme(chosen, false, ThemeMode.AMOLED, systemDark))
            }
        }
    }
}
