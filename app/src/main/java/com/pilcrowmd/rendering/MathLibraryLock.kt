// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import java.util.concurrent.ExecutorService
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.Future

/**
 * S8-A201: one formula at a time goes through JLaTeXMath, whatever the thread. The library keeps its fonts,
 * alphabets and macros in plain static maps and loads an alphabet (Greek, Cyrillic) when a formula first has
 * one of its letters: two threads doing that at once broke the formula, which then was never drawn. Held for
 * a single formula, so the main thread waits for no more than that.
 */
internal object MathLibraryLock {

    fun <T> use(block: () -> T): T = synchronized(this, block)

    /** The background pool the maths plugin draws on, with each drawing under the lock. */
    val executor: ExecutorService = object : ExecutorService by ForkJoinPool.commonPool() {
        override fun submit(task: Runnable): Future<*> = ForkJoinPool.commonPool().submit { use(task::run) }
    }
}
