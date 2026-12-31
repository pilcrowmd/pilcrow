// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import com.pilcrowmd.MainActivity
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration

/**
 * Starts the real [MainActivity] and leaves Compose usable for the next test (S8-A191). A test that starts
 * the real Activity gets it from [build], never from Robolectric directly.
 *
 * Compose has ONE main-thread dispatcher per process, and it remembers that its message is on the way.
 * Robolectric empties the main queue after every test. A message still in it is lost, the dispatcher waits
 * for it for good, and every later test in the process that needs Compose fails ("app not idle"). The
 * app's background work can post such a message after the test's last line: the Recent list did.
 *
 * So the Activity is closed, which stops that work, and the queue then runs until it has stayed empty for
 * [QUIET_MS]: work already on another thread still reports back once.
 */
class MainActivityRule : ExternalResource() {

    private val started = mutableListOf<ActivityController<MainActivity>>()

    fun build(intent: Intent = Intent(Intent.ACTION_MAIN)): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, intent).also { started += it }

    override fun after() = try {
        started.forEach { it.close() }
    } finally {
        runQueueDry()
    }

    private fun runQueueDry() {
        val main = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        var quietSince = System.currentTimeMillis()
        while (System.currentTimeMillis() - quietSince < QUIET_MS && System.currentTimeMillis() < deadline) {
            // A message for the next frame counts too: it may start work that reports back later (S8-A209).
            val next = main.nextScheduledTaskTime.toMillis()
            val dueWithinFrame = next != 0L && next <= SystemClock.uptimeMillis() + FRAME_MS
            if (!main.isIdle || dueWithinFrame) quietSince = System.currentTimeMillis()
            // By a frame, not idle(): Compose also waits for frames, and those come with the clock.
            main.idleFor(Duration.ofMillis(FRAME_MS))
            Thread.sleep(POLL_MS)
        }
        main.idle()
        check(System.currentTimeMillis() < deadline) { "the main queue was still busy ${TIMEOUT_MS} ms after the test" }
    }

    private companion object {
        const val QUIET_MS = 200L
        const val TIMEOUT_MS = 5_000L
        const val FRAME_MS = 17L
        const val POLL_MS = 5L
    }
}
