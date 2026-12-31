// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.StatsAnswer
import com.pilcrowmd.viewmodel.OpenFileChangeCheck.BeforeSave
import com.pilcrowmd.viewmodel.OpenFileChangeCheck.Event
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A179: the check's two gaps a Save could fall into. One query just before an in-place Save
 * ([OpenFileChangeCheck.changedBeforeSave]), with a limit, and a first query that got no answer is
 * asked again instead of ending the check. On virtual time, with a provider the test can hold, as
 * [OpenFileChangeCheckTest].
 */
@RunWith(RobolectricTestRunner::class)
class OpenFileChangeCheckBeforeSaveTest {

    private val uri = Uri.parse("content://p/tree/f/document/n")
    private val other = Uri.parse("content://p/tree/f/document/other")

    @Volatile private var current: DocumentStats? = DocumentStats(1_000L, 4L)

    @Volatile private var offline = false
    private var asked = 0

    /** The next query parks here, and reads [current] only once released. */
    private var gate: CompletableDeferred<Unit>? = null

    private val check = OpenFileChangeCheck(
        answer = {
            asked++
            gate?.also { gate = null }?.await()
            val now = current
            when {
                offline -> StatsAnswer.Unknown
                now == null -> StatsAnswer.Gone
                else -> StatsAnswer.Known(now)
            }
        },
        intervalMs = STEP_MS,
    )

    private fun TestScope.steps(n: Int) {
        testScheduler.advanceTimeBy(STEP_MS * n)
        runCurrent()
    }

    // ── one query before a Save ────────────────────────────────────────────────────────────────

    @Test
    fun `a change made between two steps is seen by the query before a Save`() = runTest {
        val watch = async { check.watch(uri) }
        steps(3)
        current = DocumentStats(2_000L, 30L) // another app wrote the file; the next step is 100 ms away
        val askedBefore = asked

        assertEquals(BeforeSave.CHANGED, check.changedBeforeSave(uri, this, LIMIT_MS))

        assertEquals("one query, at once", askedBefore + 1, asked)
        assertFalse("the watch itself has not asked yet", watch.isCompleted)
        watch.cancel()
    }

    @Test
    fun `a file that has not moved lets the Save go on`() = runTest {
        val watch = async { check.watch(uri) }
        steps(3)

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        watch.cancel()
    }

    @Test
    fun `back from the background a Save that comes before the answer still sees the change`() = runTest {
        val first = async { check.watch(uri) }
        steps(3)
        first.cancel() // the app went to the background
        current = DocumentStats(2_000L, 30L) // changed while away
        val held = CompletableDeferred<Unit>().also { gate = it }
        val resumed = async { check.watch(uri, resume = true) }
        runCurrent() // the query on the way back is waiting on the provider
        assertFalse(resumed.isCompleted)

        assertEquals("the Save's own query answers", BeforeSave.CHANGED, check.changedBeforeSave(uri, this, LIMIT_MS))

        held.complete(Unit)
        assertEquals(Event.CHANGED, resumed.await())
    }

    @Test
    fun `a provider that is slow does not hold the Save past the limit`() = runTest {
        val watch = async { check.watch(uri) }
        runCurrent() // the baseline
        current = DocumentStats(2_000L, 30L)
        val held = CompletableDeferred<Unit>().also { gate = it }
        val startedAt = testScheduler.currentTime

        val changed = check.changedBeforeSave(uri, this, LIMIT_MS)

        assertEquals("no answer in time: the Save goes on as before", BeforeSave.WRITE, changed)
        assertEquals("it waited the limit and no longer", LIMIT_MS, testScheduler.currentTime - startedAt)
        held.complete(Unit) // the late answer is read by nobody
        runCurrent()
        watch.cancel()
    }

    @Test
    fun `a provider that is offline lets the Save go on`() = runTest {
        val watch = async { check.watch(uri) }
        runCurrent()
        offline = true

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        watch.cancel()
    }

    @Test
    fun `a file that is not the watched one is not asked about`() = runTest {
        val watch = async { check.watch(uri) }
        runCurrent()
        val askedBefore = asked

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(other, this, LIMIT_MS))

