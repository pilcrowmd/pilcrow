// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import org.robolectric.Shadows.shadowOf

private const val TIMEOUT_MS = 10_000L
private const val POLL_MS = 5L

/**
 * Ends the scope a test gave its DataStore, and waits until it has ended (S8-A202). Call it in `@After`,
 * never a bare `cancel()`: the TemporaryFolder rule deletes the folder right after, and a settings write
 * already moving its file into place does not notice the cancel. It then fails, and `runTest` reports
 * that failure in whichever test comes next.
 *
 * The main queue runs meanwhile, because a settings change asked for on the main thread is worked out there.
 */
internal fun CoroutineScope.cancelAndWait() {
    val job = coroutineContext.job
    job.cancel()
    val deadline = System.currentTimeMillis() + TIMEOUT_MS
    while (!job.isCompleted && System.currentTimeMillis() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(POLL_MS)
    }
    check(job.isCompleted) { "the scope had not ended $TIMEOUT_MS ms after its cancel" }
}
