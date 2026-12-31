// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.testing

import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import okio.BufferedSink
import okio.BufferedSource
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** S8-A202: a settings write still running when a test ends is over before the test's folder goes. */
@RunWith(RobolectricTestRunner::class)
class CancelAndWaitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val storageScope = CoroutineScope(Dispatchers.IO + Job())
    private val files = SlowMove()

    /** The store opens its file, and so starts on a change, only once this is open. */
    private val mayStart = CountDownLatch(1)
    private val store: DataStore<String> = DataStoreFactory.create(
        storage = OkioStorage(files, Text) {
            mayStart.await()
            tempFolder.root.resolve("settings").toOkioPath()
        },
        scope = storageScope,
    )

    @Test
    fun aWriteMovingItsFileIntoPlaceEndsBeforeTheFolderGoes() {
        mayStart.countDown()
        CoroutineScope(Dispatchers.IO).launch { store.updateData { "new" } }
        assertTrue("precondition: the write is moving its file", files.moving.await(5, TimeUnit.SECONDS))

        storageScope.cancelAndWait()

        assertEquals("the move ended, and found its folder", listOf("moved"), files.outcomes)
    }

    @Test
    fun aChangeWaitingForTheMainThreadDoesNotHoldTheEnd() {
        val main = shadowOf(Looper.getMainLooper())
        CoroutineScope(Dispatchers.Main).launch { store.updateData { "new" } }
        main.idle()
        mayStart.countDown() // only now, or idle() could already have run the change
        val deadline = System.currentTimeMillis() + 5_000L
        while (main.isIdle && System.currentTimeMillis() < deadline) Thread.sleep(5L)
        assertTrue("precondition: the change waits in the main queue", !main.isIdle)

        storageScope.cancelAndWait()

        assertTrue(storageScope.coroutineContext.job.isCompleted)
    }

    /** Moves a file slowly, and keeps how each move ended. */
    private class SlowMove : ForwardingFileSystem(SYSTEM) {
        val moving = CountDownLatch(1)
        val outcomes: MutableList<String> = CopyOnWriteArrayList()

        override fun atomicMove(source: Path, target: Path) {
            moving.countDown()
            Thread.sleep(300L)
            outcomes += runCatching { super.atomicMove(source, target) }.fold({ "moved" }, { it.toString() })
        }
    }

    private object Text : OkioSerializer<String> {
        override val defaultValue = ""
        override suspend fun readFrom(source: BufferedSource): String = source.readUtf8()
        override suspend fun writeTo(t: String, sink: BufferedSink) {
            sink.writeUtf8(t)
        }
    }
}