        assertEquals(askedBefore, asked)
        watch.cancel()
    }

    @Test
    fun `the app's own save is not a change to the query before the next Save`() = runTest {
        val watch = async { check.watch(uri) }
        steps(1)
        check.saving(uri) {
            current = DocumentStats(1_000L, 9L) // Drive: the new size at once, its old date
            Result.success(Unit)
        }

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        watch.cancel()
    }

    // ── a first query with no answer ───────────────────────────────────────────────────────────

    @Test
    fun `no answer at the open is asked again each step, and the first answer is the baseline`() = runTest {
        offline = true // slow or offline at the moment the file opens
        val watch = async { check.watch(uri) }
        steps(5)
        assertFalse("the check has not given up", watch.isCompleted)
        assertEquals("the open and one question a step", 6, asked)

        offline = false
        steps(2)
        assertFalse("the values it answers with are the baseline: no change", watch.isCompleted)

        current = DocumentStats(2_000L, 30L)
        assertEquals(Event.CHANGED, watch.await())
    }

    @Test
    fun `a Save before the first answer is not held and not asked about`() = runTest {
        offline = true
        val watch = async { check.watch(uri) }
        steps(2)
        val askedBefore = asked

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        assertEquals("nothing to compare with yet", askedBefore, asked)
        watch.cancel()
    }

    @Test
    fun `a save of the app before the first answer is not a copy of another size`() = runTest {
        offline = true // the provider gives no answer at the open
        val watch = async { check.watch(uri, readSize = 4L) } // the copy read had 4 bytes
        runCurrent()
        check.saving(uri) {
            current = DocumentStats(1_000L, 9L) // our save: the provider now states 9, not the 4 read
            Result.success(Unit)
        }
        offline = false
        steps(1) // the first answer, 9 bytes
        val askedBefore = asked

        steps(5)

        assertFalse("the check goes on, no change was reported", watch.isCompleted)
        assertTrue("and it keeps asking", asked > askedBefore)
        current = DocumentStats(2_000L, 30L) // control: a real change after it is still seen
        steps(1)
        assertEquals(Event.CHANGED, watch.await())
    }

    @Test
    fun `a change seen before a Save is not taken for the settling of the last save`() = runTest {
        val first = async { check.watch(uri) }
        steps(1)
        check.saving(uri) {
            current = DocumentStats(1_000L, 9L)
            Result.success(Unit)
        }
        steps(1) // the check takes the save in: 9 bytes, and waits for the provider's later date
        current = DocumentStats(2_000L, 30L) // another app wrote right after our save
        assertEquals(BeforeSave.CHANGED, check.changedBeforeSave(uri, this, LIMIT_MS))
        first.cancel()

        val second = async { check.watch(uri) } // the banner's Reload starts a new check
        steps(1)
        current = DocumentStats(3_000L, 30L) // the same size again: only the date moves
        steps(2)

        assertTrue("an outside change, not our save settling", second.isCompleted)
        assertEquals(Event.CHANGED, second.await())
    }

    @Test
    fun `the query before a Save right after our own save leaves the watch's values alone`() = runTest {
        val watch = async { check.watch(uri) }
        steps(1)
        check.saving(uri) {
            current = DocumentStats(1_000L, 9L) // the provider states the saved values
            Result.success(Unit)
        }
        val askedBefore = asked

        assertEquals(BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        assertEquals("one query", askedBefore + 1, asked)
        // The watch has not looked since our save. Its first look after it takes the values it
        // finds as that save's, exactly as with no query before it; had the query written the
        // values it saw into the watch, this look would compare with them and report a change.
        current = DocumentStats(2_000L, 30L)
        steps(1)
        assertFalse("the watch meets our save for the first time itself", watch.isCompleted)
        current = DocumentStats(3_000L, 40L)
        steps(1)
        assertEquals(Event.CHANGED, watch.await())
    }

    // ── a file that is gone ────────────────────────────────────────────────────────────────────

    /** The check has said that the file is gone; the caller goes on with it, as the ViewModel does. */
    private suspend fun TestScope.goneAndResumed(): Deferred<Event?> {
        val watch = async { check.watch(uri) }
        steps(1)
        current = null
        steps(2)
        assertEquals(Event.GONE, watch.await())
        return async { check.watch(uri, resume = true) }.also { runCurrent() }
    }

    @Test
    fun `after a file went it is asked about on, and the delete is said once`() = runTest {
        val watch = goneAndResumed()
        val askedBefore = asked
        steps(5)

        assertFalse("still gone says nothing new", watch.isCompleted)
        assertEquals("one question a step", askedBefore + 5, asked)
        assertEquals("a Save goes on, as before", BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        current = DocumentStats(1_000L, 4L) // the first file's own date and size
        assertEquals(BeforeSave.CHANGED, check.changedBeforeSave(uri, this, LIMIT_MS))
        steps(1)
        assertTrue("and the check says a file is there", watch.isCompleted)
        assertEquals(Event.CHANGED, watch.await())
    }

    @Test
    fun `after a file went no clear answer is unsure, until a save of ours has landed`() = runTest {
        val watch = goneAndResumed()
        offline = true
        assertEquals("offline", BeforeSave.UNSURE, check.changedBeforeSave(uri, this, LIMIT_MS))
        offline = false
        current = DocumentStats(null, null)
        assertEquals("an empty row", BeforeSave.UNSURE, check.changedBeforeSave(uri, this, LIMIT_MS))
        val held = CompletableDeferred<Unit>().also { gate = it }
        assertEquals("too slow", BeforeSave.UNSURE, check.changedBeforeSave(uri, this, LIMIT_MS))
        held.complete(Unit)

        check.saving(uri) { Result.success(Unit) } // Overwrite
        offline = true
        assertEquals("the user has answered", BeforeSave.WRITE, check.changedBeforeSave(uri, this, LIMIT_MS))

        offline = false
        current = DocumentStats(2_000L, 9L)
        steps(2)
        assertFalse("what our save wrote is the baseline", watch.isCompleted)
        current = null
        steps(2)
        assertTrue("and a second delete is said again", watch.isCompleted)
        assertEquals(Event.GONE, watch.await())
    }

    @Test
    fun `a file deleted again right after a save of ours is said to be gone again`() = runTest {
        val watch = goneAndResumed()
        check.saving(uri) { Result.success(Unit) } // it was there again, and Overwrite wrote it
        steps(2) // the provider has said gone all along: the check never saw what we wrote

        assertTrue("the second delete is said", watch.isCompleted)
        assertEquals(Event.GONE, watch.await())
        offline = true
        assertEquals("and it is asked about", BeforeSave.UNSURE, check.changedBeforeSave(uri, this, LIMIT_MS))
    }

    @Test
    fun `a save that landed just before the delete does not count as the file being back`() = runTest {
        val watch = async { check.watch(uri) }
        steps(1)
        check.saving(uri) { Result.success(Unit) }
        current = null
        steps(2)
        assertEquals(Event.GONE, watch.await())
        offline = true

        assertEquals(BeforeSave.UNSURE, check.changedBeforeSave(uri, this, LIMIT_MS))
    }

    private companion object {
        const val STEP_MS = 100L
        const val LIMIT_MS = 40L
    }
}
