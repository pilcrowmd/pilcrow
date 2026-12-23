// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import com.pilcrowmd.domain.markdown.PlainReason
import com.pilcrowmd.rendering.fuzz.MarkdownFuzzGenerator.FuzzCase
import org.junit.Assert.fail
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs `count` generated cases through [ReaderFuzzHarness] and records four kinds of finding:
 *
 *  - **CRASH** — anything thrown out of the reader path (Errors included: a StackOverflowError on
 *    deep nesting is exactly the failure this suite exists for);
 *  - **HANG** — a case that took longer than `hangMs`. A watchdog thread writes the input and the
 *    test thread's stack to [findingsDir] the moment the budget is passed, prints both, and then ends
 *    the JVM: a case on the test thread that never returns (a formula parse on the bind path, M-260)
 *    cannot be stopped from inside, and the run has failed already, so waiting changes nothing;
 *  - **UNRENDERABLE** — the reader model's own catch turned a parser throw into a plain-text view.
 *    The user still sees the text (Safeguard 3), but the parse should not have thrown;
 *  - **LOST-NEIGHBOUR** — for every second case the fragment is framed by two sentinel paragraphs,
 *    and both must still be painted, in order. Fragments that legitimately consume the rest of the
 *    document (an unterminated fence, an HTML comment, `<details>`…) are left unframed; see
 *    [swallowsFollowingBlocks].
 *
 * A crash or lost neighbour is minimised (chunk-deletion to a fixed point, time-boxed) before it is
 * reported. Blocks an entry's own catch turned into a fallback are counted as **degraded**: not a
 * failure — that catch IS the graceful degradation — but reported so a new source of them is seen.
 *
 * A case slower than `slowMs` that still finishes is **slow**: counted, listed and dumped as
 * `SLOW-*`, not failed. Robolectric's text layout is not a device's, so a slow case here is a lead
 * to measure on hardware, not a verdict; only a case past `hangMs` fails the run.
 */
