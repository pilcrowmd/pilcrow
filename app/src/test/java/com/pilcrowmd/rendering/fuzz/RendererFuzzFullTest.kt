// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import com.pilcrowmd.testing.FuzzSuite
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The full renderer fuzz run: 100,000 cases by default. Runs only in `testFuzzDebug`
 * (`./gradlew testFuzzDebug -PfuzzSeed=… -PfuzzCases=…`), never in the PR gate.
 *
 * Findings — the original and minimised input of every crash, hang or lost neighbour — are written
 * to `app/build/fuzz-findings/`, named by seed and case, as they are found.
 */
@Category(FuzzSuite::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class RendererFuzzFullTest {

    @Test(timeout = 4 * 60 * 60 * 1000L)
    fun `a hundred thousand hostile markdown inputs render with no throw, no hang and no lost neighbour`() {
        val seed = prop("pilcrow.fuzz.seed")?.toLong() ?: DEFAULT_SEED
        val cases = prop("pilcrow.fuzz.cases")?.toInt() ?: DEFAULT_CASES
        val slowMs = prop("pilcrow.fuzz.slowMs")?.toLong() ?: DEFAULT_SLOW_MS
        val hangMs = prop("pilcrow.fuzz.hangMs")?.toLong() ?: DEFAULT_HANG_MS
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        FuzzCampaign(seed, cases, slowMs, hangMs).run(activity).assertClean()
    }

    /** A property that is set must parse: a typo fails the run instead of silently using the default. */
    private fun prop(name: String): String? = System.getProperty(name)?.takeIf { it.isNotBlank() }

    private companion object {
        const val DEFAULT_SEED = 1L
        const val DEFAULT_CASES = 100_000
        const val DEFAULT_SLOW_MS = 2_000L

        // A true hang never returns; a case that finishes in tens of seconds is slow (M-351), not hung.
        const val DEFAULT_HANG_MS = 120_000L
    }
}
