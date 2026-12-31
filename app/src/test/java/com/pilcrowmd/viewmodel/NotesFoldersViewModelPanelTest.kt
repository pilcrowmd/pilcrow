// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import com.pilcrowmd.domain.folders.FolderEntry
import com.pilcrowmd.domain.folders.NoteEntry
import com.pilcrowmd.domain.folders.SeenRecord
import com.pilcrowmd.repository.AddFolderResult
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FolderListing
import com.pilcrowmd.repository.NewNoteResult
import com.pilcrowmd.repository.NotesFolder
import com.pilcrowmd.repository.NotesFolderRepository
import com.pilcrowmd.storage.NoteMarksStore
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.ReplacedFolder
import com.pilcrowmd.storage.StoredFolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * S8-A143: what the file panel asks of the notes-folder ViewModel beyond the Files screen (T7: the
 * note counts of My folders; T8: the level the panel shows is watched; T9: New file here), and
 * (S8-A212) how the list on screen keeps up with its folder. Kept
 * apart from [NotesFoldersViewModelTest], whose fake covers the Files screen's listing races. The
 * fake lists on another thread, so nothing completes before the next line by accident; every
 * assertion waits on what the ViewModel publishes.
 */
@RunWith(RobolectricTestRunner::class)
class NotesFoldersViewModelPanelTest {

    private class Repo : NotesFolderRepository {
        override val folders = MutableStateFlow<List<NotesFolder>>(emptyList())
        val listings = ConcurrentHashMap<Uri, FolderEntry>()
        val listCalls = AtomicInteger()
        val grantRechecks = AtomicInteger()

        override suspend fun add(treeUri: Uri): AddFolderResult = AddFolderResult.NotAFolder
        override suspend fun remove(treeUri: Uri) = folders.update { list -> list.filterNot { it.treeUri == treeUri } }
        override fun recheckGrants() {
            grantRechecks.incrementAndGet()
        }
        override suspend fun findAgain(old: Uri, picked: Uri): AddFolderResult = AddFolderResult.NotAFolder
        override suspend fun list(treeUri: Uri): FolderListing = withContext(Dispatchers.IO) {
            listCalls.incrementAndGet()
            gate?.await()
            answer(treeUri)
        }

        private fun answer(treeUri: Uri): FolderListing =
            listings[treeUri]?.let { FolderListing.Listed(it) } ?: FolderListing.Unavailable

        /** While set, a listing waits here before it reads the folder. */
        @Volatile var gate: CompletableDeferred<Unit>? = null

        /** While set, a check has read the folder and waits here with its answer. */
        @Volatile var checkGate: CompletableDeferred<Unit>? = null

        /** S8-A212: the folders each check asked about; it answers whether a listing would now differ. */
        val checks = CopyOnWriteArrayList<Set<String>>()

        override suspend fun isOutdated(treeUri: Uri, listing: FolderListing.Listed, folderIds: Set<String>) =
            withContext(Dispatchers.IO) {
                checks += folderIds
                val outdated = answer(treeUri) != listing
                checkGate?.await()
                outdated
            }

        val watched = CopyOnWriteArrayList<Set<String>>()
        val changeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        override fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit> {
            watched += folderIds
            return changeEvents
        }
        override fun noteUri(treeUri: Uri, documentId: String): Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        override fun documentIdOf(documentUri: Uri): String? = null
        override suspend fun noteStats(documentUri: Uri): DocumentStats? = null

        /** T9: what createNote answers (from another thread), and each call it had. */
        @Volatile var createAnswer: NewNoteResult = NewNoteResult.Failed
        val creates = CopyOnWriteArrayList<Triple<Uri, String, String>>()

        override suspend fun createNote(treeUri: Uri, folderId: String, fileName: String): NewNoteResult =
            withContext(Dispatchers.IO) {
                creates += Triple(treeUri, folderId, fileName)
                createAnswer
            }
    }

    private class Store : NotesFolderStore {
        override val folders = MutableStateFlow<List<StoredFolder>>(emptyList())
        override val selectedFolder = MutableStateFlow<Uri?>(null)
        override val expanded = MutableStateFlow<Set<String>>(emptySet())
        override suspend fun setFolders(folders: List<StoredFolder>) {
            this.folders.value = folders
        }
        override val replaced = MutableStateFlow<List<ReplacedFolder>>(emptyList())
        override suspend fun setReplaced(replaced: List<ReplacedFolder>) {
            this.replaced.value = replaced
        }
        override suspend fun replaceFolder(folders: List<StoredFolder>, found: Uri, replaced: List<ReplacedFolder>) {
            this.folders.value = folders
            selectedFolder.value = found
            this.replaced.value = replaced
        }
        override suspend fun setSelectedFolder(uri: Uri?) {
            selectedFolder.value = uri
        }
        override suspend fun setExpanded(keys: Set<String>) {
            expanded.value = keys
        }
    }

