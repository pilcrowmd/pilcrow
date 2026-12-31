// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.export.PdfExporter
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * S8-A168 (F-08): one PDF export at a time. The exporter is one object with one layout, so a second
 * export while the first runs would mix the two. The first export is held inside the exporter, so the
 * second really arrives while it runs.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelExportPdfTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storageScope: CoroutineScope
    private lateinit var vm: MarkdownViewModel

    private val note = Uri.parse("content://test/note.md")
    private val first = Uri.parse("content://test/first.pdf")
    private val second = Uri.parse("content://test/second.pdf")

    private val exported = CopyOnWriteArrayList<Uri>()
    private val exportedMargins = CopyOnWriteArrayList<PdfMargins>()
    private val deleted = CopyOnWriteArrayList<Uri>()
    private val hold = CountDownLatch(1)

    private val texts = ConcurrentHashMap(mapOf(note to "text\n"))
    private val reads = CopyOnWriteArrayList<Uri>()

    private val repo = object : FileRepository {
        override suspend fun readFile(uri: Uri): Result<FileText> {
            reads += uri
            return Result.success(FileText(texts[uri].orEmpty(), isUtf8 = true))
        }
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment!!
        override fun hasPersistedPermission(uri: Uri) = true
        override fun hasPersistedWritePermission(uri: Uri) = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("export.preferences_pb")
        }
        val exporter = mockk<PdfExporter>()
        every { exporter.exportToUri(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            exportedMargins += arg<PdfMargins>(7)
            exported += thirdArg<Uri>()
            check(hold.await(HOLD_S, TimeUnit.SECONDS))
        }
        every { exporter.deleteUnusedFile(any()) } answers { deleted += firstArg<Uri>() }
        val parse = ParseMarkdownHeadingsUseCase()
        vm = MarkdownViewModel(
            repository = repo,
            storage = LocalStorageManager(context, dataStore),
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = exporter,
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
        vm.loadFile(note)
        awaitValue(note, "the note is open") { vm.currentDocument.value?.uri }
        vm.exportPdf(first, systemDark = false)
        awaitValue(listOf(first), "the first export runs") { exported.toList() }
    }

    @After
    fun tearDown() {
        hold.countDown()
        storageScope.cancelAndWait()
    }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(5L)
        }
        assertEquals(message, expected, actual())
    }

    @Test
    fun `a second export while one runs is dropped with its empty file, and the next one runs`() {
        vm.exportPdf(second, systemDark = false)
        awaitValue(listOf(second), "the empty file the picker made goes") { deleted.toList() }
        assertEquals("only the first export ran", listOf(first), exported.toList())

        hold.countDown()
        awaitValue(true, "the first export ends") { vm.exportState.value is ExportState.Success }
        // The export's end and the guard's release are two steps; the release is what is awaited here.
        awaitValue(true, "the next export runs") {
            if (exported.size == 1) vm.exportPdf(second, systemDark = false)
            exported.size == 2
        }
        assertEquals(listOf(first, second), exported.toList())
    }

    /** S8-A171: read from storage at export time, so it needs no visit to Settings in this run of the app. */
    @Test
    fun `an export prints with the stored margins`() {
        assertEquals("nothing chosen: as before", listOf(PdfMargins.NORMAL), exportedMargins.toList())
        hold.countDown()
        awaitValue(true, "the first export ends") { vm.exportState.value is ExportState.Success }
        vm.setPdfMargins(PdfMargins.NARROW)
        awaitValue(PdfMargins.NARROW, "the choice is stored") { vm.pdfMargins.value }
        awaitValue(true, "the next export runs") {
            if (exported.size == 1) vm.exportPdf(second, systemDark = false)
            exported.size == 2
        }
        assertEquals(PdfMargins.NARROW, exportedMargins.last())
    }

    @Test
    fun `a dropped export never deletes a file that holds something`() {
        texts[second] = "an older PDF the user picked to write over"
        vm.exportPdf(second, systemDark = false)
        awaitValue(true, "the file is looked at") { second in reads }
        Thread.sleep(SETTLE_MS)
        assertEquals(emptyList<Uri>(), deleted.toList())
        assertEquals(listOf(first), exported.toList())
    }

    @Test
    fun `picking the running export's own file again leaves it alone`() {
        vm.exportPdf(first, systemDark = false)
        Thread.sleep(SETTLE_MS)
        assertEquals(emptyList<Uri>(), deleted.toList())
        assertEquals(listOf(first), exported.toList())
    }

    private companion object {
        const val HOLD_S = 20L
        const val SETTLE_MS = 200L
    }
}
