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
import kotlinx.coroutines.CompletableDeferred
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
import java.util.concurrent.ConcurrentHashMap

/**
 * **S8-A176 item 1 (F-17).** Text shared from another app while the open note has unsaved edits
 * used to be refused by the slot and dropped without a word: the Activity had already consumed the
 * intent. It now waits behind the same Save / Discard prompt as a file another app opens.
 *
 * Fixture and [awaitValue] barrier as in [MarkdownViewModelHandOverTest]. Each test waits on the
 * state the call publishes (the pending text, the document on screen), never on an initial value.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelSharedTextPromptTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope
    private val repo = FakeRepo()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("shared_text_prompt_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        storageScope.cancelAndWait()
    }

    private val mine = Uri.parse("content://test/mine.md")
    private val theirs = Uri.parse("content://test/theirs.md")
    private val saveAsTarget = Uri.parse("content://test/named.md")

    /** Reads every file as "# text\n"; records each save; fails saves while [failSaves] is set. */
    private class FakeRepo : FileRepository {
        val saved = ConcurrentHashMap<Uri, String>()

        @Volatile var failSaves = false

        /** While set, every save waits for it: a write that is still in flight. */
        @Volatile var saveGate: CompletableDeferred<Unit>? = null

        override suspend fun readFile(uri: Uri): Result<FileText> = Result.success(FileText("# text\n", isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> {
            saveGate?.await()
            return if (failSaves) {
                Result.failure(IOException("disk full"))
            } else {
                saved[uri] = content
                Result.success(Unit)
            }
        }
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
            repository = repo,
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

    /** Idle long enough for work that must NOT happen to have had every chance to happen. */
    private fun settle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
    }

    private fun MarkdownViewModel.type(text: String) {
        val id = currentDocument.value?.id ?: error("no document open")
        updateContent(id, text)
        awaitValue(text, "the document holds the typed text") { currentDocument.value?.content }
    }

    /** Open [mine] as the user's own file, make it dirty, then share "shared" onto it. */
    private fun MarkdownViewModel.shareOntoDirtyNote(): MarkdownViewModel {
        loadFile(mine)
        awaitValue(mine, "own note loaded") { currentDocument.value?.uri }
        type(MY_EDIT)
        assertTrue("precondition: own note has unsaved edits", currentDocument.value?.dirty == true)
        newDocumentFromSharedText("shared")
        awaitValue("shared", "the shared text waits behind the prompt") { pendingSharedText.value }
        return this
    }

    @Test
    fun sharedTextOverUnsavedEditsAsksAndKeepsTheNote() {
        val vm = newVm().shareOntoDirtyNote()
        assertEquals("the own note stays open", mine, vm.currentDocument.value?.uri)
        assertEquals("with its edits", MY_EDIT, vm.currentDocument.value?.content)
        assertNull("no file is pending, the text is", vm.pendingOpenUri.value)
    }

    @Test
    fun saveWritesTheNoteThenOpensTheSharedText() {
        val vm = newVm().shareOntoDirtyNote()
        vm.saveAndOpenPending()
        awaitValue("shared", "the shared text opens as a new note") { vm.currentDocument.value?.content }
        assertEquals("the own note was saved first", MY_EDIT, repo.saved[mine])
        assertNull("the new note has no file yet", vm.currentDocument.value?.uri)
        assertTrue("and is unsaved", vm.currentDocument.value?.dirty == true)
        assertTrue("Back returns to the app that shared it", vm.handedOverText.value)
        assertNull("the prompt is answered", vm.pendingSharedText.value)
    }

    @Test
    fun aFailedSaveKeepsBothTexts() {
        val vm = newVm().shareOntoDirtyNote()
        repo.failSaves = true
        vm.saveAndOpenPending()
        awaitValue(true, "the save failed and said so") { vm.fileLoadState.value is FileLoadState.SaveError }
        settle()
        assertEquals("the own note stays open", mine, vm.currentDocument.value?.uri)
        assertEquals("with its edits", MY_EDIT, vm.currentDocument.value?.content)
        assertTrue("still unsaved", vm.currentDocument.value?.dirty == true)
        assertEquals("the shared text still waits", "shared", vm.pendingSharedText.value)
    }

    @Test
    fun discardOpensTheSharedText() {
        val vm = newVm().shareOntoDirtyNote()
        vm.discardAndOpenPending()
        awaitValue("shared", "the shared text opens") { vm.currentDocument.value?.content }
        assertNull("over the discarded note", vm.currentDocument.value?.uri)
        assertTrue(vm.handedOverText.value)
        assertNull(vm.pendingSharedText.value)
        assertNull("nothing was written", repo.saved[mine])
    }

    @Test
    fun cancelKeepsTheNoteAsItIs() {
        val vm = newVm().shareOntoDirtyNote()
        vm.cancelPendingOpen()
        settle()
        assertNull("the prompt is gone", vm.pendingSharedText.value)
        assertEquals("the own note stays open", mine, vm.currentDocument.value?.uri)
        assertEquals("with its edits", MY_EDIT, vm.currentDocument.value?.content)
        assertTrue("still unsaved", vm.currentDocument.value?.dirty == true)
        assertFalse(vm.handedOverText.value)
        assertNull("nothing was written", repo.saved[mine])
    }

    /** The View sends a never-saved note to Save-As first; the second Save then opens the text. */
    @Test
    fun aNeverSavedNoteGoesThroughSaveAsFirst() {
        val vm = newVm()
        vm.newDocument()
        awaitValue("", "blank note opened") { vm.currentDocument.value?.content }
        vm.type(MY_EDIT)
        vm.newDocumentFromSharedText("shared")
        awaitValue("shared", "the shared text waits behind the prompt") { vm.pendingSharedText.value }

        vm.saveAndOpenPending() // reaching here anyway must not replace the unsaved note
        settle()
        assertEquals("an unsaved note is never replaced by Save", MY_EDIT, vm.currentDocument.value?.content)

        vm.saveActiveDocumentAs(saveAsTarget)
        awaitValue(saveAsTarget, "Save-As gave the note its file") { vm.currentDocument.value?.uri }
        // The user's second tap comes after Save-As has finished writing, not while it holds the write.
        awaitValue(false, "Save-As finished") { vm.writeInFlight.value }
        assertFalse("the named note is saved", vm.currentDocument.value?.dirty == true)
        assertEquals("the shared text still waits", "shared", vm.pendingSharedText.value)
        vm.saveAndOpenPending()
        awaitValue("shared", "then the shared text opens") { vm.currentDocument.value?.content }
        assertEquals(MY_EDIT, repo.saved[saveAsTarget])
    }

    /** A second share while the question is open is added to the first, not put in its place. */
    @Test
    fun aSecondShareWhileAskingIsKeptWithTheFirst() {
        val vm = newVm().shareOntoDirtyNote()
        vm.newDocumentFromSharedText("second")
        awaitValue("shared\n\nsecond", "both shared texts wait") { vm.pendingSharedText.value }
        vm.discardAndOpenPending()
        awaitValue("shared\n\nsecond", "both open in one new note") { vm.currentDocument.value?.content }
    }

    /** A share that arrives while Save is still writing the note is opened with the first, not dropped. */
    @Test
    fun aShareDuringTheSaveIsNotDropped() {
        val vm = newVm().shareOntoDirtyNote()
        val gate = CompletableDeferred<Unit>()
        repo.saveGate = gate
        vm.saveAndOpenPending()
        awaitValue(true, "the save is writing") { vm.writeInFlight.value }
        vm.newDocumentFromSharedText("second")
        awaitValue("shared\n\nsecond", "the second share waits with the first") { vm.pendingSharedText.value }
        gate.complete(Unit)
        awaitValue("shared\n\nsecond", "both open once the note is saved") { vm.currentDocument.value?.content }
        assertNull(vm.pendingSharedText.value)
    }

    /** A file another app opens while the text waits: both wait; the text is answered first, then the file. */
    @Test
    fun aFileOpenedWhileTheTextWaitsWaitsBehindIt() {
        val vm = newVm().shareOntoDirtyNote()
        vm.openFromIntent(theirs)
        settle()
        assertEquals("the shared text still waits", "shared", vm.pendingSharedText.value)
        assertEquals("and so does the file", theirs, vm.pendingOpenUri.value)
        assertEquals("the own note stays open", mine, vm.currentDocument.value?.uri)

        vm.discardAndOpenPending()
        awaitValue("shared", "Discard opens the text first") { vm.currentDocument.value?.content }
        assertEquals("the prompt then asks for the file", theirs, vm.pendingOpenUri.value)
        vm.discardAndOpenPending()
        awaitValue(theirs, "a second Discard opens the file") { vm.currentDocument.value?.uri }
    }

    /** Text shared while a file waits for the prompt: both wait, and Save opens the text first. */
    @Test
    fun sharedTextOverAWaitingFileKeepsTheFileWaiting() {
        val vm = newVm()
        vm.loadFile(mine)
        awaitValue(mine, "own note loaded") { vm.currentDocument.value?.uri }
        vm.type(MY_EDIT)
        vm.openFromIntent(theirs)
        assertEquals("precondition: the file waits", theirs, vm.pendingOpenUri.value)
        vm.newDocumentFromSharedText("shared")
        awaitValue("shared", "the text waits") { vm.pendingSharedText.value }
        assertEquals("beside the file", theirs, vm.pendingOpenUri.value)

        vm.saveAndOpenPending()
        awaitValue("shared", "Save opens the text first") { vm.currentDocument.value?.content }
        assertEquals("the own note was saved", MY_EDIT, repo.saved[mine])
        assertEquals("the file still waits", theirs, vm.pendingOpenUri.value)
    }

    /** Cancel answers the whole question: the note stays, nothing waits. */
    @Test
    fun cancelWithAFileAndTextWaitingKeepsTheNote() {
        val vm = newVm().shareOntoDirtyNote()
        vm.openFromIntent(theirs)
        vm.cancelPendingOpen()
        settle()
        assertNull(vm.pendingSharedText.value)
        assertNull(vm.pendingOpenUri.value)
        assertEquals(MY_EDIT, vm.currentDocument.value?.content)
    }

    /**
     * S8-A176 review: after Save As the note is clean, but the question is still open (the second Save
     * opens the text). A share arriving then must wait with the first, not open behind the dialog.
     */
    @Test
    fun aShareAfterSaveAsWhileTheQuestionIsOpenWaits() {
        val vm = newVm()
        vm.newDocument()
        awaitValue("", "blank note opened") { vm.currentDocument.value?.content }
        vm.type(MY_EDIT)
        vm.newDocumentFromSharedText("shared")
        awaitValue("shared", "the shared text waits") { vm.pendingSharedText.value }
        vm.saveActiveDocumentAs(saveAsTarget)
        awaitValue(saveAsTarget, "Save-As gave the note its file") { vm.currentDocument.value?.uri }
        awaitValue(false, "Save-As finished") { vm.writeInFlight.value }

        vm.newDocumentFromSharedText("second")
        awaitValue("shared\n\nsecond", "the second share waits with the first") { vm.pendingSharedText.value }
        settle()
        assertEquals("the named note stays on screen", saveAsTarget, vm.currentDocument.value?.uri)
    }

    /** S8-A176 review: Cancel while Save is writing opens nothing, and the save still reports its end. */
    @Test
    fun cancelDuringTheSaveOpensNothing() {
        val vm = newVm()
        vm.loadFile(mine)
        awaitValue(mine, "own note loaded") { vm.currentDocument.value?.uri }
        vm.type(MY_EDIT)
        vm.openFromIntent(theirs)
        val gate = CompletableDeferred<Unit>()
        repo.saveGate = gate
        vm.saveAndOpenPending()
        awaitValue(true, "the save is writing") { vm.writeInFlight.value }
        vm.cancelPendingOpen()
        gate.complete(Unit)
        awaitValue(false, "the save ended") { vm.writeInFlight.value }
        settle()
        assertEquals("the cancelled file is not opened", mine, vm.currentDocument.value?.uri)
        assertEquals(MY_EDIT, repo.saved[mine])
        assertTrue("the save is reported done", vm.fileLoadState.value is FileLoadState.SaveSuccess)
    }

    /** S8-A176 review: Discard while Save is writing is ignored, as Close is; the save then opens the text. */
    @Test
    fun discardDuringTheSaveIsIgnored() {
        val vm = newVm().shareOntoDirtyNote()
        val gate = CompletableDeferred<Unit>()
        repo.saveGate = gate
        vm.saveAndOpenPending()
        awaitValue(true, "the save is writing") { vm.writeInFlight.value }
        vm.discardAndOpenPending()
        settle()
        assertEquals("the note is not replaced mid-write", MY_EDIT, vm.currentDocument.value?.content)
        assertEquals("the text still waits", "shared", vm.pendingSharedText.value)
        gate.complete(Unit)
        awaitValue("shared", "the save then opens the text") { vm.currentDocument.value?.content }
    }

    /** S8-A176 review: a keystroke during the save keeps the note; the text waits again; the save says it ended. */
    @Test
    fun aKeystrokeDuringTheSaveAsksAgainAndTheSaveEnds() {
        val vm = newVm().shareOntoDirtyNote()
        val gate = CompletableDeferred<Unit>()
        repo.saveGate = gate
        vm.saveAndOpenPending()
        awaitValue(true, "the save is writing") { vm.writeInFlight.value }
        vm.type(MY_EDIT + "more\n")
        gate.complete(Unit)
        awaitValue(false, "the save ended") { vm.writeInFlight.value }
        awaitValue("shared", "the text waits again") { vm.pendingSharedText.value }
        assertEquals("the note with its new keystroke stays", MY_EDIT + "more\n", vm.currentDocument.value?.content)
        assertTrue("the save is reported done", vm.fileLoadState.value is FileLoadState.SaveSuccess)
    }

    private companion object {
        const val MY_EDIT = "# text\nmy edit\n"
    }
}
