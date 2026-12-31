// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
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
import kotlinx.coroutines.flow.first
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
import java.util.concurrent.CopyOnWriteArrayList

/**
 * GitHub #53: the PDF follows the reader's stored choice. It prints its code in JetBrains Mono whatever the font
 * set, so Book (whose own code font has no ligatures) does not turn them off there. Real DataStore, and the export
 * runs on IO, so the check waits on the exporter being called.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelCodeLigaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("codeligatures_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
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
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private val exporter = mockk<PdfExporter>(relaxed = true)

    private fun vmWith(content: String): MarkdownViewModel {
        val parseHeadings = ParseMarkdownHeadingsUseCase()
        return MarkdownViewModel(
            repository = FakeRepo(content),
            storage = storage,
            parseHeadingsUseCase = parseHeadings,
            searchUseCase = SearchMarkdownUseCase(parseHeadings),
            pdfExporter = exporter,
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(POLL_MS)
        }
        assertEquals(message, expected, actual())
    }

    private val uri = Uri.parse("content://test/code.md")
    private val pdfUri = Uri.parse("content://test/code.pdf")

    /** What the exporter was told about ligatures, one entry per export. */
    private val told = CopyOnWriteArrayList<Boolean>()

    /** Exports a document under [fontSetId] and the stored [stored] choice; waits for the exporter's call. */
    private fun exportWith(fontSetId: String, stored: Boolean): Boolean {
        every { exporter.exportToUri(any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            told += lastArg<Boolean>()
        }
        runBlocking {
            storage.saveFontSetId(fontSetId)
            storage.setCodeLigatures(stored)
        }
        val vm = vmWith("```\na -> b\n```\n")
        vm.loadFile(uri)
        awaitValue(true, "the document is open") { vm.currentDocument.value != null }
        vm.exportPdf(pdfUri, systemDark = false)
        awaitValue(1, "the exporter was called once") { told.size }
        return told.single()
    }

    @Test
    fun `the PDF is drawn with ligatures when the choice is on and the font set has them`() {
        assertEquals(true, exportWith("source", stored = true))
    }

    @Test
    fun `the PDF is drawn without them when the choice is off`() {
        assertEquals(false, exportWith("source", stored = false))
    }

    /** The PDF prints its code in JetBrains Mono whatever the font set, so a Book reader's PDF is as before. */
    @Test
    fun `the PDF keeps its ligatures under a font set whose own code font has none`() {
        assertEquals(true, exportWith("book", stored = true))
    }

    @Test
    fun `the PDF drops them under that font set when the stored choice is off`() {
        assertEquals(false, exportWith("book", stored = false))
    }

    @Test
    fun `the stored choice is kept and exposed as stored, not as the effective value`() {
        runBlocking {
            storage.saveFontSetId("book")
            storage.setCodeLigatures(true)
        }
        val vm = vmWith("x")
        awaitValue(true, "the stored choice") { vm.codeLigatures.value }
        vm.setCodeLigatures(false)
        awaitValue(false, "the choice is stored") { vm.codeLigatures.value }
        runBlocking { assertEquals(false, storage.codeLigatures.first()) }
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 5L
    }
}
