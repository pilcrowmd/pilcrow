// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityRuleTest {

    /**
     * S8-A209: work that asks for the next frame each time, as Compose does. Its message is never due when the
     * rule looks, so the rule has to count the one for the coming frame.
     */
    @Test
    fun `the rule waits for work that goes on frame by frame`() {
        val main = Handler(Looper.getMainLooper())
        var frames = 0
        fun frame() {
            main.postDelayed({ if (++frames < FRAMES) frame() }, FRAME_MS)
        }
        val body = object : Statement() {
            override fun evaluate() = frame()
        }

        MainActivityRule().apply(body, Description.EMPTY).evaluate()

        assertEquals(FRAMES, frames)
    }

    private companion object {
        const val FRAME_MS = 16L

        // The rule steps a frame at a time and rests 5 ms: 200 ms of quiet are over long before these are.
        const val FRAMES = 100
    }
}
