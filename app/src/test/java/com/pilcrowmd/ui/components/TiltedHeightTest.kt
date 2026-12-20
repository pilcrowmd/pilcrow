// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S8-A156: the empty-tab picture is laid out at [layoutHeightFor] the slot and must then draw, tilted,
 * exactly the slot's height ([drawnHeight]), never more. Pure maths: the layout tests cannot see it,
 * as the slot's clip hides an overflow from them.
 */
class TiltedHeightTest {

    @Test
    fun theLaidOutHeightDrawsExactlyTheSlot() {
        listOf(100.dp, 160.dp, 240.dp, 360.dp, 520.dp).forEach { slot ->
            val drawn = drawnHeight(layoutHeightFor(slot))
            assertEquals("slot $slot", slot.value, drawn.value, 0.01f)
        }
    }

    @Test
    fun theTiltDrawsShorterThanTheLayoutAndFartherIsShorterStill() {
        val ratios = listOf(100.dp, 200.dp, 300.dp).map { drawnHeight(it) / it }
        assertTrue("drawn under laid out: $ratios", ratios.all { it < 1f })
        // Perspective: a taller picture's top is farther away, so it is drawn smaller in proportion.
        assertTrue("ratio falls with height: $ratios", ratios.zipWithNext().all { (a, b) -> b < a })
        // 34 degrees from 576 dp: cos 34 / (1 + 300 / 576 * sin 34) = 0.643.
        assertEquals(0.643f, ratios.last(), 0.002f)
    }

    @Test
    fun aSlotPastTheVanishingLineIsUnbounded() {
        assertEquals(Dp.Infinity, layoutHeightFor(2000.dp))
    }
}
