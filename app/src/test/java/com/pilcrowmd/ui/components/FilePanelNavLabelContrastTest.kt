// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.wcagContrast
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S8-A152 (rc117 note 9): the selected tab's label on the file panel's bottom bar reaches 4.5:1 on the
 * bar in every theme. It was the accent, measured 3.7:1 on the Dark bar.
 */
class FilePanelNavLabelContrastTest {

    @Test
    fun theSelectedLabelReachesFourAndAHalfToOneOnTheBarInEveryTheme() {
        val themes = mapOf("Dark" to DarkColorScheme, "AMOLED" to AmoledColorScheme, "Light" to LightColorScheme)
        for ((name, c) in themes) {
            val ratio = wcagContrast(navSelectedLabelColor(c), navBarColor(c))
            println("S8-A152 nav label contrast $name: %.2f:1".format(ratio))
            assertTrue("$name selected label is %.2f:1 on the bar, below 4.5:1".format(ratio), ratio >= 4.5)
        }
    }
}
