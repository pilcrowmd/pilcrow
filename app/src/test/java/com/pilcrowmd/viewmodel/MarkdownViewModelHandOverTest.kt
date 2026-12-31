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
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException

/**
 * **S8-A128**, the post-merge review of S8-A115 (#481): text and files another app hands over.
 *
 * 1. Shared text is unsaved work with no file behind it. An edit and an undo back to it must leave
 *    it unsaved, or Back, the X and an open from another app drop it without asking (Safeguard 1).
 * 2. The hand-over ("Back returns to the other app") belongs to the document only once that document
 *    is actually on screen: not when its publish was refused, its prompt cancelled or its load failed.
 *
 * Fixture and [awaitValue] barrier as in [MarkdownViewModelNewDocumentTest]. Every assertion was
 * watched failing against the code before the fix (S8-A128 report).
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelHandOverTest {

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
            tempFolder.newFile("handover_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        storageScope.cancelAndWait()
    }

    private val mine = Uri.parse("content://test/mine.md")
    private val theirs = Uri.parse("content://test/theirs.md")
    private val broken = Uri.parse("content://test/broken.md")

    /** Reads every file as "# text\n", except [broken], which fails. */
    private class FakeRepo : FileRepository {
        override suspend fun readFile(uri: Uri): Result<FileText> = if (uri.lastPathSegment == "broken.md") {
            Result.failure(IOException("cannot read"))
        } else {
            Result.success(FileText("# text\n", isUtf8 = true))
        }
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

    private fun newVm(): MarkdownViewModel {
        val parseHeadings = ParseMarkdownHeadingsUseCase()
        return MarkdownViewModel(
            repository = FakeRepo(),
            storage = storage,
            parseHeadingsUseCase = parseHeadings,
            searchUseCase = SearchMarkdownUseCase(parseHeadings),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    /** See [MarkdownViewModelRenderModeTest.awaitValue] — same barrier, same caveats. */
    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    /** Type [text] into the open document and wait until the document holds it. */
    private fun MarkdownViewModel.type(text: String) {
        val id = currentDocument.value?.id ?: error("no document open")
        updateContent(id, text)
        awaitValue(text, "the document holds the typed text") { currentDocument.value?.content }
    }

    /** Open [mine] as the user's own file and make it dirty. */
    private fun MarkdownViewModel.ownDirtyNote() {
        loadFile(mine)
        awaitValue(mine, "own note loaded") { currentDocument.value?.uri }
        type("# text\nmy edit\n")
        assertTrue("precondition: own note has unsaved edits", currentDocument.value?.dirty == true)
    }

    // ── 1. Shared text stays unsaved ────────────────────────────────────────────────────────

    @Test
    fun sharedTextStaysUnsavedAfterAnEditAndAnUndo() {
        val vm = newVm()
        vm.newDocumentFromSharedText("shared")
        awaitValue("shared", "shared text opened") { vm.currentDocument.value?.content }
        assertTrue("precondition: shared text opens unsaved", vm.currentDocument.value?.dirty == true)

        vm.type("shared!")
        vm.type("shared") // the undo: back to exactly the shared text

        assertTrue("shared text has no file, so it is still unsaved", vm.currentDocument.value?.dirty == true)
        vm.closeFile()
        assertTrue("the X asks before the text is lost", vm.closeNeedsConfirm.value)
        assertEquals("and the text is still open", "shared", vm.currentDocument.value?.content)
    }

    /** THE CONTROL for the rule above: a blank new document emptied again has nothing to lose. */
    @Test
    fun aBlankNewDocumentTypedIntoAndEmptiedIsClean() {
        val vm = newVm()
        vm.newDocument()
        awaitValue("", "blank document opened") { vm.currentDocument.value?.content }
        vm.type("x")
        assertTrue(vm.currentDocument.value?.dirty == true)
        vm.type("")
        assertFalse("empty again: nothing to lose", vm.currentDocument.value?.dirty == true)
    }

    // ── 2. The hand-over lands with the document ────────────────────────────────────────────

    @Test
    fun sharedTextRefusedOverADirtyNoteDoesNotHandTheNoteOver() {
        val vm = newVm()
        vm.ownDirtyNote()
        vm.newDocumentFromSharedText("shared")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the own note stays open", mine, vm.currentDocument.value?.uri)
        assertFalse("the own note is not the shared text", vm.handedOverText.value)
    }

    @Test
    fun sharedTextThatOpensIsHandedOver() {
        val vm = newVm()
        vm.newDocumentFromSharedText("shared")
        awaitValue(true, "shared text is handed over once it is on screen") { vm.handedOverText.value }
    }

    @Test
    fun aCancelledPendingOpenDoesNotHandOverTheFile() {
        val vm = newVm()
        vm.ownDirtyNote()
        vm.openFromIntent(theirs)
        assertEquals("precondition: the prompt is up", theirs, vm.pendingOpenUri.value)
        assertNull("not handed over while it waits for the prompt", vm.handedOverUri.value)
        vm.cancelPendingOpen()
        assertNull("nor after the prompt is cancelled", vm.handedOverUri.value)
    }

    @Test
    fun aDiscardedPendingOpenHandsOverTheFileOnceLoaded() {
        val vm = newVm()
        vm.ownDirtyNote()
        vm.openFromIntent(theirs)
        vm.discardAndOpenPending()
        awaitValue(theirs, "their file loaded") { vm.currentDocument.value?.uri }
        assertEquals(theirs, vm.handedOverUri.value)
    }

    @Test
    fun aSavedPendingOpenHandsOverTheFileOnceLoaded() {
        val vm = newVm()
        vm.ownDirtyNote()
        vm.openFromIntent(theirs)
        vm.saveAndOpenPending()
        awaitValue(theirs, "their file loaded after the save") { vm.currentDocument.value?.uri }
        assertEquals(theirs, vm.handedOverUri.value)
    }

    @Test
    fun theFileAlreadyOpenIsHandedOverAtOnce() {
        val vm = newVm()
        vm.loadFile(theirs)
        awaitValue(theirs, "opened from inside the app") { vm.currentDocument.value?.uri }
        assertNull("precondition: our own open is not a hand-over", vm.handedOverUri.value)
        vm.openFromIntent(theirs)
        assertEquals(theirs, vm.handedOverUri.value)
    }

    @Test
    fun aFailedLoadDoesNotHandOverTheFile() {
        val vm = newVm()
        vm.loadFile(mine)
        awaitValue(mine, "own note loaded") { vm.currentDocument.value?.uri }
        vm.openFromIntent(broken)
        awaitValue(true, "the load failed") { vm.fileLoadState.value is FileLoadState.Error }
        assertNull("the failed file is not handed over", vm.handedOverUri.value)
    }

    @Test
    fun aFileThatLoadsIsHandedOver() {
        val vm = newVm()
        vm.openFromIntent(theirs)
        awaitValue(theirs, "their file loaded") { vm.currentDocument.value?.uri }
        assertEquals(theirs, vm.handedOverUri.value)
    }
}
