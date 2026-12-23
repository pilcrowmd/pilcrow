// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

/**
 * Runs the work that walks a whole Markdown tree on a thread with room for it (S8-A169). Those walks recurse
 * per nesting level, and a background thread's own ~1 MB stack left a thin margin over
 * [NestingLimit.MAX_DEPTH] (200): on an API 34 emulator the reader's parse and the PDF export both passed
 * depth 275 and overflowed at 300. With [STACK_BYTES] both pass 900, with quotes, lists and task lists alike.
 */
object DeepStack {

    /** Measured on API 34: Android adds about 1 MB, so the thread has 3 MB. Only the pages used take memory. */
    private const val STACK_BYTES = 2L * 1024 * 1024

    /**
     * [block]'s result, or what it threw. The caller waits for it, so what the caller's own thread gave (one
     * parse at a time, a cancelled load that finishes unseen) stays as it was. Never call it on Main.
     */
    @Suppress("TooGenericExceptionCaught") // Handed to the caller, which decides.
    fun <T> run(block: () -> T): T {
        var value: T? = null
        var failure: Throwable? = null
        val work = {
            // Not runCatching: its Result is an allocation, and what is caught may be an OutOfMemoryError.
            try {
                value = block()
            } catch (e: Throwable) {
                failure = e
            }
        }
        val thread = Thread(null, work, "deep-stack", STACK_BYTES)
        thread.start()
        thread.join()
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST") // No failure, so [block] returned a T (null only if T allows it).
        return value as T
    }
}
