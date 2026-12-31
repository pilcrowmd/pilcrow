// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.export.PdfExporter
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftFile
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.NewNoteDraft
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * S8-A178 item 1: a note that was never saved to a file is not lost when the app ends. End to end
 * through the real ViewModel over a real [LocalDraftRepository] in a real folder.
 *
 * **A kill** ([Run.kill]) cancels the ViewModel's scope without `onCleared`, which would write a last
 * draft a killed process never writes, and lets the writes already handed over land. The next [Run]
 * over the same folder is the next start.
 *
 * **The clock** is the main looper's and moves only in [tick], so a draft on disk was written by the
 * keeper's own wait or by `flushDraft()` (the way to the background), as each test arranges.
 */
@Suppress("LargeClass") // every test shares the kill-and-start-again fixture
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelNewNoteDraftTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val mine = Uri.parse("content://test/mine.md")
    private val theirs = Uri.parse("content://test/theirs.md")
    private val target = Uri.parse("content://test/named.md")

    private lateinit var draftDir: File
    private lateinit var storageScope: CoroutineScope
    private val runs = ArrayList<Run>()
    private val files = FakeFiles()
    private val pdfExporter = mockk<PdfExporter>(relaxed = true)
    private var storageSeq = 0

    @Before
    fun setup() {
        draftDir = tempFolder.newFolder("nobackup")
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        files.texts[mine] = MINE
        files.texts[theirs] = THEIRS
    }

    @After
    fun tearDown() {
        runs.forEach { it.vm.viewModelScope.cancel() }
        storageScope.cancelAndWait()
    }

    /** Files as they are on disk; a picked file starts empty, as the picker makes it. */
    private class FakeFiles : FileRepository {
        val texts = ConcurrentHashMap<Uri, String>()

        @Volatile var saveFails = false

        @Volatile var saveGate: CompletableDeferred<Unit>? = null

        /** Reading a file waits for its gate. */
        val readGates = ConcurrentHashMap<Uri, CompletableDeferred<Unit>>()

        /** Once a file is saved, reading it again waits for this. */
        @Volatile var readGateAfterSave: CompletableDeferred<Unit>? = null
        private val saved: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

        override suspend fun readFile(uri: Uri): Result<FileText> {
            readGates[uri]?.await()
            if (uri in saved) readGateAfterSave?.await()
            return texts[uri]?.let { Result.success(FileText(it, isUtf8 = true)) }
                ?: Result.failure(IOException("no such file (test)"))
        }

        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> {
            saveGate?.await()
            if (saveFails) return Result.failure(IOException("disk full (test)"))
            texts[uri] = content
            saved += uri
            return Result.success(Unit)
        }

        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = true
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(emptyList<StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    /** The real store, whose waited-for writes fail while [fails] is set (a full disk). */
    private class FailingDrafts(private val inner: DraftRepository) : DraftRepository by inner {
        @Volatile var fails = false
        override suspend fun write(draft: Draft): Result<Unit> =
            if (fails) Result.failure(IOException("disk full (test)")) else inner.write(draft)
    }

    private fun newStorage(): LocalStorageManager = LocalStorageManager(
        ApplicationProvider.getApplicationContext<Context>(),
        PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("prefs-${storageSeq++}.preferences_pb")
        },
    )

    /** One run of the app. [started] is the start's own look at what waits, as `PilcrowApp` asks for it. */
    private inner class Run(storage: LocalStorageManager = newStorage(), started: Boolean = true) {
        private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val drafts = FailingDrafts(LocalDraftRepository(draftDir, scope = writes))
        val vm = ParseMarkdownHeadingsUseCase().let { parse ->
            MarkdownViewModel(
                repository = files,
                storage = storage,
                parseHeadingsUseCase = parse,
                searchUseCase = SearchMarkdownUseCase(parse),
                pdfExporter = pdfExporter,
                appInfo = object : AppInfo {
                    override val versionName = "test"
                },
                drafts = drafts,
            )
        }

        init {
            runs += this
            if (started) vm.evaluateStrandedSlotsOnStart(openingFileFromIntent = false)
        }

        fun kill() {
            vm.viewModelScope.cancel()
            await(true, "the writes already handed over have landed") {
                writes.coroutineContext.job.children.none()
            }
        }

        fun newNote(text: String): Run = apply {
            vm.newDocument()
            await(true, "a blank note is open") { doc?.isUnsaved == true && doc?.content == "" }
            type(text)
        }

        fun type(text: String) {
            vm.updateContent(doc!!.id, text)
            await(text, "the note holds the typed text") { doc?.content }
        }

        fun open(uri: Uri): Run = apply {
            vm.loadFile(uri)
            await(uri, "the file is open") { doc?.uri }
        }

        val doc: Document? get() = vm.currentDocument.value

        fun awaitQuestion(): RecoveryOffer {
            await(true, "the kept note is asked about") { vm.newNoteOffer.value != null }
            return vm.newNoteOffer.value!!
        }

        fun assertNoQuestion(why: String) {
            settle()
            assertNull(why, vm.newNoteOffer.value)
        }
    }

    /** Moves the app's clock a little and runs what is due. */
    private fun tick() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TICK_MS))

    private fun <T> await(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            tick()
            if (actual() == expected) return
            Thread.sleep(2L)
        }
        assertEquals(message, expected, actual())
    }

    /** Long enough, on the app's clock and the real one, for whatever must NOT happen to have happened. */
    private fun settle() = repeat(60) {
        tick()
        Thread.sleep(3L)
    }

    private fun stored(): List<File> =
        File(draftDir, "drafts").listFiles { f -> f.name.endsWith(".draft") }.orEmpty().toList()

    /** Read from the files, not through a second store: its `list()` clears the first one's writes in progress. */
    private fun storedDrafts(): List<Draft> = stored().mapNotNull { DraftFile.read(it, withText = true)?.first }

    private fun storedTexts(): Set<String> = storedDrafts().map { it.text }.toSet()

    /** A run in which [text] was typed into a new note and the app was killed in the background. */
    private fun leaveNote(text: String) {
        val before = stored().size
        val run = Run(started = false).newNote(text)
        run.vm.flushDraft()
        await(before + 1, "the note is kept") { stored().size }
        run.kill()
    }

    // ── kept, and asked about at the next start ───────────────────────────────────────────────────

    @Test
    fun `a typed note killed in the background is asked about, and Restore opens it as the unsaved note`() {
        val first = Run().newNote("typed\n")
        assertTrue("nothing is kept yet: the wait has not run out", stored().isEmpty())
        first.vm.flushDraft()
        await(1, "going to the background keeps it at once") { stored().size }
        first.kill()

        val next = Run()
        val offer = next.awaitQuestion()
        assertEquals("the app's name for a new note", NEW_DOCUMENT_NAME, offer.displayName)
        assertFalse(offer.diskChanged)
        assertNull("nothing is opened before the answer", next.doc)
        assertTrue("it is not listed as a note whose file is gone", next.vm.orphanDrafts.value.isEmpty())
        assertFalse(next.vm.strandedDialogVisible.value)

        next.vm.restoreNewNote(offer)
        await("typed\n", "Restore opens the text") { next.doc?.content }
        assertTrue("as a note with no file", next.doc!!.isUnsaved)
        assertTrue("with unsaved text", next.doc!!.dirty)
        assertEquals(ViewMode.EDITOR, next.vm.mode.value)
        next.assertNoQuestion("it is answered")
        assertEquals("the copy stays until it is saved or thrown away", setOf("typed\n"), storedTexts())
    }

    @Test
    fun `a note killed while typing is kept by the wait alone`() {
        val run = Run().newNote("still typing\n")
        await(1, "the pause in typing keeps it") { stored().size }
        run.kill()
        val next = Run()
        next.vm.restoreNewNote(next.awaitQuestion())
        await("still typing\n", "and it comes back") { next.doc?.content }
    }

    @Test
    fun `a shared note is kept and asked about like a typed one`() {
        val run = Run()
        run.vm.newDocumentFromSharedText("shared")
        await("shared", "the shared text is open") { run.doc?.content }
        await(1, "and kept") { stored().size }
        run.kill()
        val next = Run()
        next.vm.restoreNewNote(next.awaitQuestion())
        await("shared", "and it comes back") { next.doc?.content }
    }

    @Test
    fun `an unanswered note is asked about again at every start`() {
        leaveNote("typed\n")
        Run().apply { awaitQuestion() }.kill()
        Run().awaitQuestion()
        assertEquals(setOf("typed\n"), storedTexts())
    }

    @Test
    fun `an empty note is never kept, not even after typing and deleting it all`() {
        val run = Run().newNote("typed\n")
        await(1, "kept while there is text") { stored().size }
        run.type("")
        await(0, "gone with the text") { stored().size }
        run.vm.flushDraft()
        run.kill()
        Run().assertNoQuestion("nothing to ask about")
    }

    // ── the answers ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun `Discard removes the note for good`() {
        leaveNote("typed\n")
        val run = Run()
        run.vm.discardNewNote(run.awaitQuestion())
        await(0, "the copy is gone") { stored().size }
        run.assertNoQuestion("answered")
        run.kill()
        Run().assertNoQuestion("nor at the next start")
    }

    @Test
    fun `Save a copy writes the text, then removes the kept one`() {
        leaveNote("typed\n")
        val run = Run()
        val offer = run.awaitQuestion()
        files.texts[target] = ""
        run.vm.saveOrphanDraftAsCopy(target, offer.uri)
        await(0, "the copy kept by the app is gone") { stored().size }
        assertEquals("typed\n", files.texts[target])
        run.assertNoQuestion("answered")
    }

    @Test
    fun `the question is away while its copy is being written, so Restore cannot meet the removal`() {
        leaveNote("typed\n")
        val run = Run()
        val offer = run.awaitQuestion()
        files.texts[target] = ""
        val gate = CompletableDeferred<Unit>().also { files.saveGate = it }
        run.vm.saveOrphanDraftAsCopy(target, offer.uri)
        await(null, "it goes when the write starts") { run.vm.newNoteOffer.value }
        run.assertNoQuestion("and stays away")
        assertEquals("nothing is removed before the file is written", setOf("typed\n"), storedTexts())
        gate.complete(Unit)
        await(0, "then the copy goes") { stored().size }
    }

    @Test
    fun `a copy that cannot be saved keeps the note and the question`() {
        leaveNote("typed\n")
        val run = Run()
        val offer = run.awaitQuestion()
        files.texts[target] = ""
        files.saveFails = true
        run.vm.saveOrphanDraftAsCopy(target, offer.uri)
        await(true, "the failure is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        assertEquals(setOf("typed\n"), storedTexts())
        run.awaitQuestion()
    }

    @Test
    fun `Save As writes the file first and then removes the copy, and a failed one removes nothing`() {
        leaveNote("typed\n")
        val run = Run()
        run.vm.restoreNewNote(run.awaitQuestion())
        await("typed\n", "restored") { run.doc?.content }
        files.texts[target] = ""
        files.saveFails = true
        run.vm.saveActiveDocumentAs(target, run.doc!!.draftKey)
        await(true, "the failure is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        settle()
        assertEquals("a failed save keeps the copy", setOf("typed\n"), storedTexts())
        assertTrue("and the note stays unsaved", run.doc!!.isUnsaved)

        files.saveFails = false
        run.vm.saveActiveDocumentAs(target, run.doc!!.draftKey)
        await(target, "the note has its file") { run.doc?.uri }
        await(0, "the copy goes after the file is written") { stored().size }
        assertEquals("typed\n", files.texts[target])
        run.assertNoQuestion("nothing left to ask")
    }

    @Test
    fun `text typed while Save As writes is kept as that file's draft, not as a new note`() {
        val run = Run().newNote("typed\n")
        await(1, "kept") { stored().size }
        files.texts[target] = ""
        val gate = CompletableDeferred<Unit>().also { files.saveGate = it }
        run.vm.saveActiveDocumentAs(target, run.doc!!.draftKey)
        await(true, "the save is writing") { run.vm.writeInFlight.value }
        run.type("typed\nmore\n")
        gate.complete(Unit)
        await(target, "the note has its file") { run.doc?.uri }
        await(listOf(target), "only the file has a draft") {
            storedDrafts().map { it.uri }
        }
        assertEquals(setOf("typed\nmore\n"), storedTexts())
    }

    @Test
    fun `closing the note and choosing Discard removes the copy`() {
        val run = Run().newNote("typed\n")
        await(1, "kept") { stored().size }
        run.vm.closeFile()
        await(true, "the close asks first") { run.vm.closeNeedsConfirm.value }
        assertEquals("and has removed nothing", 1, stored().size)
        run.vm.discardAndClose()
        await(0, "thrown away by the user") { stored().size }
        run.assertNoQuestion("thrown away, not asked about")
    }

    // ── more than one, and what else happens at that start ────────────────────────────────────────

    @Test
    fun `a second new note never takes the place of an unanswered one`() {
        leaveNote("first\n")
        val run = Run()
        run.awaitQuestion()
        run.vm.newDocumentFromSharedText("second")
        await("second", "the shared text opens first") { run.doc?.content }
        await(setOf("first\n", "second"), "each has its own copy") { storedTexts() }
        run.assertNoQuestion("not over unsaved text")
        run.kill()

        val next = Run()
        val offer = next.awaitQuestion()
        next.vm.discardNewNote(offer)
        await(1, "only the answered one goes") { stored().size }
        val other = next.awaitQuestion()
        assertTrue("then the other is asked about", other.uri != offer.uri)
        next.vm.restoreNewNote(other)
        await(true, "and can be restored") { next.doc?.content in setOf("first\n", "second") }
        assertEquals(setOf(next.doc!!.content), storedTexts())
    }

    @Test
    fun `the next question waits a moment, so a double tap answers only one note`() {
        leaveNote("first\n")
        leaveNote("second\n")
        val run = Run()
        val first = run.awaitQuestion()
        run.vm.discardNewNote(first)
        await(true, "the question goes with its answer") { run.vm.newNoteOffer.value != first }
        assertNull("and the other is not up in its place", run.vm.newNoteOffer.value)
        val gone = SystemClock.uptimeMillis()
        run.awaitQuestion()
        val waited = SystemClock.uptimeMillis() - gone
        assertTrue("it came after $waited ms", waited >= WaitingNotes.PAUSE_MS - 2 * TICK_MS)
        assertEquals(1, stored().size)
    }

    @Test
    fun `after Restore the other note is asked about once the restored one is saved`() {
        leaveNote("first\n")
        leaveNote("second\n")
        val run = Run()
        run.vm.restoreNewNote(run.awaitQuestion())
        await(true, "restored") { run.doc?.dirty == true }
        run.assertNoQuestion("Restore of the other would replace unsaved text")
        files.texts[target] = ""
        run.vm.saveActiveDocumentAs(target, run.doc!!.draftKey)
        await(target, "saved") { run.doc?.uri }
        run.awaitQuestion()
    }

    @Test
    fun `a file another app opens at that start opens first, and the question follows`() {
        leaveNote("typed\n")
        val run = Run()
        run.vm.openFromIntent(theirs)
        await(theirs, "the file is open") { run.doc?.uri }
        assertNull("no question before it", run.vm.newNoteOffer.value)
        val offer = run.awaitQuestion()
        assertEquals("the file is still on screen behind it", theirs, run.doc?.uri)
        run.vm.restoreNewNote(offer)
        await("typed\n", "and Restore opens the note") { run.doc?.content }
        assertEquals("the file is untouched", THEIRS, files.texts[theirs])
    }

    @Test
    fun `the reopened file's own question comes first`() {
        val storage = newStorage()
        val run = Run(storage).open(mine)
        await(mine, "it is the last file") { runBlocking { storage.lastFileUri.first() } }
        settle() // its own draft look-up has ended
        run.type("$MINE edited\n")
        await(1, "the file's draft is kept") { stored().size }
        run.kill()
        leaveNote("typed\n")

        val next = Run(storage)
        await(true, "the file's draft is offered") { next.vm.recoveryOffer.value != null }
        next.assertNoQuestion("one question at a time")
        next.vm.discardDraft()
        next.awaitQuestion()
        assertEquals(mine, next.doc?.uri)
    }

    /** The bytes 1.1.7 wrote, spelled out here, so a change of the format cannot change the fixture too. */
    @Test
    fun `a file's draft stored by version 1_1_7 is still offered and restored`() {
        val typed = "$MINE typed in 1.1.7\n"
        val name = java.security.MessageDigest.getInstance("SHA-256").digest(mine.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        val folder = File(draftDir, "drafts").apply { mkdirs() }
        DataOutputStream(FileOutputStream(File(folder, "$name.draft"))).use { out ->
            fun field(value: String) = value.toByteArray().let {
                out.writeInt(it.size)
                out.write(it)
            }
            out.writeInt(0x50444654)
            field(mine.toString())
            field("LF")
            field(ByteFingerprint.of(MINE))
            out.writeLong(1_700_000_000_000)
            out.writeInt(typed.length)
            out.write(typed.toByteArray())
        }
        val run = Run().open(mine)
        await(true, "offered") { run.vm.recoveryOffer.value != null }
        assertFalse(run.vm.recoveryOffer.value!!.diskChanged)
        run.vm.restoreDraft()
        await(typed, "restored") { run.doc?.content }
        run.assertNoQuestion("and it is no new note")
    }

    // ── shared text behind the Save / Discard question ────────────────────────────────────────────

    /** A run with unsaved edits in [mine] and "shared" waiting behind the question. */
    private fun sharedOverEdits(): Run = Run().open(mine).apply {
        settle()
        type(EDITED)
        vm.newDocumentFromSharedText("shared")
        await("shared", "the text waits") { vm.pendingSharedText.value }
    }

    @Test
    fun `shared text that still waits when the app is killed is asked about at the next start`() {
        val run = sharedOverEdits()
        await(true, "it is kept while it waits") { "shared" in storedTexts() }
        run.vm.newDocumentFromSharedText("again")
        await(true, "with the second share") { "shared\n\nagain" in storedTexts() }
        run.kill()
        val next = Run()
        next.vm.restoreNewNote(next.awaitQuestion())
        await("shared\n\nagain", "and comes back") { next.doc?.content }
    }

    @Test
    fun `closing the question keeps the shared text as its own note, asked about once the note is saved`() {
        val run = sharedOverEdits()
        run.vm.cancelPendingOpen()
        await(null, "the prompt closes") { run.vm.pendingSharedText.value }
        run.assertNoQuestion("not over the unsaved edits")
        assertEquals("the note on screen stays", EDITED, run.doc?.content)
        assertTrue("the text is kept", "shared" in storedTexts())
        run.vm.saveFile()
        val offer = run.awaitQuestion()
        assertEquals(EDITED, files.texts[mine])
        run.vm.restoreNewNote(offer)
        await("shared", "Restore opens it") { run.doc?.content }
    }

    @Test
    fun `closing the question while Save is writing keeps the shared text too`() {
        val run = sharedOverEdits()
        val gate = CompletableDeferred<Unit>().also { files.saveGate = it }
        run.vm.saveAndOpenPending()
        await(true, "the save is writing") { run.vm.writeInFlight.value }
        run.vm.cancelPendingOpen()
        settle()
        gate.complete(Unit)
        run.awaitQuestion()
        assertEquals("the note stays on screen", mine, run.doc?.uri)
        assertEquals(EDITED, files.texts[mine])
        assertEquals(setOf("shared"), storedTexts())
    }

    @Test
    fun `shared text that cannot be stored goes on waiting when the question is closed`() {
        val run = sharedOverEdits()
        run.drafts.fails = true
        run.vm.cancelPendingOpen()
        await(true, "it is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        assertEquals("shared", run.vm.pendingSharedText.value)
    }

    @Test
    fun `with a file waiting too, a second Discard opens the file and keeps the shared text`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        run.vm.discardAndOpenPending() // the double tap, before anything is drawn again
        await(theirs, "the file opens") { run.doc?.uri }
        val offer = run.awaitQuestion()
        run.vm.restoreNewNote(offer)
        await("shared", "the text is still there") { run.doc?.content }
        // From here it is a note like any other: thrown away when the user says so.
        run.vm.discardAndClose()
        await(false, "and only then removed") { "shared" in storedTexts() }
        run.assertNoQuestion("thrown away")
    }

    /** The prompt has not closed since the first Discard, so what it stands over is not what it was shown for. */
    @Test
    fun `a share that arrives between the two Discards does not cost the first one`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        run.vm.newDocumentFromSharedText("again")
        await("again", "the second share waits") { run.vm.pendingSharedText.value }
        run.vm.discardAndOpenPending()
        await("again", "it opens next") { run.doc?.content }
        run.vm.discardAndOpenPending()
        await(theirs, "and the file last") { run.doc?.uri }
        await(setOf("shared", "again"), "with both texts kept") { storedTexts() }
        run.awaitQuestion()
    }

    /** As above, but the second tap comes while the first is still storing the text it must keep. */
    @Test
    fun `a double tap with a share and a file waiting costs neither shared text`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        run.vm.newDocumentFromSharedText("again")
        await("again", "the second share waits") { run.vm.pendingSharedText.value }
        run.vm.discardAndOpenPending()
        run.vm.discardAndOpenPending()
        await("again", "the second share opens") { run.doc?.content }
        assertEquals("and the file still waits", theirs, run.vm.pendingOpenUri.value)
        run.vm.discardAndOpenPending()
        await(theirs, "then the file") { run.doc?.uri }
        await(setOf("shared", "again"), "with both texts kept") { storedTexts() }
    }

    @Test
    fun `text typed into the shared note while the file is read is in the kept note`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        val gate = CompletableDeferred<Unit>().also { files.readGates[theirs] = it }
        run.vm.discardAndOpenPending()
        await(true, "the file is being read") { run.vm.fileLoadState.value is FileLoadState.Loading }
        run.type("shared and more")
        gate.complete(Unit)
        await(theirs, "the file opens") { run.doc?.uri }
        await(setOf("shared and more"), "the note is kept as it left") { storedTexts() }
        run.awaitQuestion()
    }

    @Test
    fun `the shared note closed with Discard while the file is read is not kept`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        val gate = CompletableDeferred<Unit>().also { files.readGates[theirs] = it }
        run.vm.discardAndOpenPending()
        await(true, "the file is being read") { run.vm.fileLoadState.value is FileLoadState.Loading }
        run.vm.discardAndClose()
        gate.complete(Unit)
        await(false, "thrown away by the user") { "shared" in storedTexts() }
        run.assertNoQuestion("and not asked about")
    }

    @Test
    fun `a shared note emptied before the second Discard is not kept`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        run.type("")
        run.vm.discardAndOpenPending()
        await(theirs, "the file opens") { run.doc?.uri }
        run.assertNoQuestion("nothing to ask about")
        assertTrue(storedTexts().isEmpty())
    }

    @Test
    fun `a second Discard whose file does not open leaves the shared text on screen, once`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(Uri.parse("content://test/missing.md"))
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        run.vm.discardAndOpenPending()
        await(true, "the file does not open") { run.vm.fileLoadState.value is FileLoadState.Error }
        settle()
        assertEquals("shared", run.doc?.content)
        run.vm.discardAndClose()
        await(false, "Close and Discard removes it") { "shared" in storedTexts() }
        run.assertNoQuestion("no second copy to ask about")
    }

    @Test
    fun `a second Discard that cannot store the shared text replaces nothing`() {
        val run = sharedOverEdits()
        run.vm.openFromIntent(theirs)
        run.vm.discardAndOpenPending()
        await("shared", "the text opens first") { run.doc?.content }
        run.drafts.fails = true
        run.vm.discardAndOpenPending()
        await(true, "it is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        assertEquals("shared", run.doc?.content)
        assertEquals("the file still waits", theirs, run.vm.pendingOpenUri.value)
    }

    // ── a picker answered after Android ended the app behind it ───────────────────────────────────

    /** Leaves a note whose Save As picker was open when the app was killed; returns what was asked for. */
    private fun killedBehindSaveAs(text: String): Uri {
        val run = Run().newNote(text)
        val asked = run.doc!!.draftKey!!
        run.vm.flushDraft()
        await(1, "kept on the way to the picker") { stored().size }
        run.kill()
        files.texts[target] = "" // the picker made it
        return asked
    }

    @Test
    fun `Save As answered after a kill writes the note into the picked file and opens it`() {
        val asked = killedBehindSaveAs("typed\n")
        val run = Run()
        run.vm.saveActiveDocumentAs(target, asked)
        await(target, "the note is open under its new name") { run.doc?.uri }
        assertEquals("typed\n", files.texts[target])
        assertEquals("typed\n", run.doc?.content)
        await(0, "the copy is gone") { stored().size }
        run.assertNoQuestion("nothing left to ask")
    }

    @Test
    fun `the other note is not asked about while the file Save As wrote is still opening`() {
        leaveNote("other\n")
        val run = Run(started = false).newNote("typed\n")
        val asked = run.doc!!.draftKey!!
        run.vm.flushDraft()
        await(2, "both are kept") { stored().size }
        run.kill()
        files.texts[target] = ""
        val next = Run()
        val gate = CompletableDeferred<Unit>()
        files.readGateAfterSave = gate
        next.vm.saveActiveDocumentAs(target, asked)
        await("typed\n", "the file is written") { files.texts[target] }
        next.assertNoQuestion("it is still being read")
        assertTrue(next.vm.fileLoadState.value is FileLoadState.Loading)
        gate.complete(Unit)
        await(target, "then it opens") { next.doc?.uri }
        next.awaitQuestion()
    }

    @Test
    fun `Save As answered after a kill waits for the clean file it was asked for to be reopened`() {
        val storage = newStorage()
        val first = Run(storage).open(mine)
        await(mine, "it is the last file") { runBlocking { storage.lastFileUri.first() } }
        first.vm.onRestoredDocumentShown()
        settle()
        first.kill()
        files.texts[target] = ""
        val gate = CompletableDeferred<Unit>().also { files.readGates[mine] = it }
        val run = Run(storage)
        run.vm.saveActiveDocumentAs(target, mine)
        settle()
        assertNull("precondition: the restore is still reading", run.doc)
        assertFalse("nothing is locked while it waits", run.vm.writeInFlight.value)
        verify(exactly = 0) { pdfExporter.deleteUnusedFile(any()) }
        gate.complete(Unit)
        await(target, "the copy is open") { run.doc?.uri }
        assertEquals(MINE, files.texts[target])
    }

    @Test
    fun `Save As answered after a kill never writes the file that was reopened instead`() {
        val asked = killedBehindSaveAs("typed\n")
        val run = Run().open(mine)
        run.vm.saveActiveDocumentAs(target, asked)
        await("typed\n", "the note's own text is written") { files.texts[target] }
        assertEquals(MINE, files.texts[mine])
    }

    @Test
    fun `Save As answered after a kill that fails to write keeps the note and asks about it`() {
        val asked = killedBehindSaveAs("typed\n")
        files.saveFails = true
        val run = Run()
        run.vm.saveActiveDocumentAs(target, asked)
        await(true, "it is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        run.awaitQuestion()
        assertEquals(setOf("typed\n"), storedTexts())
    }

    @Test
    fun `a picker answer with no kept text removes the empty file and says so`() {
        files.texts[target] = ""
        val run = Run().open(mine)
        run.vm.saveActiveDocumentAs(target, NewNoteDraft.newAddress())
        await(true, "it is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        verify(exactly = 1) { pdfExporter.deleteUnusedFile(target) }
        assertEquals("the open file is not written there", "", files.texts[target])
    }

    @Test
    fun `a picker answer with no kept text leaves a file that has content alone`() {
        val run = Run().open(mine)
        run.vm.saveActiveDocumentAs(theirs, NewNoteDraft.newAddress())
        await(true, "it is said") { run.vm.fileLoadState.value is FileLoadState.SaveError }
        verify(exactly = 0) { pdfExporter.deleteUnusedFile(any()) }
        assertEquals(THEIRS, files.texts[theirs])
    }

    @Test
    fun `Save As answered after a kill writes a file's unsaved edits, not the text on disk`() {
        val first = Run().open(mine)
        settle()
        first.type(EDITED)
        first.vm.flushDraft()
        await(1, "kept") { stored().size }
        first.kill()
        files.texts[target] = ""
        val run = Run().open(mine)
        await(true, "the start offers the edits") { run.vm.recoveryOffer.value != null }
        run.vm.saveActiveDocumentAs(target, mine)
        await(target, "the copy is open") { run.doc?.uri }
        assertEquals(EDITED, files.texts[target])
        assertEquals("the file itself is as it was", MINE, files.texts[mine])
        assertNotNull(run.doc)
        assertNull("the edits are answered for", run.vm.recoveryOffer.value)
    }

    private companion object {
        const val TICK_MS = 50L
        const val MINE = "# mine\n"
        const val EDITED = "# mine\nedited\n"
        const val THEIRS = "# theirs\n"
    }
}