class FuzzCampaign(
    private val seed: Long,
    private val count: Int,
    private val slowMs: Long,
    private val hangMs: Long,
    private val findingsDir: File = File(System.getProperty("pilcrow.fuzz.findingsDir") ?: "build/fuzz-findings"),
) {

    class Finding(val kind: String, val case: FuzzCase, val input: String, val minimal: String, val detail: String)

    /** Running totals of a campaign, besides its findings. */
    class Stats {
        var framed = 0
        var slowestMs = 0L
        var slowestCase = -1
        val slow = mutableListOf<Int>()
        val degraded = sortedMapOf<String, Int>()
    }

    class Report(val seed: Long, val count: Int, val elapsedMs: Long, val stats: Stats, val findings: List<Finding>) {
        fun summary(): String = buildString {
            append("fuzz seed=$seed cases=$count framed=${stats.framed} time=${elapsedMs}ms ")
            append("slowest=${stats.slowestMs}ms (case ${stats.slowestCase}) findings=${findings.size} ")
            append("slow=${stats.slow.size} ${stats.slow.take(MAX_REPORTED)} ")
            val degraded = stats.degraded
            append("degraded=${degraded.values.sum()} ${degraded.entries.joinToString { "${it.key}=${it.value}" }}")
        }

        fun assertClean() {
            println(summary())
            if (findings.isEmpty()) return
            fail(
                summary() + "\n\n" + findings.take(MAX_REPORTED).joinToString("\n\n") {
                    "${it.kind} seed=${it.case.seed} case=${it.case.case} family=${it.case.family}\n" +
                        "  minimal input: \"${escape(it.minimal).take(MAX_SHOWN)}\"\n" +
                        "  ${it.detail.lines().take(STACK_LINES).joinToString("\n  ")}"
                },
            )
        }
    }

    /** The case (or minimising candidate) on the test thread, as one object so the watchdog never reads a torn set. */
    private class Running(val case: Int, val startNanos: Long, val input: String)

    @Volatile private var running: Running? = null

    fun run(activity: Activity): Report {
        // A formula build gets half the case budget, so a formula that never finishes is reported as a
        // FormulaHang before the watchdog ends the run.
        val harness = ReaderFuzzHarness(activity, hangMs / 2)
        // Warm-up outside the clock: class loading, fonts and the math engine's first formula.
        val warmUp = MarkdownFuzzGenerator.CORPUS.joinToString("\n")
        haltIfStuck(maxOf(hangMs, WARM_UP_LIMIT_MS), "warm-up") {
            harness.render(warmUp, "a", ReaderFuzzHarness.Mode(reader = 0, plain = false))
            harness.render(warmUp, "a", ReaderFuzzHarness.Mode(reader = 1, plain = false))
        }

        val findings = mutableListOf<Finding>()
        val stats = Stats()
        val watchdog = startWatchdog(Thread.currentThread())
        val started = System.currentTimeMillis()
        try {
            for (i in 0 until count) runCase(harness, i, stats)?.let { findings += it }
            // After the generated cases, so their indices and the seed's reproducibility do not move.
            // Always Markdown mode, reader 0: the guard under test is in the Markdown parse.
            val markdownMode = ReaderFuzzHarness.Mode(reader = 0, plain = false)
            PINNED.forEachIndexed { k, markdown ->
                val i = PINNED_BASE + k
                val pinned = FuzzCase(seed, i, MarkdownFuzzGenerator.Family.LATEX, markdown, "")
                runCase(harness, i, stats, pinned, markdownMode)?.let { findings += it }
            }
        } finally {
            watchdog.interrupt()
        }
        return Report(seed, count, System.currentTimeMillis() - started, stats, findings)
    }

    private fun runCase(
        harness: ReaderFuzzHarness,
        i: Int,
        stats: Stats,
        case: FuzzCase = MarkdownFuzzGenerator.generate(seed, i),
        mode: ReaderFuzzHarness.Mode =
            ReaderFuzzHarness.Mode(reader = (i / 2) % 2, plain = i % PLAIN_EVERY == PLAIN_EVERY - 1),
    ): Finding? {
        val frame = i % FRAME_EVERY == 0 && !swallowsFollowingBlocks(case.markdown)
        if (frame) stats.framed++
        val input = framedIf(frame, case.markdown)
        ShadowLog.reset()
        val startNanos = System.nanoTime()
        running = Running(i, startNanos, input)
        val outcome = attempt(harness, case.markdown, case.query, mode, frame)
        running = null
        val took = (System.nanoTime() - startNanos) / NANOS_PER_MS
        if (took > stats.slowestMs) {
            stats.slowestMs = took
            stats.slowestCase = i
        }
        countDegraded(stats.degraded)
        if (took in (slowMs + 1)..hangMs) {
            stats.slow += i
            dump("SLOW", i, input, "took ${took}ms")
        }
        return when {
            took > hangMs -> {
                // The watchdog ends the run at the budget, so this is only a case that returned just past it.
                dump("HANG", i, input, "took ${took}ms")
                Finding("HANG", case, input, input, "took ${took}ms")
            }
            outcome == null -> null
            outcome.first.startsWith("HANG") -> {
                // Not minimised: every retry would strand another spinning thread.
                dump("HANG", i, input, outcome.second)
                Finding("HANG", case, input, input, outcome.second)
            }
            else -> {
                // Written before it is minimised: a candidate can hang or kill the JVM, and the finding
                // must already be on disk when it does. The dump below overwrites it with the minimal one.
                dump(outcome.first, i, input, outcome.second)
                // Only the fragment shrinks: the frame is re-applied to every candidate, so a
                // candidate can never "reproduce" a lost sentinel by deleting the sentinel itself.
                val minimal = framedIf(
                    frame,
                    minimize(case.markdown) { candidate ->
                        // Deleting the text that closes a block must not turn a real lost neighbour into a
                        // block that legitimately runs to the end of the document.
                        if (frame && outcome.first.startsWith("LOST-NEIGHBOUR") && swallowsFollowingBlocks(candidate)) {
                            return@minimize false
                        }
                        // Each candidate is watched like the case itself: one can hang where the case did not.
                        running = Running(i, System.nanoTime(), framedIf(frame, candidate))
                        try {
                            attempt(harness, candidate, case.query, mode, frame)?.first == outcome.first
                        } finally {
                            running = null
                        }
                    },
                )
                dump(outcome.first, i, minimal, "${outcome.second}\n\noriginal input:\n\"${escape(input)}\"")
                Finding(outcome.first, case, input, minimal, outcome.second)
            }
        }
    }

    private fun startWatchdog(testThread: Thread): Thread = Thread {
        while (!Thread.currentThread().isInterrupted) {
            val r = running
            if (r != null && (System.nanoTime() - r.startNanos) / NANOS_PER_MS > hangMs) {
                val case = r.case
                val stack = testThread.stackTrace.joinToString("\n") { "    at $it" }
                dump("HANG", case, r.input, "no return after ${hangMs}ms; test thread:\n$stack")
                // The case cannot be interrupted and the run has failed: end it now, with the reason on
                // the console, rather than hold the gate until Gradle's own timeout.
                System.err.println("FUZZ HANG seed=$seed case=$case: no return after ${hangMs}ms")
                System.err.println("input: \"${escape(r.input).take(MAX_SHOWN)}\"\ntest thread:\n$stack")
                System.err.flush()
                Runtime.getRuntime().halt(HANG_EXIT_CODE)
            }
            try {
                Thread.sleep(WATCHDOG_TICK_MS)
            } catch (_: InterruptedException) {
                return@Thread
            }
        }
    }.apply {
        isDaemon = true
        start()
    }

    /** Null when the case is clean; otherwise (kind + signature, detail). */
    private fun attempt(
        harness: ReaderFuzzHarness,
        fragment: String,
        query: String,
        mode: ReaderFuzzHarness.Mode,
        framed: Boolean,
    ): Pair<String, String>? {
        val painted = try {
            harness.render(framedIf(framed, fragment), query, mode)
        } catch (t: Throwable) {
            return failure(t)
        }
        if (harness.lastPlainReason == PlainReason.UNRENDERABLE) {
            return "UNRENDERABLE" to "the Markdown parse threw; the reader fell back to plain text"
        }
        val a = painted.indexOf(SENTINEL_A)
        val b = painted.lastIndexOf(SENTINEL_B)
        // Nothing can hide the paragraph BEFORE a fragment, so that one is checked on every case; the
        // one after is checked only when the fragment cannot legitimately swallow it.
        val lost = a < 0 || (framed && (b < 0 || b < a))
        return if (lost) {
            "LOST-NEIGHBOUR a=${a >= 0} b=${b >= 0}" to
                "sentinels a@$a b@$b; painted text: \"${escape(painted).take(MAX_SHOWN)}\""
        } else {
            null
        }
    }

    private fun failure(t: Throwable): Pair<String, String> = when (t) {
        is ReaderFuzzHarness.FormulaHang -> "HANG formula" to t.stackTraceToString()
        else -> "CRASH ${t.javaClass.name} @ ${t.stackTrace.firstOrNull() ?: "?"}" to t.stackTraceToString()
    }

    private fun framedIf(frame: Boolean, fragment: String) =
        if (frame) "$SENTINEL_A\n\n$fragment\n\n$SENTINEL_B\n" else "$SENTINEL_A\n\n$fragment"

    private fun countDegraded(into: MutableMap<String, Int>) {
        ShadowLog.getLogs().filter { it.throwable != null }.forEach {
            val key = "${it.tag}:${it.throwable.javaClass.simpleName}"
            into[key] = (into[key] ?: 0) + 1
        }
    }

    /** Chunk deletion to a fixed point: drop any span whose removal keeps the same failure. */
    private fun minimize(input: String, stillFails: (String) -> Boolean): String {
        var current = input
        var chunk = maxOf(1, current.length / 2)
        val deadline = System.currentTimeMillis() + MINIMIZE_BUDGET_MS
        while (System.currentTimeMillis() < deadline) {
            var i = 0
            var shrank = false
            while (i < current.length && System.currentTimeMillis() < deadline) {
                val candidate = current.removeRange(i, minOf(current.length, i + chunk))
                if (stillFails(candidate)) {
                    current = candidate
                    shrank = true
                } else {
                    i += chunk
                }
            }
            if (!shrank) {
                if (chunk == 1) break
                chunk = maxOf(1, chunk / 2)
            }
        }
        return current
    }

    private fun dump(kind: String, case: Int, input: String, detail: String) {
        runCatching {
            findingsDir.mkdirs()
            val base = "${kind.substringBefore(' ')}-seed$seed-case$case"
            File(findingsDir, "$base.md").writeText(input)
            val header = "$kind seed=$seed case=$case"
            File(findingsDir, "$base.txt").writeText("$header\n\"${escape(input)}\"\n\n$detail\n")
        }
    }

    companion object {
        const val SENTINEL_A = "Qsentinelalpha paragraph before"
        const val SENTINEL_B = "Qsentinelomega paragraph after"
        private const val FRAME_EVERY = 2
        const val HANG_EXIT_CODE = 3
        private const val WARM_UP_LIMIT_MS = 60_000L
        private const val PLAIN_EVERY = 8
        private const val WATCHDOG_TICK_MS = 100L
        private const val MINIMIZE_BUDGET_MS = 30_000L
        private const val NANOS_PER_MS = 1_000_000L

        /** Pinned cases are numbered from here, so they never share a generated case's number (or its dump). */
        private const val PINNED_BASE = 1_000_000_000
        private const val MAX_REPORTED = 10
        private const val MAX_SHOWN = 400
        private const val STACK_LINES = 8

        /**
         * Inputs the fixed seed never produces but a guard exists for, run after the generated cases
         * so that removing the guard fails the slice itself, not only a named regression test.
         * Recursive user macros (M-350, guarded by `MacroExpansionLimit`, NEW-10): directly, through an
         * argument (no cycle in the definition), and in display math. Pinned cases are numbered from
         * 1,000,000,000 (and always run in Markdown mode), so they never share a generated case's number.
         */
        private val PINNED = listOf(
            "\$\\newcommand{\\a}{\\a}\\a\$",
            "\$\\newcommand{\\p}[1]{#1#1}\\p\\p\$",
            "\$\$\\newcommand{\\b}{\\b\\b}\\b\$\$",
        )

        private val OPENS_TO_END_OF_DOCUMENT = listOf(
            Regex("<!--|<\\?|<!\\[|<![A-Za-z]"), // HTML blocks 2–5 end only at their own terminator
            Regex("<(script|pre|style|textarea)", RegexOption.IGNORE_CASE), // HTML block 1
            Regex("(^|[\\n\\r])[ \\t>*+\\-0-9.)]*\\$\\$"), // a `$$` block runs to its closing `$$`
        )

        /** A `<details>` opening tag (group 1 empty) or closing tag (group 1 is the slash). */
        private val DETAILS_TAG = Regex("<(/?)details(?:[\\s>])", RegexOption.IGNORE_CASE)

        /** A fence line: container markers, then a run of three or more backticks or tildes. */
        private val FENCE = Regex("^[ \\t>*+\\-0-9.)]*(`{3,}|~{3,})(.*)$")

        /**
         * True when the fragment can legitimately consume the paragraphs after it, per CommonMark
         * (an unterminated fence, HTML blocks 1–5, a `$$` block) or by design (an unclosed
         * `<details>` hides the rest of the document). Such a fragment gets no paragraph after it: a
         * missing one there would be correct behaviour. A fence or section that is closed does not
         * count, so the paragraph after it is still checked.
         */
        fun swallowsFollowingBlocks(fragment: String): Boolean =
            OPENS_TO_END_OF_DOCUMENT.any { it.containsMatchIn(fragment) } ||
                leavesDetailsOpen(fragment) ||
                leavesFenceOpen(fragment)

        /** In order: a closing tag closes only a section already open, so `</details><details>` is open. */
        private fun leavesDetailsOpen(fragment: String): Boolean {
            var open = 0
            for (tag in DETAILS_TAG.findAll(fragment)) {
                if (tag.groupValues[1].isEmpty()) {
                    open++
                } else if (open > 0) {
                    open--
                }
            }
            return open > 0
        }

        /** CommonMark's closing rule: the same character, at least as long, and nothing after it. */
        private fun leavesFenceOpen(fragment: String): Boolean {
            var open: String? = null
            for (line in fragment.lines()) {
                val m = FENCE.find(line) ?: continue
                val run = m.groupValues[1]
                val rest = m.groupValues[2]
                val current = open
                if (current == null) {
                    // A backtick fence's info string may not contain a backtick.
                    if (run[0] == '~' || '`' !in rest) open = run
                } else if (run[0] == current[0] && run.length >= current.length && rest.isBlank()) {
                    open = null
                }
            }
            return open != null
        }

        /**
         * Runs [block] on this thread and ends the JVM if it has not returned after [limitMs]. For a
         * test that renders one input on the test thread: a formula parse on the bind path (M-260)
         * that never returns cannot be interrupted, and JUnit's own timeout does not end it here.
         */
        fun <T> haltIfStuck(limitMs: Long, label: String, block: () -> T): T {
            val caller = Thread.currentThread()
            val done = AtomicBoolean(false)
            val guard = Thread {
                try {
                    Thread.sleep(limitMs)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                // The block returned just as the sleep ended: not a hang.
                if (done.get()) return@Thread
                System.err.println("FUZZ HANG $label: no return after ${limitMs}ms; test thread:")
                caller.stackTrace.forEach { System.err.println("    at $it") }
                System.err.flush()
                Runtime.getRuntime().halt(HANG_EXIT_CODE)
            }.apply {
                isDaemon = true
                start()
            }
            try {
                return block()
            } finally {
                done.set(true)
                guard.interrupt()
            }
        }

        /** Kotlin-literal escaping, so a reported input can be pasted straight into a test. */
        fun escape(s: String): String = buildString {
            for (c in s) {
                when {
                    c == '\\' -> append("\\\\")
                    c == '"' -> append("\\\"")
                    c == '$' -> append("\\$")
                    c == '\n' -> append("\\n")
                    c == '\r' -> append("\\r")
                    c == '\t' -> append("\\t")
                    c.code in PRINTABLE_ASCII -> append(c)
                    else -> append("\\u").append(c.code.toString(HEX).padStart(4, '0').uppercase())
                }
            }
        }

        private val PRINTABLE_ASCII = 0x20..0x7E
        private const val HEX = 16
    }
}
