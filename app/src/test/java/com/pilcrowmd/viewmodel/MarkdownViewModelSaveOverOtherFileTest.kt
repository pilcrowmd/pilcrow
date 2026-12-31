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
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.StatsAnswer
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * S8-A196: a Save asks before it writes over a file that is not the one the text came from. Two ways
 * it did not: another file took the name of an open file that had been deleted or moved, and unsaved
 * text was restored onto a file that had changed since it was typed.
 *
 * The check steps once a minute of the looper's clock, which only [checkOnce] moves that far, so a
 * test decides whether the check or only the Save itself can see the other file.
 *
 * Fixture and barriers mirror [MarkdownViewModelSaveAfterOutsideChangeTest].
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelSaveOverOtherFileTest {

    // Every ViewModel is registered here so teardown cancels its `viewModelScope`.
    private val vmStore = ViewModelStore()
    private var vmSeq = 0

    private fun track(vm: MarkdownViewModel): MarkdownViewModel {
        vmStore.put("vm-${vmSeq++}", vm)
        return vm
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope
    private lateinit var drafts: LocalDraftRepository

    private val note = Uri.parse("content://com.android.providers.downloads.documents/document/raw%3Anote.md")
    private val other = Uri.parse("content://com.android.providers.downloads.documents/document/raw%3Aother.md")

    private class Provider : FileRepository {
        val contents = ConcurrentHashMap<Uri, String>()
        val stats = ConcurrentHashMap<Uri, DocumentStats>()

        /** Answers given, counted after the read, so a test that waits on it sees the values read. */
        val answered = AtomicInteger()

        /** No answer at all, as a provider that is offline. */
        @Volatile var offline = false

        /** Queries park here until the test completes it: a provider that is slow. */
        @Volatile var slow: CompletableDeferred<Unit>? = null

        /** Opened read-only from another app. */
        val readOnly: MutableSet<Uri> = ConcurrentHashMap.newKeySet()

        suspend fun answerOf(uri: Uri): StatsAnswer = withContext(Dispatchers.IO) {
            slow?.await()
            val now = stats[uri]
            val answer = when {
                offline -> StatsAnswer.Unknown
                now == null -> StatsAnswer.Gone
                else -> StatsAnswer.Known(now)
            }
            answer.also { answered.incrementAndGet() }
        }

        override suspend fun readFile(uri: Uri): Result<FileText> = withContext(Dispatchers.IO) {
            contents[uri]?.let { Result.success(FileText(it, isUtf8 = true)) }
                ?: Result.failure(IOException("unreadable"))
        }

        val saves = AtomicInteger()

        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = withContext(Dispatchers.IO) {
            val now = stats[uri] ?: return@withContext Result.failure(IOException("no such file"))
            contents[uri] = content
            stats[uri] = now.copy(size = content.length.toLong())
            saves.incrementAndGet()
            Result.success(Unit)
        }
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = "note.md"
        override fun hasPersistedPermission(uri: Uri) = uri !in readOnly
        override fun hasPersistedWritePermission(uri: Uri) = uri !in readOnly
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private val provider = Provider()

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val ds = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("save_over_other.preferences_pb")
        }
        storage = LocalStorageManager(context, ds)
        drafts = LocalDraftRepository(tempFolder.newFolder("nobackup"))
        for (uri in listOf(note, other)) put(uri, OLD, date = 1_000L)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    private fun put(uri: Uri, text: String, date: Long) {
        provider.contents[uri] = text
        provider.stats[uri] = DocumentStats(lastModified = date, size = text.length.toLong())
    }

    private fun vm(drafts: DraftRepository = this.drafts): MarkdownViewModel {
        val parse = ParseMarkdownHeadingsUseCase()
        return track(
            MarkdownViewModel(
                repository = provider,
                storage = storage,
                parseHeadingsUseCase = parse,
                searchUseCase = SearchMarkdownUseCase(parse),
                pdfExporter = mockk(relaxed = true),
                appInfo = object : AppInfo {
                    override val versionName = "test"
                },
                drafts = drafts,
                changeCheck = OpenFileChangeCheck(provider::answerOf, intervalMs = A_MINUTE_MS),
            ),
        )
    }

    /** Polls, moving the main looper's clock on by 10 ms a turn, so short waits run out. */
    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            if (actual() == expected) return
            Thread.sleep(5L)
        }
        assertEquals(message, expected, actual())
    }

    /**
     * Moves the clock to the check's next step and waits for the provider's answer to it. The check may
     * still be taking in its last answer, with no wait set up yet that the clock could end: then no
     * question follows, and the clock is moved once more.
     */
    private fun checkOnce() {
        val before = provider.answered.get()
        val deadline = System.currentTimeMillis() + 5_000L
        while (provider.answered.get() == before && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(A_MINUTE_MS))
            settle { provider.answered.get() > before }
        }
        assertEquals("the check has asked", true, provider.answered.get() > before)
        settle()
    }

    /** Runs what the main thread is handed over [SETTLE_TURNS] turns, with the clock standing still. */
    private fun settle(until: () -> Boolean = { false }) {
        repeat(SETTLE_TURNS) {
            shadowOf(Looper.getMainLooper()).idle()
            if (until()) return
            Thread.sleep(5L)
        }
    }

    private fun MarkdownViewModel.opened(): MarkdownViewModel = apply {
        val answered = provider.answered.get()
        loadFile(note)
        awaitValue(provider.contents[note], "the file is open") { currentDocument.value?.content }
        awaitValue(true, "the check has its baseline") { provider.answered.get() > answered }
    }

    private fun MarkdownViewModel.type(text: String) {
        updateContent(currentDocument.value!!.id, text)
        awaitValue(text, "the edit is in the document") { currentDocument.value?.content }
    }

    // ── another file under the name of one that is gone ────────────────────────────────────────

    /** The file was moved away and the check has said so. */
    private fun MarkdownViewModel.fileGone(): MarkdownViewModel = apply {
        provider.contents -= note
        provider.stats -= note
        checkOnce()
        checkOnce()
        awaitValue(true, "the deleted notice shows") { goneOutside.value }
        checkOnce() // and it goes on asking: no question is under way when the test goes on
    }

    @Test
    fun `after the file went, a Save asks before it writes over another file of that name`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written while it asks", THEIRS, provider.contents[note])
        assertEquals("the edits stay", MINE, vm.currentDocument.value?.content)

        vm.dismissOverwriteQuestion() // Cancel
        assertEquals("the edits still stay", MINE, vm.currentDocument.value?.content)
        vm.saveFile()
        awaitValue(OverwriteFor.SAVE, "and the next Save asks again") { vm.overwriteQuestion.value }

        vm.overwriteThenSaveAgain()
    }

    @Test
    fun `after the file went, the Save of the close prompt asks too`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)

        vm.closeAsksFirst()
    }

    @Test
    fun `after the file went, the Save of the open-another prompt asks too`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)

        vm.openAnotherAsksFirst()
    }

    /** `mv` keeps a file's date: the other file can state the very values the first one had. */
    @Test
    fun `another file with the same date and size is asked about too`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, "new\n", date = 1_000L)

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("new\n", provider.contents[note])
    }

    @Test
    fun `while the file is still gone a Save fails with no question, as before`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()

        vm.saveFile()

        awaitValue(true, "the Save says it failed") { vm.fileLoadState.value is FileLoadState.SaveError }
        assertNull("no question", vm.overwriteQuestion.value)
        assertEquals("the notice stays", true, vm.goneOutside.value)
        assertEquals("the edits stay", MINE, vm.currentDocument.value?.content)
        assertEquals(true, vm.currentDocument.value?.dirty)
    }

    @Test
    fun `after the file went, a provider that does not answer in time is asked about`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)
        val held = CompletableDeferred<Unit>().also { provider.slow = it }

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "asks once the limit ran out") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
        assertEquals("no banner about a change nobody saw", false, vm.changedOutside.value)
        held.complete(Unit)
    }

    @Test
    fun `after the file went, a provider that is offline is asked about`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)
        provider.offline = true

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])

        vm.overwriteThenSaveAgain()
    }

    @Test
    fun `with no unsaved text a file that is back is read by itself`() {
        val vm = vm().opened()
        vm.fileGone()
        put(note, THEIRS, date = 2_000L) // a sync app wrote it anew

        checkOnce()

        awaitValue(THEIRS, "read again") { vm.currentDocument.value?.content }
        awaitValue(true, "the updated notice shows") { vm.updatedOutside.value }
        assertEquals("the deleted notice goes", false, vm.goneOutside.value)
        assertNull(vm.overwriteQuestion.value)
    }

    @Test
    fun `with unsaved text a file that is back shows the banner instead of the deleted notice`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        put(note, THEIRS, date = 2_000L)

        checkOnce()

        awaitValue(true, "the banner shows") { vm.changedOutside.value }
        assertEquals("the deleted notice goes", false, vm.goneOutside.value)
        assertEquals("the edits stay", MINE, vm.currentDocument.value?.content)
        vm.saveFile()
        awaitValue(OverwriteFor.SAVE, "Save asks") { vm.overwriteQuestion.value }
        assertEquals(THEIRS, provider.contents[note])
    }

    /** On the way back the check must not take the other file for the one the text came from. */
    @Test
    fun `another file put there while the app was in the background is asked about`() {
        val vm = vm().opened()
        vm.type(MINE)
        vm.fileGone()
        vm.stopChangeCheck()
        put(note, THEIRS, date = 2_000L)
        val before = provider.answered.get()
        vm.resumeChangeCheck()
        awaitValue(true, "asked on the way back") { provider.answered.get() > before }

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
    }

    // ── text restored onto a file that has changed ─────────────────────────────────────────────

    /** [MINE] was typed on [OLD] and kept; the app then ended. */
    private fun keptText() = runBlocking {
        drafts.write(Draft(note, MINE, "LF", ByteFingerprint.of(OLD), savedAt = KEPT_AT)).getOrThrow()
    }

    private fun MarkdownViewModel.offered(changed: Boolean): MarkdownViewModel = apply {
        awaitValue(changed, "the kept text is offered") { recoveryOffer.value?.diskChanged }
    }

    private fun MarkdownViewModel.restored(): MarkdownViewModel = apply {
        restoreDraft()
        awaitValue(MINE, "the kept text is on screen") { currentDocument.value?.content }
        awaitValue(null, "the offer is answered") { recoveryOffer.value }
    }

    private fun restoredOnChangedFile(): MarkdownViewModel {
        keptText()
        put(note, THEIRS, date = 2_000L)
        return vm().opened().offered(changed = true).restored()
    }

    @Test
    fun `after Restore on a changed file the first Save asks`() {
        val vm = restoredOnChangedFile()

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written while it asks", THEIRS, provider.contents[note])

        vm.dismissOverwriteQuestion() // Cancel
        assertEquals("the text stays", MINE, vm.currentDocument.value?.content)
        assertEquals("and the kept copy", MINE, runBlocking { drafts.read(note) }?.text)
        vm.saveFile()
        awaitValue(OverwriteFor.SAVE, "and the next Save asks again") { vm.overwriteQuestion.value }

        vm.overwriteThenSaveAgain()
    }

    @Test
    fun `after Restore on a changed file the Save of the close prompt asks`() {
        restoredOnChangedFile().closeAsksFirst()
    }

    @Test
    fun `after Restore on a changed file the Save of the open-another prompt asks`() {
        restoredOnChangedFile().openAnotherAsksFirst()
    }

    @Test
    fun `after Restore on an unchanged file Save writes with no question`() {
        keptText()
        val vm = vm().opened().offered(changed = false).restored()

        vm.saveFile()

        awaitValue(MINE, "written") { provider.contents[note] }
        awaitValue(false, "clean") { vm.currentDocument.value?.dirty }
        assertNull(vm.overwriteQuestion.value)
    }

    @Test
    fun `a change between the open and Restore is asked about`() {
        keptText()
        val vm = vm().opened().offered(changed = false)
        put(note, THEIRS, date = 2_000L) // the check has not seen it
        vm.restored()

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
    }

    @Test
    fun `a file read again by itself while the kept text is offered is asked about after Restore`() {
        keptText()
        val vm = vm().opened().offered(changed = false)
        put(note, THEIRS, date = 2_000L)
        checkOnce()
        awaitValue(THEIRS, "read again by itself") { vm.currentDocument.value?.content }
        vm.offered(changed = true).restored()

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
    }

    /** Restore tapped just as the file is read again: the new question knows of the change, the old one did not. */
    @Test
    fun `a Restore overtaken by a reload of the file leaves the question to the new offer`() {
        keptText()
        val restoreReads = CompletableDeferred<Unit>()
        val restoreHasRead = CompletableDeferred<Unit>()
        val stored = drafts
        val offers = AtomicInteger()
        val vm = vm(
            object : DraftRepository by stored {
                // The first read is the look-up of the open, the second is Restore's: it is held.
                override suspend fun read(uri: Uri): Draft? {
                    val held = offers.incrementAndGet() == 2
                    if (held) restoreReads.await()
                    return stored.read(uri).also { if (held) restoreHasRead.complete(Unit) }
                }
            },
        ).opened().offered(changed = false)
        put(note, THEIRS, date = 2_000L)
        vm.restoreDraft()
        checkOnce() // the check sees the change and reads the file again
        awaitValue(THEIRS, "read again by itself") { vm.currentDocument.value?.content }
        vm.offered(changed = true)

        restoreReads.complete(Unit)
        awaitValue(true, "the held Restore has its text") { restoreHasRead.isCompleted }
        settle()

        assertEquals("the old Restore puts nothing on the new version", THEIRS, vm.currentDocument.value?.content)
        assertEquals("and the new question stands", true, vm.recoveryOffer.value?.diskChanged)
    }

    /** The restored text is kept again; the copy must go on saying which text it was typed on. */
    @Test
    fun `restored text kept a second time is still offered as typed on another version`() {
        val first = restoredOnChangedFile()
        first.type(MINE + "more\n")
        first.flushDraft() // the app goes away again, with nothing saved
        awaitValue(MINE + "more\n", "kept again") { runBlocking { drafts.read(note) }?.text }

        val second = vm().opened().offered(changed = true)
        second.restoreDraft()
        awaitValue(MINE + "more\n", "restored") { second.currentDocument.value?.content }
        second.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { second.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
    }

    @Test
    fun `after Restore and Overwrite, text kept again is typed on what was saved`() {
        val vm = restoredOnChangedFile()
        vm.saveFile(overwriteConfirmed = true)
        awaitValue(MINE, "written") { provider.contents[note] }
        awaitValue(false, "the Save has ended") { vm.writeInFlight.value }
        vm.type(MORE)
        vm.flushDraft()

        awaitValue(ByteFingerprint.of(MINE), "typed on the saved text") {
            runBlocking { drafts.read(note) }?.takeIf { it.text == MORE }?.baseline
        }
    }

    /** Two empty files have the very same baseline text: the mark of the first must not stay for the second. */
    @Test
    fun `a file opened after a Restore keeps its own text as typed on itself`() {
        keptText()
        put(note, "", date = 2_000L)
        put(other, "", date = 2_000L)
        val vm = vm().opened().offered(changed = true).restored()
        vm.discardAndClose()
        awaitValue(null, "closed") { vm.currentDocument.value }
        vm.loadFile(other)
        awaitValue(other, "the other file is open") { vm.currentDocument.value?.uri }
        settle() // its look-up for a kept text ends, and texts are kept again
        vm.type(MORE)
        vm.flushDraft()

        awaitValue(ByteFingerprint.of(""), "typed on the empty file") {
            runBlocking { drafts.read(other) }?.baseline
        }
    }

    /** Allow editing moves the document to the picked address of the same file; the answer is still owed. */
    @Test
    fun `after Restore and Allow editing the first Save asks`() {
        val picked = Uri.parse("content://com.example/document/picked")
        provider.readOnly += note
        put(picked, THEIRS, date = 2_000L)
        val vm = restoredOnChangedFile()

        vm.allowEditing(picked)
        awaitValue(picked, "the document is the picked file") { vm.currentDocument.value?.uri }
        awaitValue(false, "Allow editing has ended") { vm.writeInFlight.value }
        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[picked])
    }

    // ── the three buttons that save, and Overwrite ─────────────────────────────────────────────

    /** Overwrite writes, and what is typed after it is saved with no further question. */
    private fun MarkdownViewModel.overwriteThenSaveAgain() {
        dismissOverwriteQuestion()
        saveFile(overwriteConfirmed = true)
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(false, "clean") { currentDocument.value?.dirty }
        awaitValue(false, "the Save has ended") { writeInFlight.value }
        type(MORE)
        saveFile()
        awaitValue(MORE, "the next Save writes") { provider.contents[note] }
        assertNull("with no question", overwriteQuestion.value)
    }

    private fun MarkdownViewModel.closeAsksFirst() {
        saveAndClose()
        awaitValue(OverwriteFor.CLOSE, "asks first") { overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
        assertEquals("still open", MINE, currentDocument.value?.content)

        saveAndClose(overwriteConfirmed = true)
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(null, "and closed") { currentDocument.value }
    }

    private fun MarkdownViewModel.openAnotherAsksFirst() {
        loadFile(other) // another file, with unsaved edits: its Save/Discard prompt
        awaitValue(other, "the prompt asks") { pendingOpenUri.value }

        saveAndOpenPending()
        awaitValue(OverwriteFor.OPEN_PENDING, "asks first") { overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
        assertEquals("the other file still waits", other, pendingOpenUri.value)

        saveAndOpenPending(overwriteConfirmed = true)
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(other, "and the other file opens") { currentDocument.value?.uri }
    }

    private companion object {
        const val OLD = "old\n"
        const val MINE = "mine\n"
        const val MORE = "mine and more\n"
        const val THEIRS = "another file, by another app\n"
        const val KEPT_AT = 1L
        const val SETTLE_TURNS = 40
        const val A_MINUTE_MS = 60_000L
    }
}
