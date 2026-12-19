// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import com.pilcrowmd.domain.folders.FolderEntry
import com.pilcrowmd.domain.folders.Mark
import com.pilcrowmd.domain.folders.NoteEntry
import com.pilcrowmd.domain.folders.SeenRecord
import com.pilcrowmd.repository.AddFolderResult
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FolderListing
import com.pilcrowmd.repository.NotesFolder
import com.pilcrowmd.repository.NotesFolderRepository
import com.pilcrowmd.storage.NoteMarksStore
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.StoredFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Search in the ticked folder: the query's life in the ViewModel, and the results it derives. */
@RunWith(RobolectricTestRunner::class)
class NotesFoldersSearchTest {

    private class FakeRepo : NotesFolderRepository {
        override val folders = MutableStateFlow<List<NotesFolder>>(emptyList())
        val listings = ConcurrentHashMap<Uri, FolderEntry>()

        override suspend fun add(treeUri: Uri): AddFolderResult = AddFolderResult.NotAFolder
        override suspend fun remove(treeUri: Uri) = Unit
        override suspend fun findAgain(old: Uri, picked: Uri): AddFolderResult = AddFolderResult.NotAFolder
        override suspend fun list(treeUri: Uri): FolderListing = withContext(Dispatchers.IO) {
            listings[treeUri]?.let { FolderListing.Listed(it) } ?: FolderListing.Unavailable
        }
        override fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit> = emptyFlow()
        override fun noteUri(treeUri: Uri, documentId: String): Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        override fun documentIdOf(documentUri: Uri): String? = null
        override suspend fun noteStats(documentUri: Uri): DocumentStats? = null
    }

    private class MemoryMarks : NoteMarksStore {
        val records = ConcurrentHashMap<Uri, Map<String, SeenRecord>>()
        override suspend fun get(treeUri: Uri): Map<String, SeenRecord>? = records[treeUri]
        override suspend fun put(treeUri: Uri, records: Map<String, SeenRecord>) {
            this.records[treeUri] = records
        }
        override suspend fun drop(treeUri: Uri) {
            records.remove(treeUri)
        }
    }

    private class MemoryStore : NotesFolderStore {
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

    private val repo = FakeRepo()
    private val store = MemoryStore()
    private val marksStore = MemoryMarks()
    private val a = Uri.parse("content://docs/tree/A")
    private val b = Uri.parse("content://docs/tree/B")

    private fun note(name: String) = NoteEntry("$name-id", name, lastModified = 1L, size = 1L)

    /** A: plan.md at the top, Projects/trip plan.md below. B: budget.md. */
    private fun listFolders() {
        repo.folders.value = listOf(a, b).map { NotesFolder(it, it.lastPathSegment.orEmpty(), null, available = true) }
        val projects = FolderEntry("projects", "Projects", emptyList(), listOf(note("trip plan.md")))
        repo.listings[a] = FolderEntry("A-root", "A", listOf(projects), listOf(note("plan.md"), note("index.md")))
        repo.listings[b] = FolderEntry("B-root", "B", emptyList(), listOf(note("budget.md")))
        store.selectedFolder.value = a
    }

    private fun vm() = NotesFoldersViewModel(repo, store, marksStore, clock = { 10_000_000L }).also { it.refresh() }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    private fun NotesFoldersViewModel.awaitListed(uri: Uri) =
        awaitValue(repo.listings[uri], "listed") { (uiState.value.listing as? ListingUi.Loaded)?.root }

    private fun NotesFoldersViewModel.hitNames(): List<String>? = searchResults.value?.hits?.map { it.row.name }

    @Test
    fun `search starts closed and opens empty`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        assertNull(vm.search.value)

        vm.openSearch()

        assertEquals("", vm.search.value)
        awaitValue(null, "a blank query has no results") { vm.searchResults.value }
    }

    @Test
    fun `typing finds notes of every subfolder, best first, with their paths`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()

        vm.updateSearch("plan")

        awaitValue(listOf("plan.md", "trip plan.md"), "both plans") { vm.hitNames() }
        val hits = vm.searchResults.value!!.hits
        assertEquals(listOf(emptyList(), listOf("Projects")), hits.map { it.folders })
        assertEquals(0..3, hits.first().match)
        assertEquals("plan", vm.searchResults.value!!.query)
    }

    @Test
    fun `closing search clears the query and the results`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()
        vm.updateSearch("plan")
        awaitValue(2, "results") { vm.searchResults.value?.hits?.size }

        vm.closeSearch()

        assertNull(vm.search.value)
        awaitValue(null, "results gone") { vm.searchResults.value }
        vm.openSearch()
        assertEquals("opens empty again", "", vm.search.value)
    }

    @Test
    fun `a text change while search is closed is ignored`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)

        vm.updateSearch("plan")

        assertNull(vm.search.value)
    }

    @Test
    fun `opening search again keeps the query`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()
        vm.updateSearch("plan")

        vm.openSearch()

        assertEquals("plan", vm.search.value)
    }

    @Test
    fun `moving the tick closes search`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()
        vm.updateSearch("plan")
        awaitValue(2, "results") { vm.searchResults.value?.hits?.size }

        vm.select(b)

        awaitValue(null, "search closed") { vm.search.value }
        vm.awaitListed(b)
        assertNull(vm.searchResults.value)
    }

    @Test
    fun `results follow a new listing of the same folder`() {
        listFolders()
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()
        vm.updateSearch("plan")
        awaitValue(2, "results") { vm.searchResults.value?.hits?.size }

        val old = repo.listings.getValue(a)
        repo.listings[a] = old.copy(notes = old.notes + note("plan B.md"))
        vm.refresh()

        awaitValue(listOf("plan.md", "plan B.md", "trip plan.md"), "new note found") { vm.hitNames() }
        assertEquals("plan", vm.search.value)
    }

    @Test
    fun `results carry the notes' marks`() {
        listFolders()
        // Seen before with another date: listed now, it reads as Updated.
        val before = SeenRecord(lastModified = 0L, size = 1L, isNew = false, newSince = null, updatedSince = null)
        marksStore.records[a] = mapOf("plan.md-id" to before)
        val vm = vm()
        vm.awaitListed(a)
        vm.openSearch()

        vm.updateSearch("plan")

        awaitValue(Mark.UPDATED, "plan.md is marked") { vm.searchResults.value?.hits?.first()?.row?.mark }
    }
}
