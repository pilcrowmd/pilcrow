// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import com.pilcrowmd.rendering.fuzz.FuzzCampaign.Companion.swallowsFollowingBlocks
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The fuzz oracle must be able to fail: text the reader hides is not "painted", and a construct
 * that closes does not excuse the paragraph after it from the lost-neighbour check.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FuzzOracleTest {

    private val harness by lazy { ReaderFuzzHarness(Robolectric.buildActivity(Activity::class.java).setup().get()) }

    /**
     * A closed section's body is bound at its real adapter position, found hidden, and left out.
     * Bound without a position, or collected regardless of visibility, the body would count as
     * painted and a hidden sentinel would pass the check.
     */
    @Test
    fun `the body of a closed details section is not painted`() {
        val painted = harness.render(
            "<details>\n<summary>Title</summary>\n\nQhiddenbody\n\n</details>\n\nQafter\n",
            "",
            ReaderFuzzHarness.Mode(reader = 0, plain = false),
        )
        assertFalse("hidden body counted as painted: $painted", "Qhiddenbody" in painted)
        assertTrue("text after the section must be painted: $painted", "Qafter" in painted)
    }

    @Test
    fun `only a construct left open excuses the paragraph after it`() {
        assertFalse(swallowsFollowingBlocks("```\ncode\n```"))
        assertTrue(swallowsFollowingBlocks("```\ncode"))
        assertTrue(swallowsFollowingBlocks("````\ncode\n```")) // a shorter run does not close
        assertTrue(swallowsFollowingBlocks("~~~\ncode\n```")) // nor does the other character
        assertFalse(swallowsFollowingBlocks("> ```\n> code\n> ```"))
        assertFalse(swallowsFollowingBlocks("<details>\n<summary>s</summary>\n\nbody\n\n</details>"))
        assertTrue(swallowsFollowingBlocks("<details>\n<summary>s</summary>\n\nbody"))
        assertTrue(swallowsFollowingBlocks("</details>\n\n<details>\n\nbody")) // a close before any open closes nothing
        assertFalse(swallowsFollowingBlocks("the word details alone"))
    }
}
