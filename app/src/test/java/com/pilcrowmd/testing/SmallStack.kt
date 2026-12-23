// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

/** What [block] threw, or null, when run on a thread with a [stackKb] KB stack. */
fun failureOnStack(stackKb: Int, block: () -> Unit): Throwable? {
    var failure: Throwable? = null
    val thread = Thread(null, { failure = runCatching(block).exceptionOrNull() }, "small-stack", stackKb * 1024L)
    thread.isDaemon = true
    thread.start()
    thread.join(JOIN_TIMEOUT_MS)
    if (thread.isAlive) {
        thread.interrupt()
        error("the block did not finish within $JOIN_TIMEOUT_MS ms")
    }
    return failure
}

private const val JOIN_TIMEOUT_MS = 60_000L
