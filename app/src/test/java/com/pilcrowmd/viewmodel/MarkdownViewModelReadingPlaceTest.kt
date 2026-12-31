// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.ScrollAnchor
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/**
 * S8-A180 item 1: the reader reports its place on every frame of a scroll; the place reaches the disk
 * once the scroll stops, or at once when the app leaves the screen, another file opens or the same file
 * is read again. The clock is Robolectric's paused one, so nothing here "stops scrolling" by itself.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelReadingPlaceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val a = Uri.parse("content://t/a.md")
    private val b = Uri.parse("content://t/b.md")
    private lateinit var storageScope: CoroutineScope
    private lateinit var real: LocalStorageManager

    /** Every write of a place, in order. */
    private val writes = CopyOnWriteArrayList<Pair<Uri, ScrollAnchor>>()

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val store = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("reading_place.preferences_pb")
        }
        real = LocalStorageManager(context, store)
    }

    @After
    fun tearDown() {
        storageScope.cancelAndWait()
    }

    private inner class RecordingStorage : StorageManager by real {
        override suspend fun saveScrollPosition(uri: Uri, anchor: ScrollAnchor) {
            real.saveScrollPosition(uri, anchor)
            writes += uri to anchor
        }
    }

    private class FakeRepo : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText("# One\n\ntwo\n", isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = true
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private fun vm(): MarkdownViewModel {
        val parse = ParseMarkdownHeadingsUseCase()
        return MarkdownViewModel(
            repository = FakeRepo(),
            storage = RecordingStorage(),
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    private fun MarkdownViewModel.openAndAwait(uri: Uri) {
        loadFile(uri)
        awaitValue(uri, "document loaded") { currentDocument.value?.uri }
        awaitValue(true, "load finished") { fileLoadState.value is FileLoadState.Success }
    }

    /** A scroll of [steps] frames that ends at block [steps], 16 ms a frame: it never pauses long enough to stop. */
    private fun MarkdownViewModel.scroll(steps: Int) {
        for (i in 1..steps) {
            updatePreviewScroll(ScrollAnchor(i, -i))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
    }

    @Test
    fun `a scroll writes its place once, when it stops`() {
        val vm = vm()
        vm.openAndAwait(a)

        vm.scroll(60)
        // Every write a step would have started has had real time to end before the count is read.
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("nothing is written while the scroll goes on", emptyList<Any>(), writes.toList())
        assertEquals("the screen's own place is live", ScrollAnchor(60, -60), vm.previewScroll.value)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(READER_SETTLE_MILLIS))
        awaitValue(listOf(a to ScrollAnchor(60, -60)), "one write, of the last place") { writes.toList() }
    }

    @Test
    fun `going to the background writes the place at once`() {
        val vm = vm()
        vm.openAndAwait(a)
        vm.scroll(5)

        vm.writeReadingPlace()

        awaitValue(listOf(a to ScrollAnchor(5, -5)), "written with no wait") { writes.toList() }
    }

    @Test
    fun `a write begun as the app closes is finished`() {
        val vm = vm()
        val store = ViewModelStore().apply { put("vm", vm) }
        vm.openAndAwait(a)
        vm.scroll(5)

        vm.writeReadingPlace()
        store.clear() // the activity is finished right after it stopped

        awaitValue(listOf(a to ScrollAnchor(5, -5)), "written") { writes.toList() }
    }

    @Test
    fun `opening another file writes the place under the file it belongs to`() {
        val vm = vm()
        vm.openAndAwait(a)
        vm.scroll(5)

        vm.openAndAwait(b)

        assertEquals(listOf(a to ScrollAnchor(5, -5)), writes.toList())
        assertEquals("the new file starts at its own place", ScrollAnchor(), vm.previewScroll.value)
    }

    @Test
    fun `closing the file writes the place`() {
        val vm = vm()
        vm.openAndAwait(a)
        vm.scroll(5)

        vm.closeFile()

        awaitValue(listOf(a to ScrollAnchor(5, -5)), "written on close") { writes.toList() }
    }

    @Test
    fun `the same file read again lands on the live place, not on the one stored before`() {
        val vm = vm()
        vm.openAndAwait(a)
        val first = vm.currentDocument.value!!.id
        vm.scroll(5)

        vm.loadFile(a)
        awaitValue(true, "read again") { vm.currentDocument.value?.id != first }

        assertEquals(ScrollAnchor(5, -5), vm.previewScroll.value)
    }

    @Test
    fun `the newest 200 files keep their place, and reading a file again makes it new`() = runBlocking {
        fun file(i: Int) = Uri.parse("content://t/$i.md")
        for (i in 1..MAX) real.saveScrollPosition(file(i), ScrollAnchor(i, 0))
        real.saveScrollPosition(file(1), ScrollAnchor(500, 0)) // the oldest one is read again

        real.saveScrollPosition(file(MAX + 1), ScrollAnchor(MAX + 1, 0))

        assertEquals("the oldest is dropped", ScrollAnchor(), real.getScrollPosition(file(2)))
        assertEquals("the next one stays", ScrollAnchor(3, 0), real.getScrollPosition(file(3)))
        assertEquals("the one read again stays", ScrollAnchor(500, 0), real.getScrollPosition(file(1)))
        assertEquals("the newest is there", ScrollAnchor(MAX + 1, 0), real.getScrollPosition(file(MAX + 1)))
    }

    private companion object {
        const val MAX = 200
    }
}