    private class Marks : NoteMarksStore {
        override suspend fun get(treeUri: Uri): Map<String, SeenRecord>? = null
        override suspend fun put(treeUri: Uri, records: Map<String, SeenRecord>) = Unit
        override suspend fun drop(treeUri: Uri) = Unit
    }

    private val repo = Repo()
    private val a = Uri.parse("content://docs/tree/A")
    private val b = Uri.parse("content://docs/tree/B")

    private fun vm() = NotesFoldersViewModel(repo, Store(), Marks())

    private fun note(name: String) = NoteEntry("$name-id", name, lastModified = null, size = null)

    /** [notes] in the folder, and deep.md in its one subfolder. */
    private fun rootOf(uri: Uri, vararg notes: String) = FolderEntry(
        documentId = "${uri.lastPathSegment}-root",
        name = uri.lastPathSegment.orEmpty(),
        folders = listOf(FolderEntry("${uri.lastPathSegment}-root/sub", "sub", emptyList(), listOf(note("deep.md")))),
        notes = notes.map { note(it) },
    )

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    /** Polls for [ms], failing at once if [actual] ever differs from [expected]. */
    private fun <T> assertStays(expected: T, message: String, ms: Long = 500L, actual: () -> T) {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            assertEquals(message, expected, actual())
            Thread.sleep(10L)
        }
    }

    @Test
    fun `T7 - countNotes counts each folder's notes with its subfolders, and skips a lost folder`() {
        // The lost folder comes first: were it counted, its count would be in before A's.
        repo.folders.value = listOf(
            NotesFolder(b, "B", null, available = false),
            NotesFolder(a, "A", null, available = true),
        )
        repo.listings[b] = rootOf(b, "b.md")
        repo.listings[a] = rootOf(a, "one.md", "two.md") // two notes, and deep.md in its subfolder
        val vm = vm()
        assertEquals(emptyMap<Uri, Int>(), vm.noteCounts.value)

        vm.countNotes()

        awaitValue(mapOf(a to 3), "A counted with its subfolder, B not at all") { vm.noteCounts.value }
    }

    @Test
    fun `T7 - countNotes looks at the grants again even when no folder can be listed`() {
        repo.folders.value = listOf(NotesFolder(a, "A", null, available = false))
        val vm = vm()
        assertEquals(0, repo.grantRechecks.get())

        vm.countNotes()

        assertEquals("rechecked before anything is listed", 1, repo.grantRechecks.get())
        assertStays(0, "a lost folder is never listed") { repo.listCalls.get() }
    }

    @Test
    fun `T7 - a removed folder loses its count`() {
        repo.folders.value = listOf(NotesFolder(a, "A", null, true), NotesFolder(b, "B", null, true))
        repo.listings[a] = rootOf(a, "a.md")
        repo.listings[b] = rootOf(b, "b.md")
        val vm = vm()
        vm.countNotes()
        awaitValue(setOf(a, b), "both counted") { vm.noteCounts.value.keys }

        vm.remove(a)

        assertEquals(setOf(b), vm.noteCounts.value.keys)
    }

    @Test
    fun `T8 - the level the panel shows is watched too, but only a folder of this tree`() {
        repo.folders.value = listOf(NotesFolder(a, "A", null, true))
        repo.listings[a] = rootOf(a, "a.md")
        val vm = vm()
        vm.refresh()
        vm.startWatching()
        awaitValue(true, "the folder itself watched") { repo.watched.any { "A-root" in it } }

        vm.watchPanelLevel("A-root/sub")
        awaitValue(true, "the subfolder shown watched") { repo.watched.any { "A-root/sub" in it } }

        vm.watchPanelLevel("elsewhere")
        assertStays(false, "an ID not in the tree is never watched") { repo.watched.any { "elsewhere" in it } }
        vm.stopWatching()
    }

    /** A listed and watched, its one note A.md. */
    private fun watchedVm(): NotesFoldersViewModel {
        repo.folders.value = listOf(NotesFolder(a, "A", null, true))
        repo.listings[a] = rootOf(a, "A.md")
        val vm = vm()
        vm.refresh()
        awaitValue(listOf("A.md"), "A listed") { vm.noteNames }
        vm.startWatching()
        awaitValue(1, "collecting changes") { repo.changeEvents.subscriptionCount.value }
        return vm
    }

    private val NotesFoldersViewModel.noteNames: List<String>?
        get() = (uiState.value.listing as? ListingUi.Loaded)?.root?.notes?.map { it.name }

    @Test
    fun `S8-A212 - changes that keep coming do not start a listing over, and are all in the list after`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        val gate = CompletableDeferred<Unit>().also { repo.gate = it }
        repo.changeEvents.tryEmit(Unit)
        awaitValue(before + 1, "the first change is listed") { repo.listCalls.get() }

        // Longer than the 300 ms a change is waited for.
        repeat(20) {
            repo.changeEvents.tryEmit(Unit)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        assertStays(before + 1, "one listing at a time") { repo.listCalls.get() }
        repo.listings[a] = rootOf(a, "A.md", "late.md")
        repo.gate = null
        gate.complete(Unit)

        awaitValue(listOf("A.md", "late.md"), "shown") { vm.noteNames }
        awaitValue(before + 2, "the changes meanwhile are listed too") { repo.listCalls.get() }
        assertStays(before + 2, "once") { repo.listCalls.get() }
        vm.stopWatching()
    }

    /** A file made in a folder is two notices: that it is there, and that it was written. */
    @Test
    fun `S8-A212 - the notices of one change are one listing`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        repo.changeEvents.tryEmit(Unit)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        repo.changeEvents.tryEmit(Unit)

        awaitValue(before + 1, "listed") { repo.listCalls.get() }
        assertStays(before + 1, "once") { repo.listCalls.get() }
        vm.stopWatching()
    }

    /** On return to the app the folder is listed anyway; in a large one, changes must not start that over. */
    @Test
    fun `S8-A212 - a change does not start over a listing the screen asked for`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        val gate = CompletableDeferred<Unit>().also { repo.gate = it }
        vm.refresh()
        awaitValue(before + 1, "the screen's listing runs") { repo.listCalls.get() }

        repo.changeEvents.tryEmit(Unit)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertStays(before + 1, "not started over") { repo.listCalls.get() }
        repo.gate = null
        gate.complete(Unit)

        awaitValue(before + 2, "the change is listed after it") { repo.listCalls.get() }
        vm.stopWatching()
    }

    /** A tick moved away and back lists again with no new request, over the list shown before. */
    @Test
    fun `S8-A212 - a change does not start over a listing after the tick came back`() {
        val vm = watchedVm()
        repo.folders.value += NotesFolder(b, "B", null, true)
        val before = repo.listCalls.get()
        val gate = CompletableDeferred<Unit>().also { repo.gate = it }
        vm.select(b)
        awaitValue(before + 1, "B's listing runs") { repo.listCalls.get() }
        vm.select(a)
        awaitValue(before + 2, "A's listing runs") { repo.listCalls.get() }
        awaitValue(1, "A is watched again") { repo.changeEvents.subscriptionCount.value }

        repo.changeEvents.tryEmit(Unit)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

        assertStays(before + 2, "not started over") { repo.listCalls.get() }
        repo.gate = null
        gate.complete(Unit)
        awaitValue(before + 3, "the change is listed after it") { repo.listCalls.get() }
        vm.stopWatching()
    }

    @Test
    fun `S8-A212 - a list being filled without a pause is listed before it ends`() {
        val vm = watchedVm()
        repo.listings[a] = rootOf(a, "A.md", "fresh.md")
        repeat(30) {
            repo.changeEvents.tryEmit(Unit)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(5)
        }
        assertEquals(listOf("A.md", "fresh.md"), vm.noteNames)
        vm.stopWatching()
    }

    /** L6, no polling: each question to a cloud folder may go over the network. */
    @Test
    fun `S8-A212 - with the list on screen and no change notice, nothing is asked for ten minutes`() {
        val vm = watchedVm()
        vm.watchPanelLevel("A-root/sub")
        awaitValue(1, "the subfolder opened is asked") { repo.checks.size }
        awaitValue(1, "and watched") { repo.changeEvents.subscriptionCount.value }
        val calls = { listOf(repo.listCalls.get(), repo.checks.size, repo.watched.size, repo.grantRechecks.get()) }
        val before = calls()

        // In steps, each with real time for a question on another thread to be counted.
        repeat(60) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
            Thread.sleep(5L)
        }

        assertEquals("listings, checks, watches, grant checks", before, calls())
        vm.stopWatching()
    }

    /** What the list says of a closed subfolder is as old as the last listing, so opening it asks, once. */
    @Test
    fun `S8-A212 - a subfolder opened is asked once, and the folder listed only when it differs`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        assertStays(0, "the list itself has just been read") { repo.checks.size }

        vm.watchPanelLevel("A-root/sub")
        awaitValue(listOf(setOf("A-root/sub")), "only the subfolder is asked") { repo.checks.toList() }
        assertStays(before, "it is as listed") { repo.listCalls.get() }
        vm.watchPanelLevel(null)
        assertStays(1, "leaving it asks nothing") { repo.checks.size }

        repo.listings[a] = rootOf(a, "A.md", "fresh.md")
        vm.watchPanelLevel("A-root/sub")
        awaitValue(listOf("A.md", "fresh.md"), "listed again") { vm.noteNames }
        assertStays(2 to before + 1, "one question, one listing") { repo.checks.size to repo.listCalls.get() }
        vm.stopWatching()
    }

    @Test
    fun `S8-A212 - a subfolder opened while a listing runs is asked after it`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        val gate = CompletableDeferred<Unit>().also { repo.gate = it }
        vm.refresh()
        awaitValue(before + 1, "a listing runs") { repo.listCalls.get() }

        vm.watchPanelLevel("A-root/sub")
        assertStays(0, "not asked now") { repo.checks.size }
        repo.gate = null
        gate.complete(Unit)

        awaitValue(1, "asked after it") { repo.checks.size }
        vm.stopWatching()
    }

    @Test
    fun `S8-A212 - an answer about the list before the last one lists nothing`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        repo.listings[a] = rootOf(a, "A.md", "away.md")
        val gate = CompletableDeferred<Unit>().also { repo.checkGate = it }

        vm.watchPanelLevel("A-root/sub")
        awaitValue(1, "the old list is asked about") { repo.checks.size }
        vm.refresh()
        awaitValue(listOf("A.md", "away.md"), "listed by the screen") { vm.noteNames }
        repo.checkGate = null
        gate.complete(Unit)

        assertStays(before + 1, "and not listed twice") { repo.listCalls.get() }
        vm.stopWatching()
    }

    /** The change is told of in the folder left behind, within the 300 ms before it would be listed. */
    @Test
    fun `S8-A212 - a change is not lost when a subfolder is opened right after it`() {
        val vm = watchedVm()
        val before = repo.listCalls.get()
        repo.changeEvents.tryEmit(Unit)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        assertEquals("not listed yet", before, repo.listCalls.get())

        vm.watchPanelLevel("A-root/sub")

        awaitValue(before + 1, "listed") { repo.listCalls.get() }
        vm.stopWatching()
    }

    @Test
    fun `S8-A212 - the rest after a listing is as long as it took, up to 3 seconds`() {
        assertEquals(400.milliseconds, restAfter(400.milliseconds))
        assertEquals(3.seconds, restAfter(20.seconds))
    }

    @Test
    fun `T9 - a new note gets md, is made in the folder asked for, and the folder is listed again`() {
        repo.folders.value = listOf(NotesFolder(a, "A", null, true))
        repo.listings[a] = rootOf(a, "a.md")
        val made = Uri.parse("content://docs/tree/A/document/trip.md")
        repo.createAnswer = NewNoteResult.Created(made)
        val vm = vm()
        assertEquals(0, repo.listCalls.get())

        vm.createNote(a, "A-root/sub", "  trip ")

        awaitValue(NewNoteState.Created(made), "the note made") { vm.newNote.value }
        assertEquals(listOf(Triple(a, "A-root/sub", "trip.md")), repo.creates.toList())
        awaitValue(true, "listed again") { repo.listCalls.get() > 0 }
        vm.newNoteHandled()
        assertEquals(NewNoteState.Idle, vm.newNote.value)
    }

    @Test
    fun `T9 - a name already there and a read-only folder are said, not made`() {
        val vm = vm()
        repo.createAnswer = NewNoteResult.NameTaken
        vm.createNote(a, "A-root", "plan.md")
        awaitValue(NewNoteState.NameTaken, "name taken") { vm.newNote.value }
        assertEquals("a name ending in .md is kept", "plan.md", repo.creates.last().third)

        repo.createAnswer = NewNoteResult.ReadOnly
        vm.createNote(a, "A-root", "plan2")
        awaitValue(NewNoteState.Failed, "read only") { vm.newNote.value }
    }

    @Test
    fun `T9 - a name that cannot be a note asks nothing of the folder`() {
        val vm = vm()
        listOf("", "   ", "a/b", ".hidden").forEach { vm.createNote(a, "A-root", it) }
        assertStays(0, "nothing made") { repo.creates.size }
        assertEquals(NewNoteState.Idle, vm.newNote.value)
    }
}
