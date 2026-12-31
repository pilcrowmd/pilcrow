// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.CountDocumentStatsUseCase
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.commonmark.node.Node
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Statistics dialog state of the ViewModel (issue #51): nothing opens without a document, the
 * count is of the text as it is now (unsaved edits included) and is the same in Read and Edit mode, a
 * plain `.txt` has no Headings, a slow count shows "Counting…" after 300 ms, and dismissing stops the
 * count and drops its late result.
 *
 * Every wait is on a state the call under test publishes and that differs from the initial one
 * (`statistics` starts null, so "stats != null" is a real barrier; so is the document identity and
 * the mode). The count itself runs on a real thread and the notice on the main looper's clock, so
 * [awaitValue] moves that clock on while it polls.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelStatisticsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope
    private var blocked: BlockedParse? = null

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("statistics_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        // A count still blocked on its latch would hold a Default thread for the rest of the run.
        blocked?.release?.countDown()
        storageScope.cancelAndWait()
    }

    private class FakeRepo(private val readContent: String) : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText(readContent, isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = true
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(emptyList<StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    /** A parse that waits on [release] before it answers, and counts how often it was entered. */
    private class BlockedParse(private val real: (String) -> Node) {
        val release = CountDownLatch(1)
        val entered = AtomicInteger(0)

        @Volatile
        var returned = false
            private set

        fun parse(text: String): Node {
            entered.incrementAndGet()
            release.await(LATCH_TIMEOUT_S, TimeUnit.SECONDS)
            return real(text).also { returned = true }
        }
    }

    private val parseHeadings = ParseMarkdownHeadingsUseCase()
    private val prepareReaderModel = PrepareReaderModelUseCase(parseHeadings::parseTree, parseHeadings)
    private val realCount = CountDocumentStatsUseCase(parseHeadings::parseTree, prepareReaderModel::showsAsPlain)

    private fun vmWith(content: String, countStats: CountDocumentStatsUseCase = realCount) = MarkdownViewModel(
        repository = FakeRepo(content),
        storage = storage,
        parseHeadingsUseCase = parseHeadings,
        searchUseCase = SearchMarkdownUseCase(parseHeadings),
        pdfExporter = mockk(relaxed = true),
        appInfo = object : AppInfo {
            override val versionName = "test"
        },
        prepareReaderModel = prepareReaderModel,
        countStats = countStats,
    )

    /**
     * Polls until [actual] equals [expected], moving the main looper's clock on 10 ms a poll so the
     * 300 ms counting notice can come due, and letting continuations from the count's thread land.
     * It blocks only while the value differs, so [expected] must not be the initial value.
     */
    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            if (actual() == expected) return
            Thread.sleep(POLL_MS)
        }
        assertEquals(message, expected, actual())
    }

    /** Load [uri] and block until the document is open: its identity is null until the load published. */
    private fun MarkdownViewModel.loadAndAwait(uri: Uri) {
        loadFile(uri)
        awaitValue(uri, "document loaded") { currentDocument.value?.uri }
    }

    /** Open the dialog and block until the count has published its numbers. */
    private fun MarkdownViewModel.showAndAwaitStats(): StatisticsDialogState {
        showStatistics()
        awaitValue(true, "the count published") { statistics.value?.stats != null }
        return statistics.value!!
    }

    private val mdUri = Uri.parse("content://test/doc.md")
    private val txtUri = Uri.parse("content://test/notes.txt")
    private val source = "# Title\n\nOne two three.\n"

    @Test
    fun `with no document open the dialog does not open`() {
        val vm = vmWith(source)
        vm.showStatistics()
        // Nothing to wait on for an absence: give a count that wrongly started time to publish.
        repeat(SETTLE_POLLS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            Thread.sleep(POLL_MS)
            assertNull(vm.statistics.value)
        }
    }

    @Test
    fun `the dialog counts the open document and is tied to it`() {
        val vm = vmWith(source)
        vm.loadAndAwait(mdUri)
        val id = vm.currentDocument.value!!.id

        val shown = vm.showAndAwaitStats()

        assertEquals(id, shown.documentId)
        assertEquals(4, shown.stats!!.words)
        assertEquals(1, shown.stats!!.headings)
    }

    @Test
    fun `Read and Edit mode count the same`() {
        val vm = vmWith(source)
        vm.loadAndAwait(mdUri)
        val inRead = vm.showAndAwaitStats().stats
        assertNotNull(inRead)
        vm.dismissStatistics()
        assertNull(vm.statistics.value)

        assertEquals(ViewMode.READER, vm.mode.value)
        vm.setMode(ViewMode.EDITOR)
        awaitValue(ViewMode.EDITOR, "switched to Edit") { vm.mode.value }
        val inEdit = vm.showAndAwaitStats().stats

        assertEquals(inRead, inEdit)
    }

    @Test
    fun `unsaved edits are counted`() {
        val vm = vmWith(source)
        vm.loadAndAwait(mdUri)
        val id = vm.currentDocument.value!!.id
        val edited = "# Title\n\nOne two three four five.\n"

        vm.updateContent(id, edited)
        awaitValue(edited, "the edit reached the document") { vm.currentDocument.value?.content }
        val shown = vm.showAndAwaitStats()

        assertEquals(id, shown.documentId)
        assertEquals(6, shown.stats!!.words)
    }

    @Test
    fun `a txt shown plain is counted as written, with no headings`() {
        val vm = vmWith(source)
        vm.loadAndAwait(txtUri)
        awaitValue(RenderMode.PLAIN, "txt is plain") { vm.renderMode.value }

        val stats = vm.showAndAwaitStats().stats!!

        assertNull(stats.headings)
        // "# Title" is seven characters as written; Read mode would show five.
        assertEquals(21, stats.characters)
        assertEquals(4, stats.words)
    }

    @Test
    fun `a slow count shows the notice after 300 ms, and dismissing drops its late result`() {
        val gate = BlockedParse(parseHeadings::parseTree).also { blocked = it }
        val vm = vmWith(source, CountDocumentStatsUseCase(gate::parse, prepareReaderModel::showsAsPlain))
        vm.loadAndAwait(mdUri)
        val id = vm.currentDocument.value!!.id

        vm.showStatistics()
        assertFalse("no notice before the delay", vm.statistics.value!!.counting)
        awaitValue(1, "the count started") { gate.entered.get() }
        awaitValue(true, "the notice after ${DocumentStatistics.COUNTING_NOTICE_MS} ms") {
            vm.statistics.value?.counting
        }
        assertNull("still counting", vm.statistics.value!!.stats)
        assertEquals(id, vm.statistics.value!!.documentId)

        vm.dismissStatistics()
        assertNull(vm.statistics.value)

        gate.release.countDown()
        awaitValue(true, "the stopped count ran out") { gate.returned }
        repeat(SETTLE_POLLS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            Thread.sleep(POLL_MS)
            assertNull("a stopped count must not reopen the dialog", vm.statistics.value)
        }
        assertEquals("one request, one count", 1, gate.entered.get())
    }

    @Test
    fun `closing the document closes the dialog and stops its count`() {
        val gate = BlockedParse(parseHeadings::parseTree).also { blocked = it }
        val vm = vmWith(source, CountDocumentStatsUseCase(gate::parse, prepareReaderModel::showsAsPlain))
        vm.loadAndAwait(mdUri)
        vm.showStatistics()
        awaitValue(true, "the notice") { vm.statistics.value?.counting }

        vm.closeFile()
        awaitValue(null, "the document closed") { vm.currentDocument.value }
        assertNull("its dialog closed with it", vm.statistics.value)

        gate.release.countDown()
        awaitValue(true, "the stopped count ran out") { gate.returned }
        repeat(SETTLE_POLLS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            Thread.sleep(POLL_MS)
            assertNull("a stopped count must not reopen the dialog", vm.statistics.value)
        }
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 5L
        const val CLOCK_STEP_MS = 10L
        const val SETTLE_POLLS = 60
        const val LATCH_TIMEOUT_S = 10L
    }
}
