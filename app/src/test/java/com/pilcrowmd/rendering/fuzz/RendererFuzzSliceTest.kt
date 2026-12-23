// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Safeguard 3 ("render never crashes") under hostile input — the PR-gate slice.
 *
 * A fixed seed, so a red run here is reproducible from the seed and case it prints. The gate runs the
 * first 200 cases of the set; the full set of 2,000 (same seed) runs every night on the home runner in
 * `RendererFuzzFullTest` (`testFuzzDebug`, `.github/workflows/fuzz.yml`; 100,000 by default locally).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class RendererFuzzSliceTest {

    @Test(timeout = 600_000)
    fun `a fixed-seed slice of hostile markdown renders with no throw, no hang and no lost neighbour`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        FuzzCampaign(SLICE_SEED, SLICE_CASES, slowMs = SLOW_MS, hangMs = HANG_MS).run(activity).assertClean()
    }

    @Test
    fun `a case is a pure function of its seed and index`() {
        val cases = (0 until 200)
        val first = cases.map { MarkdownFuzzGenerator.generate(SLICE_SEED, it).markdown }
        val again = cases.reversed().map { MarkdownFuzzGenerator.generate(SLICE_SEED, it).markdown }.reversed()
        assertEquals("replaying a case must not depend on run order", first, again)
        assertNotEquals(first, cases.map { MarkdownFuzzGenerator.generate(SLICE_SEED + 1, it).markdown })
        assertEquals(
            "every family is exercised",
            MarkdownFuzzGenerator.Family.entries.toSet(),
            cases.map { MarkdownFuzzGenerator.generate(SLICE_SEED, it).family }.toSet(),
        )
    }

    private companion object {
        const val SLICE_SEED = 20_260_927L

        // About 200 in the gate; the full 2,000 run nightly (fuzz.yml).
        const val SLICE_CASES = 200
        const val SLOW_MS = 2_000L
        const val HANG_MS = 10_000L
    }
}
