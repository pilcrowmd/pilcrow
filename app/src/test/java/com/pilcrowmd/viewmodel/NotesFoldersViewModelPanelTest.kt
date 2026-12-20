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
import com.pilcrowmd.storage.StoredFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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

/**
 * S8-A143: what the file panel asks of the notes-folder ViewModel beyond the Files screen (T7: the
 * note counts of My folders; T8: the level the panel shows is watched; T9: New file here). Kept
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
            listings[treeUri]?.let { FolderListing.Listed(it) } ?: FolderListing.Unavailable
        }
        val watched = CopyOnWriteArrayList<Set<String>>()
        override fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit> {
            watched += folderIds
            return emptyFlow()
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
