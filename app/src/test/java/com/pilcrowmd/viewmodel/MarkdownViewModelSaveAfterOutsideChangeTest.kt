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
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.StatsAnswer
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
 * S8-A179: a Save tapped just after another app changed the file, before the app's own check has
 * seen it, asks the Overwrite question instead of writing over the other version. The check here
 * steps once a minute, so within a test only the query made for the Save can see the change: with
 * that query removed every "asks" test writes "mine" over the other version. A provider that is
 * slow or offline must not hold the Save, and one with no answer at the open is still checked later.
 *
 * Fixture and [awaitValue] barrier mirror [MarkdownViewModelChangedOutsideTest].
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelSaveAfterOutsideChangeTest {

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

    private val note = Uri.parse(
        "content://com.google.android.apps.docs.storage/tree/acc%3D1%3Bdoc%3D9/document/acc%3D1%3Bdoc%3D42",
    )
    private val other = Uri.parse("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3D43")

    private inner class Provider : FileRepository {
        val contents = ConcurrentHashMap<Uri, String>()
        val stats = ConcurrentHashMap<Uri, DocumentStats>()

        /** Answers given, counted after the read, so a test that waits on it sees the values read. */
        val answered = AtomicInteger()

        /** No answer at all, as a cloud provider with no network. */
        @Volatile var offline = false

        /** The next query parks here until the test completes it: a provider that is slow. */
        @Volatile var slow: CompletableDeferred<Unit>? = null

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
            contents[uri] = content
            stats[uri] = stats.getValue(uri).copy(size = content.length.toLong())
            saves.incrementAndGet()
            Result.success(Unit)
        }
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = "note.md"
        override fun hasPersistedPermission(uri: Uri) = true
        override fun hasPersistedWritePermission(uri: Uri) = true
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
            tempFolder.newFile("save_after_change.preferences_pb")
        }
        storage = LocalStorageManager(context, ds)
        for (uri in listOf(note, other)) {
            provider.contents[uri] = "old\n"
            provider.stats[uri] = DocumentStats(lastModified = 1_000L, size = 4L)
        }
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    private fun vm(intervalMs: Long = A_MINUTE_MS): MarkdownViewModel {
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
                changeCheck = OpenFileChangeCheck(provider::answerOf, intervalMs = intervalMs),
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
     * As [awaitValue], but the looper's clock stands still: the Save's 1.5 s limit for the provider
     * cannot run out while the test waits for something else.
     */
    private fun <T> awaitAtRest(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(5L)
        }
        assertEquals(message, expected, actual())
    }

    /** [note] open with its check's baseline taken, and "mine" typed into it. */
    private fun vmWithUnsavedEdits(): MarkdownViewModel {
        val vm = vm()
        val answered = provider.answered.get()
        vm.loadFile(note)
        awaitValue("old\n", "the file is open") { vm.currentDocument.value?.content }
        awaitValue(true, "the check has its baseline") { provider.answered.get() > answered }
        vm.updateContent(vm.currentDocument.value!!.id, MINE)
        awaitValue(MINE, "the edit is in the document") { vm.currentDocument.value?.content }
        return vm
    }

    /** Another app wrote the file. The app's own check will not ask again for a minute. */
    private fun changeOutside() {
        provider.contents[note] = THEIRS
        provider.stats[note] = DocumentStats(lastModified = 2_000L, size = THEIRS.length.toLong())
    }

    // ── a normal provider ──────────────────────────────────────────────────────────────────────

    @Test
    fun `a Save just after another app changed the file asks before it writes`() {
        val vm = vmWithUnsavedEdits()
        changeOutside()

        vm.saveFile()

        awaitValue(OverwriteFor.SAVE, "Save asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written while it asks", THEIRS, provider.contents[note])
        assertEquals(0, provider.saves.get())
        assertEquals("the edits stay", MINE, vm.currentDocument.value?.content)
        assertEquals("and the change is known from here on", true, vm.otherVersion.value)

        vm.saveFile(overwriteConfirmed = true) // Overwrite
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(false, "answered") { vm.otherVersion.value }
    }

    @Test
    fun `the Save of the close prompt asks too`() {
        val vm = vmWithUnsavedEdits()
        changeOutside()

        vm.saveAndClose()

        awaitValue(OverwriteFor.CLOSE, "asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
        assertEquals("still open", MINE, vm.currentDocument.value?.content)

        vm.saveAndClose(overwriteConfirmed = true)
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(null, "and closed") { vm.currentDocument.value }
    }

    @Test
    fun `the Save of the open-another prompt asks too`() {
        val vm = vmWithUnsavedEdits()
        vm.loadFile(other) // another file, with unsaved edits: its Save/Discard prompt
        awaitValue(other, "the prompt asks") { vm.pendingOpenUri.value }
        changeOutside()

        vm.saveAndOpenPending()

        awaitValue(OverwriteFor.OPEN_PENDING, "asks first") { vm.overwriteQuestion.value }
        assertEquals("nothing written", THEIRS, provider.contents[note])
        assertEquals("the other file still waits", other, vm.pendingOpenUri.value)

        vm.saveAndOpenPending(overwriteConfirmed = true)
        awaitValue(MINE, "written on Overwrite") { provider.contents[note] }
        awaitValue(other, "and the other file opens") { vm.currentDocument.value?.uri }
    }

    @Test
    fun `a Save of a file nobody else changed writes with no question`() {
        val vm = vmWithUnsavedEdits()

        vm.saveFile()

        awaitValue(MINE, "written") { provider.contents[note] }
        awaitValue(false, "clean") { vm.currentDocument.value?.dirty }
        assertNull(vm.overwriteQuestion.value)
        assertEquals(1, provider.saves.get())
    }

    // ── a slow provider ────────────────────────────────────────────────────────────────────────

    @Test
    fun `a provider that is slow to answer does not hold the Save`() {
        val vm = vmWithUnsavedEdits()
        changeOutside()
        val held = CompletableDeferred<Unit>().also { provider.slow = it }

        vm.saveFile()

        // The looper's clock runs past the limit inside awaitValue; the provider never answers.
        awaitValue(MINE, "written once the limit ran out") { provider.contents[note] }
        assertNull("it could not be known, so nothing was asked", vm.overwriteQuestion.value)
        held.complete(Unit)
    }

    @Test
    fun `a Save whose answer comes after another file opened writes nothing and asks nothing`() {
        val vm = vm()
        val answered = provider.answered.get()
        vm.loadFile(note)
        awaitValue("old\n", "the file is open") { vm.currentDocument.value?.content }
        awaitValue(true, "the check has its baseline") { provider.answered.get() > answered }
        changeOutside()
        val held = CompletableDeferred<Unit>().also { provider.slow = it }

        vm.saveFile() // the note is clean, so the other file may replace it while the Save waits
        awaitAtRest(true, "the Save holds the write claim and waits for the provider") { vm.writeInFlight.value }
        vm.loadFile(other)
        awaitAtRest(other, "the other file is on screen") { vm.currentDocument.value?.uri }
        held.complete(Unit) // the answer: the note changed
        awaitAtRest(false, "the Save has ended") { vm.writeInFlight.value }

        assertEquals("nothing was written over the other version", 0, provider.saves.get())
        assertEquals(THEIRS, provider.contents[note])
        assertNull("no one is left to ask", vm.overwriteQuestion.value)
        assertEquals("the other file stays on screen", other, vm.currentDocument.value?.uri)
    }

    @Test
    fun `a Save answered unchanged after another file opened writes nothing`() {
        provider.contents[note] = "old\r\n" // the other file has LF endings
        provider.stats[note] = DocumentStats(lastModified = 1_000L, size = 5L)
        val vm = vm()
        val answered = provider.answered.get()
        vm.loadFile(note)
        awaitValue("old\n", "the file is open") { vm.currentDocument.value?.content }
        awaitValue(true, "the check has its baseline") { provider.answered.get() > answered }
        val held = CompletableDeferred<Unit>().also { provider.slow = it }

        vm.saveFile()
        awaitAtRest(true, "the Save holds the write claim and waits for the provider") { vm.writeInFlight.value }
        vm.loadFile(other)
        awaitAtRest(other, "the other file is on screen") { vm.currentDocument.value?.uri }
        held.complete(Unit) // the answer: the note has not changed
        awaitAtRest(false, "the Save has ended") { vm.writeInFlight.value }

        assertEquals("the note is not written with the other file's line ending", 0, provider.saves.get())
        assertEquals("old\r\n", provider.contents[note])
        assertEquals("the other file stays on screen", other, vm.currentDocument.value?.uri)
    }

    @Test
    fun `a Save and close answered after another file opened leaves that file open`() {
        val vm = vm()
        val answered = provider.answered.get()
        vm.loadFile(note)
        awaitValue("old\n", "the file is open") { vm.currentDocument.value?.content }
        awaitValue(true, "the check has its baseline") { provider.answered.get() > answered }
        val held = CompletableDeferred<Unit>().also { provider.slow = it }

        vm.saveAndClose()
        awaitAtRest(true, "the Save holds the write claim and waits for the provider") { vm.writeInFlight.value }
        vm.loadFile(other)
        awaitAtRest(other, "the other file is on screen") { vm.currentDocument.value?.uri }
        held.complete(Unit) // the answer: the note has not changed
        awaitAtRest(false, "the Save has ended") { vm.writeInFlight.value }

        assertEquals("the file opened later is not closed by the older close", other, vm.currentDocument.value?.uri)
        assertEquals(0, provider.saves.get())
    }

    // ── an offline provider ────────────────────────────────────────────────────────────────────

    @Test
    fun `a provider that is offline at the Save does not hold it`() {
        val vm = vmWithUnsavedEdits()
        provider.offline = true

        vm.saveFile()

        awaitValue(MINE, "written") { provider.contents[note] }
        assertNull(vm.overwriteQuestion.value)
    }

    @Test
    fun `a provider with no answer at the open is checked once it answers`() {
        provider.offline = true
        val vm = vm(intervalMs = STEP_MS)
        val answered = provider.answered.get()
        vm.loadFile(note)
        awaitValue("old\n", "the file is open") { vm.currentDocument.value?.content }
        awaitValue(true, "asked more than once while offline") { provider.answered.get() > answered + 2 }

        provider.offline = false
        val online = provider.answered.get()
        awaitValue(true, "the first answer is the baseline") { provider.answered.get() > online + 1 }
        assertEquals("no change yet", false, vm.updatedOutside.value)

        changeOutside()

        awaitValue(THEIRS, "the change is seen and read") { vm.currentDocument.value?.content }
        awaitValue(true, "and the notice says so") { vm.updatedOutside.value }
    }

    private companion object {
        const val MINE = "mine\n"
        const val THEIRS = "new line from the Mac\n"
        const val A_MINUTE_MS = 60_000L
        const val STEP_MS = 100L
    }
}
