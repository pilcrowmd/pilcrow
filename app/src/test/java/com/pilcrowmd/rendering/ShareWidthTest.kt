// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import org.junit.Assert.assertEquals
import org.junit.Test

/** S8-A175: how a printed table's columns share the page. */
class ShareWidthTest {

    private fun share(widest: List<Int>, least: List<Int>, available: Int) =
        shareWidth(widest.toIntArray(), least.toIntArray(), available).toList()

    @Test
    fun columnsThatFitKeepTheirWidth() {
        assertEquals(listOf(100, 50), share(listOf(100, 50), listOf(10, 10), 150))
    }

    @Test
    fun onlyTheWideColumnsGetNarrowerAndTheLineIsFull() {
        assertEquals(listOf(50, 126, 125, 40), share(listOf(50, 240, 200, 40), listOf(20, 20, 20, 20), 341))
    }

    @Test
    fun noColumnGoesBelowItsLeast() {
        assertEquals(listOf(180, 70, 50), share(listOf(240, 240, 50), listOf(180, 30, 30), 300))
    }

    @Test
    fun tooLittleRoomGivesTheLeast() {
        assertEquals(listOf(30, 40), share(listOf(100, 100), listOf(30, 40), 50))
    }
}
