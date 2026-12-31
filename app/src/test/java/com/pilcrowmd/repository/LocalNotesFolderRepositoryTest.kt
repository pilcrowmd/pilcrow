// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.storage.Favorite
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.ReplacedFolder
import com.pilcrowmd.storage.StoredFolder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/**
 * M-162b: adding, removing and finding again notes folders (spec section 2), and listing them
 * (section 3). The provider is a fake that holds Android's persisted grants and a small folder tree.
 */
@RunWith(RobolectricTestRunner::class)
class LocalNotesFolderRepositoryTest {

    /** A storage volume: grants with their access flags, folders by document ID, and a call log. */
    private class FakeTree : DocumentTree {
        val grants = mutableMapOf<Uri, Int>()
        val children = mutableMapOf<String, List<TreeChild>>()
        val names = mutableMapOf<String, String>()
        val released = mutableListOf<Uri>()
        val listingThreads = CopyOnWriteArrayList<Thread>()
        val waitedWhileLoading = CopyOnWriteArrayList<Boolean>()
        val watched = CopyOnWriteArrayList<String>()
        val watchers = CopyOnWriteArrayList<() -> Unit>()
        val closed = CopyOnWriteArrayList<String>()
        var refuseGrant = false
        var grantsUnreadable = false

        override fun persistedTrees(): List<Uri> = if (grantsUnreadable) {
            error("system server busy")
        } else {
            grantsHeld()
        }

        private fun grantsHeld(): List<Uri> = grants.filterValues {
            it and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        }.keys.toList()

        override fun takeTree(treeUri: Uri) = takeTreeReadWrite(treeUri)

        override fun takeTreeReadWrite(treeUri: Uri) {
            if (refuseGrant) throw SecurityException("no persistable grant")
            grants[treeUri] = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }

        /** Runs before a grant is given back. */
        var beforeRelease: () -> Unit = {}

        override fun releaseTree(treeUri: Uri) {
            beforeRelease()
            released += treeUri
            grants.remove(treeUri)
        }

        override fun pathFromRoot(treeUri: Uri, documentId: String): List<String>? = null

        override fun children(treeUri: Uri, folderId: String): List<TreeChild> =
            childrenOrNull(treeUri, folderId).orEmpty()

        override fun childrenOrNull(treeUri: Uri, folderId: String, waitWhileLoading: Boolean): List<TreeChild>? {
            listingThreads += Thread.currentThread()
            waitedWhileLoading += waitWhileLoading
            return children[folderId]
        }

        /** The provider is still loading these folders. */
        val loading = mutableSetOf<String>()

        override fun childrenIfComplete(treeUri: Uri, folderId: String): List<TreeChild>? =
            if (folderId in loading) null else childrenOrNull(treeUri, folderId)

        override fun documentUri(treeUri: Uri, documentId: String): Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

        override fun rootId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

        override fun displayName(treeUri: Uri, documentId: String): String? = names[documentId]

        override fun providerLabel(authority: String): String? = "Drive"

        override fun watch(treeUri: Uri, folderId: String, onChange: () -> Unit): AutoCloseable {
            watched += folderId
            watchers += onChange
            return AutoCloseable { closed += folderId }
        }

        override fun documentStats(documentUri: Uri): DocumentStats? = null

        // S8-A143 T9: a provider that makes and deletes files in [children].
        val made = mutableMapOf<Uri, Pair<String, String>>() // document URI to (folder ID, name made)
        val deleted = CopyOnWriteArrayList<Uri>()
        var refuseCreate = false
        var nameUnreadable = false
        val mimeTypes = CopyOnWriteArrayList<String>()

        /** What the provider makes of a name; the name itself by default. */
        var providerName: (String) -> String = { it }

        override fun canWrite(treeUri: Uri): Boolean =
            (grants[treeUri] ?: 0) and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0

        override fun createDocument(treeUri: Uri, parentId: String, mimeType: String, displayName: String): Uri? {
            mimeTypes += mimeType
            if (refuseCreate) return null
            val name = providerName(displayName)
            val id = "$parentId/$name"
            children[parentId] = children[parentId].orEmpty() + TreeChild(id, name, false, 1L, 0L)
            return documentUri(treeUri, id).also { made[it] = parentId to name }
        }

        override fun deleteDocument(documentUri: Uri): Boolean {
            val (parentId, name) = made.remove(documentUri) ?: return false
            children[parentId] = children[parentId].orEmpty().filterNot { it.name == name }
            deleted += documentUri
            return true
        }

        override fun describe(uri: Uri): NoteFile? =
            if (nameUnreadable) null else made[uri]?.let { NoteFile(it.second, 0L) }
    }

    private class MemoryStore : NotesFolderStore {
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

    /** The starred files, by URI (the real store matches by file; every URI here names another file). */
    private class MemoryFavorites : FavoritesStore {
        var writeFails = false
        override val favorites = MutableStateFlow<List<Favorite>>(emptyList())
        override suspend fun add(uri: Uri, name: String, addedAt: Long) {
            favorites.value = listOf(Favorite(uri, name, addedAt)) + favorites.value.filterNot { it.uri == uri }
        }
        override suspend fun remove(uri: Uri) {
            if (writeFails) throw java.io.IOException("disk full")
            favorites.value = favorites.value.filterNot { it.uri == uri }
        }
        override suspend fun move(moves: List<FileMove>) {
            if (moves.isNotEmpty()) error("unused") // FindAgainMovesFilesTest has the moves
        }
    }

    private val tree = FakeTree()
    private val store = MemoryStore()
    private val favorites = MemoryFavorites()
    private val repo = LocalNotesFolderRepository(
        tree,
        store,
        ApplicationProvider.getApplicationContext<Context>().resources,
        favorites,
        KeptFiles(
            favorites,
            mockk(relaxed = true) { every { recentFiles } returns flowOf(emptyList()) },
            mockk(relaxed = true),
            DraftRepository.None,
        ),
    )

    private fun treeOf(documentId: String, authority: String = STORAGE) =
        DocumentsContract.buildTreeDocumentUri(authority, documentId)

    private val work = treeOf("primary:Work/Notes")
    private val home = treeOf("primary:Home/Notes")
    private val top = treeOf("primary:Journal")
    private val drive = treeOf("acc=1;doc=9", DRIVE)

    /** A "Notes" folder in phone storage whose read and write grant is held. */
    private fun held(uri: Uri, parentHint: String) =
        NotesFolder(uri, "Notes", parentHint, available = true, storage = IN_PHONE, writable = true)

    private fun child(id: String, name: String, folder: Boolean = false) =
        TreeChild(id, name, folder, lastModified = 1_000L, size = 42L)

    init {
        tree.names["primary:Work/Notes"] = "Notes"
        tree.children["primary:Work/Notes"] = listOf(
            child("primary:Work/Notes/b.md", "b.md"),
            child("primary:Work/Notes/sub", "sub", folder = true),
            child("primary:Work/Notes/a.md", "a.md"),
        )
        tree.children["primary:Work/Notes/sub"] = listOf(child("primary:Work/Notes/sub/c.md", "c.md"))
    }

    @Test
    fun `adding a folder lists it and keeps read and write access`() = runBlocking {
        val result = repo.add(work)

        val expected = held(work, "Work")
        assertEquals(AddFolderResult.Added(expected), result)
        assertEquals(listOf(expected), repo.folders.first())
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        assertEquals(rw, tree.grants[work])
    }

    @Test
    fun `a folder at the top of a volume is named after the volume, a cloud folder after its app`() = runBlocking {
        val sdCard = treeOf("1234-ABCD:Notes")
        repo.add(top)
        repo.add(sdCard)
        repo.add(drive)
        repo.add(treeOf("primary:")) // the volume itself: no parent, and phone storage is not named as an app

        val folders = repo.folders.first()
        assertEquals(listOf("Internal storage", "SD card", "Drive", null), folders.map { it.parentHint })
        assertEquals("Journal", folders[0].name) // no display name: the last part of the ID
    }

    private fun namesIn(folderId: String) = tree.children[folderId].orEmpty().map { it.name }

    @Test
    fun `S8-A143 T9 - a new note is made in the folder asked for`() = runBlocking {
        repo.add(work)

        val result = repo.createNote(work, "primary:Work/Notes/sub", "trip.md")

        val uri = DocumentsContract.buildDocumentUriUsingTree(work, "primary:Work/Notes/sub/trip.md")
        assertEquals(NewNoteResult.Created(uri), result)
        assertEquals(listOf("c.md", "trip.md"), namesIn("primary:Work/Notes/sub"))
        assertTrue("the folder says it is writable", repo.folders.first().single().writable)
        assertEquals("made as Markdown", listOf("text/markdown"), tree.mimeTypes.toList())
        assertEquals("a cloud folder still loading is waited for", true, tree.waitedWhileLoading.last())
    }

    @Test
    fun `S8-A143 T9 - Safeguard 1 - a file whose name cannot be read back is deleted again`() = runBlocking {
        repo.add(work)
        tree.nameUnreadable = true

        assertEquals(NewNoteResult.Failed, repo.createNote(work, "primary:Work/Notes", "trip.md"))
        assertEquals("no file left behind", listOf("b.md", "sub", "a.md"), namesIn("primary:Work/Notes"))
        assertEquals(1, tree.deleted.size)
    }

    @Test
    fun `S8-A143 T9 - a name already there, in any capitals, is refused and nothing is made`() = runBlocking {
        repo.add(work)

        assertEquals(NewNoteResult.NameTaken, repo.createNote(work, "primary:Work/Notes", "A.MD"))
        assertEquals(listOf("b.md", "sub", "a.md"), namesIn("primary:Work/Notes"))
        assertTrue(tree.made.isEmpty())
    }

    @Test
    fun `S8-A143 T9 - a read-only folder makes nothing`() = runBlocking {
        repo.add(work)
        tree.grants[work] = Intent.FLAG_GRANT_READ_URI_PERMISSION

        assertEquals(NewNoteResult.ReadOnly, repo.createNote(work, "primary:Work/Notes", "trip.md"))
        assertTrue(tree.made.isEmpty())
        assertFalse(repo.folders.first().single().writable)
    }

    @Test
    fun `S8-A143 T9 - Safeguard 1 - a file the provider makes under another name is deleted again`() = runBlocking {
        repo.add(work)
        tree.providerName = { it.replace(':', '_') } // as Android's own storage does with a FAT-invalid character

        assertEquals(NewNoteResult.Failed, repo.createNote(work, "primary:Work/Notes", "a:b.md"))
        assertEquals("no file left behind", listOf("b.md", "sub", "a.md"), namesIn("primary:Work/Notes"))
        assertEquals(1, tree.deleted.size)
    }

    @Test
    fun `S8-A143 T9 - a provider that makes nothing, or a folder that cannot be read, fails cleanly`() = runBlocking {
        repo.add(work)
        tree.refuseCreate = true
        assertEquals(NewNoteResult.Failed, repo.createNote(work, "primary:Work/Notes", "trip.md"))
        tree.refuseCreate = false
        assertEquals(NewNoteResult.Failed, repo.createNote(work, "primary:Work/Gone", "trip.md"))
        assertTrue(tree.made.isEmpty())
        assertEquals(listOf("b.md", "sub", "a.md"), namesIn("primary:Work/Notes"))
    }

    @Test
    fun `S8-A143 T7 - a grant lost meanwhile shows on a recheck, with nothing listed`() = runBlocking {
        repo.add(work)
        val seen = CopyOnWriteArrayList<Boolean>()
        val watching = launch(Dispatchers.IO) { repo.folders.collect { list -> seen += list.single().available } }
        withTimeout(5_000) { while (seen.isEmpty()) delay(10) }
        tree.grants.remove(work)

        repo.recheckGrants()

        withTimeout(5_000) { while (seen.last()) delay(10) }
        assertEquals(listOf(true, false), seen.distinct())
        watching.cancel()
    }

    @Test
    fun `S8-A143 T7 - a lost folder picked again under the same URI shows as available at once`() = runBlocking {
        repo.add(work)
        tree.grants.remove(work)
        val seen = CopyOnWriteArrayList<Boolean>()
        val watching = launch(Dispatchers.IO) { repo.folders.collect { list -> seen += list.single().available } }
        withTimeout(5_000) { while (seen.isEmpty()) delay(10) }
        assertFalse(seen.last())

        repo.add(work)

        withTimeout(5_000) { while (!seen.last()) delay(10) }
        watching.cancel()
    }

    /**
     * S8-A180: Recent asks about its files' access each time [LocalNotesFolderRepository.folders] speaks.
     * The list without the folder is out before the grant is given back, so it must speak again after that.
     */
    @Test
    fun `S8-A180 - the folders speak again once a removed folder's grant is gone`() = runBlocking {
        repo.add(work)
        repo.add(home)
        val heldThen = CopyOnWriteArrayList<Boolean>()
        val watching = launch(Dispatchers.IO) { repo.folders.collect { heldThen += work in tree.grants } }
        withTimeout(5_000) { while (heldThen.isEmpty()) delay(10) }
        tree.beforeRelease = {
            val deadline = System.currentTimeMillis() + 5_000
            while (heldThen.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(5)
        }

        repo.remove(work)

        withTimeout(5_000) { while (heldThen.last()) delay(10) }
        assertEquals("the list alone went out while the grant was held", listOf(true, true, false), heldThen.toList())
        watching.cancel()
    }

    @Test
    fun `S8-A143 T7 - each folder says which storage it is on`() = runBlocking {
        repo.add(work)
        repo.add(treeOf("1234-ABCD:Notes"))
        repo.add(drive)

        assertEquals(listOf("Internal storage", "SD card", "Drive"), repo.folders.first().map { it.storage })
    }

    @Test
    fun `adding the same folder again under another URI string ticks the existing entry`() = runBlocking {
        repo.add(work)
        val sameFolder = Uri.parse("content://$STORAGE/tree/primary%3aWork%2fNotes")
        assertTrue("a different string", sameFolder.toString() != work.toString())

        val result = repo.add(sameFolder)

        assertEquals(
            AddFolderResult.AlreadyListed(held(work, "Work")),
            result,
        )
        assertEquals(listOf(work), repo.folders.first().map { it.treeUri })
        assertFalse("no second grant", sameFolder in tree.grants)
    }

    @Test
    fun `adding a listed folder whose grant is gone takes the new grant and makes it available`() = runBlocking {
        repo.add(work)
        tree.grants.remove(work)
        assertFalse(repo.folders.first().single().available)
        val sameFolder = Uri.parse("content://$STORAGE/tree/primary%3aWork%2fNotes")

        val result = repo.add(sameFolder)

        assertEquals(
            AddFolderResult.AlreadyListed(held(sameFolder, "Work")),
            result,
        )
        assertEquals(listOf(held(sameFolder, "Work")), repo.folders.first())
        assertTrue(sameFolder in tree.grants)
    }

    @Test
    fun `adding a listed folder whose grant is gone, with the grant refused, leaves it unavailable`() = runBlocking {
        repo.add(work)
        tree.grants.remove(work)
        tree.refuseGrant = true

        val result = repo.add(work)

        assertEquals(
            AddFolderResult.AlreadyListed(NotesFolder(work, "Notes", "Work", available = false, IN_PHONE)),
            result,
        )
        assertFalse(repo.folders.first().single().available)
    }

    @Test
    fun `a file is not a folder`() = runBlocking {
        val file = DocumentsContract.buildDocumentUri(STORAGE, "primary:Work/Notes/a.md")

        assertEquals(AddFolderResult.NotAFolder, repo.add(file))
        assertTrue(tree.grants.isEmpty())
        assertTrue(repo.folders.first().isEmpty())
    }

    @Test
    fun `a refused grant adds nothing`() = runBlocking {
        tree.refuseGrant = true

        assertEquals(AddFolderResult.PermissionRefused, repo.add(work))
        assertTrue(repo.folders.first().isEmpty())
    }

    @Test
    fun `removing drops the folder and gives back its grant`() = runBlocking {
        repo.add(work)
        repo.add(home)

        repo.remove(work)

        assertEquals(listOf(home), repo.folders.first().map { it.treeUri })
        assertEquals(listOf(work), tree.released)
        // DocumentTree has no call that writes, renames or deletes: files cannot be touched.
        assertEquals(setOf(home), tree.grants.keys)
    }

    /** Stars [uri]; the newest favorite is first, as in the real store. */
    private suspend fun star(uri: Uri) = favorites.add(uri, uri.lastPathSegment.orEmpty(), 0L)

    private suspend fun starred(): Set<Uri> = favorites.favorites.first().map { it.uri }.toSet()

    @Test
    fun `S8-A173 #54 - removing a folder drops the favorites only it gave access to`() = runBlocking {
        repo.add(work)
        repo.add(home)
        val inWork = tree.documentUri(work, "primary:Work/Notes/a.md")
        val deepInWork = tree.documentUri(work, "primary:Work/Notes/sub/c.md")
        val inHome = tree.documentUri(home, "primary:Home/Notes/h.md")
        val picked = DocumentsContract.buildDocumentUri(STORAGE, "primary:Download/p.md")
        // A file of the folder that holds a grant of its own: it still opens without the folder.
        val ownGrant = tree.documentUri(work, "primary:Work/Notes/b.md")
        tree.grants[ownGrant] = Intent.FLAG_GRANT_READ_URI_PERMISSION
        listOf(inWork, deepInWork, inHome, picked, ownGrant).forEach { star(it) }

        repo.remove(work)

        assertEquals(setOf(inHome, picked, ownGrant), starred())
    }

    @Test
    fun `S8-A173 #54 - a favorite another grant on the whole folder still opens stays`() = runBlocking {
        repo.add(work)
        val inWork = tree.documentUri(work, "primary:Work/Notes/a.md")
        star(inWork)
        // The same folder held again under another URI string (as another feature may hold it).
        tree.grants[Uri.parse("content://$STORAGE/tree/primary%3aWork%2fNotes")] = Intent.FLAG_GRANT_READ_URI_PERMISSION

        repo.remove(work)

        assertEquals(setOf(inWork), starred())
    }

    @Test
    fun `S8-A173 #54 - when the grants cannot be read, no favorite is dropped`() = runBlocking {
        repo.add(work)
        val inWork = tree.documentUri(work, "primary:Work/Notes/a.md")
        star(inWork)
        tree.grantsUnreadable = true

        repo.remove(work)

        assertEquals(setOf(inWork), starred())
        assertTrue(store.folders.value.isEmpty())
    }

    @Test
    fun `S8-A173 #54 - a favorites write that fails still removes the folder`() = runBlocking {
        repo.add(work)
        star(tree.documentUri(work, "primary:Work/Notes/a.md"))
        favorites.writeFails = true

        repo.remove(work)

        assertTrue(store.folders.value.isEmpty())
        assertEquals(listOf(work), tree.released)
    }

    @Test
    fun `S8-A173 #54 - a lost folder removed drops its favorites too`() = runBlocking {
        repo.add(work)
        val inWork = tree.documentUri(work, "primary:Work/Notes/a.md")
        star(inWork)
        tree.grants.remove(work) // the grant was lost

        repo.remove(work)

        assertTrue(starred().isEmpty())
    }

    @Test
    fun `S8-A173 #54 - Find again keeps every favorite`() = runBlocking {
        repo.add(work)
        repo.add(home)
        val inHome = tree.documentUri(home, "primary:Home/Notes/h.md")
        star(inHome)
        tree.grants.remove(home) // the grant was lost

        repo.findAgain(old = home, picked = treeOf("primary:Archive/Notes"))

        assertEquals(setOf(inHome), starred())
    }

    @Test
    fun `Find again refuses a folder already in the list`() = runBlocking {
        repo.add(work)
        repo.add(home)
        val homeAgain = Uri.parse("content://$STORAGE/tree/primary%3aHome%2fNotes")

        val result = repo.findAgain(old = work, picked = homeAgain)

        assertEquals(
            AddFolderResult.AlreadyListed(held(home, "Home")),
            result,
        )
        assertEquals(listOf(work, home), repo.folders.first().map { it.treeUri })
        assertTrue("nothing released", tree.released.isEmpty())
    }

    @Test
    fun `Find again replaces the folder in place and ticks it`() = runBlocking {
        repo.add(work)
        repo.add(home)
        repo.add(drive)
        tree.grants.remove(home) // the grant was lost
        val moved = treeOf("primary:Archive/Notes")

        val result = repo.findAgain(old = home, picked = moved)

        assertEquals(AddFolderResult.Added(held(moved, "Archive")), result)
        assertEquals(listOf(work, moved, drive), repo.folders.first().map { it.treeUri })
        assertEquals("UnusedGrants gives it back (S8-A197)", setOf(home), repo.replacedFolders.first())
        assertEquals(moved, store.selectedFolder.value)
    }

    @Test
    fun `Find again with the grant refused changes nothing`() = runBlocking {
        repo.add(work)
        repo.add(home)
        tree.grants.remove(home)
        tree.refuseGrant = true

        val result = repo.findAgain(old = home, picked = treeOf("primary:Archive/Notes"))

        assertEquals(AddFolderResult.PermissionRefused, result)
        assertEquals(listOf(work, home), repo.folders.first().map { it.treeUri })
        assertTrue("nothing released", tree.released.isEmpty())
    }

    @Test
    fun `Find again for a folder no longer listed adds the folder found and ticks it`() = runBlocking {
        repo.add(work)
        store.selectedFolder.value = work

        val result = repo.findAgain(old = treeOf("primary:Gone"), picked = home)

        assertEquals(AddFolderResult.Added(held(home, "Home")), result)
        assertEquals(listOf(work, home), repo.folders.first().map { it.treeUri })
        assertEquals(home, store.selectedFolder.value)
    }

    @Test
    fun `Find again with the same folder keeps the grant it just took`() = runBlocking {
        repo.add(work)
        tree.grants.remove(work)

        repo.findAgain(old = work, picked = work)

        assertTrue(repo.folders.first().single().available)
        assertTrue(tree.released.isEmpty())
    }

    @Test
    fun `a folder whose grant is gone is unavailable, and so is its listing`() = runBlocking {
        repo.add(work)
        tree.grants.remove(work)

        assertFalse(repo.folders.first().single().available)
        assertEquals(FolderListing.Unavailable, repo.list(work))
    }

    @Test
    fun `a root that cannot be read is unavailable, never an empty list`() = runBlocking {
        repo.add(home) // granted, but the fake has no listing for it

        assertEquals(FolderListing.Unavailable, repo.list(home))
    }

    @Test
    fun `listing gives the folder's notes with their dates and sizes`() = runBlocking {
        repo.add(work)

        val root = (repo.list(work) as FolderListing.Listed).root

        assertEquals("Notes", root.name)
        assertEquals(listOf("sub"), root.folders.map { it.name })
        assertEquals(listOf("a.md", "b.md"), root.notes.map { it.name })
        assertEquals(1_000L, root.notes.first().lastModified)
        assertEquals(42L, root.notes.first().size)
        assertEquals(3, root.noteCount)
        assertEquals("the notes list waits for a loading provider", listOf(true, true), tree.waitedWhileLoading)
    }

    @Test
    fun `L7 - listing never reads the provider on the main thread`() = runBlocking {
        assertEquals("the test runs on the main looper", Looper.getMainLooper().thread, Thread.currentThread())
        repo.add(work)

        repo.list(work)

        assertEquals(2, tree.listingThreads.size)
        val main = Looper.getMainLooper().thread
        assertTrue("read on the main thread: ${tree.listingThreads}", tree.listingThreads.none { it == main })
    }

    @Test
    fun `changes watch each folder while collected and close them all after`() = runBlocking {
        val events = CopyOnWriteArrayList<Unit>()
        val job = launch(Dispatchers.Default) {
            repo.changes(work, setOf("primary:Work/Notes", "primary:Work/Notes/sub")).collect { events += it }
        }
        withTimeout(5_000) { while (tree.watchers.size < 2) delay(5) }
        assertEquals(setOf("primary:Work/Notes", "primary:Work/Notes/sub"), tree.watched.toSet())

        tree.watchers[1]()
        withTimeout(5_000) { while (events.isEmpty()) delay(5) }

        job.cancel()
        job.join()
        assertEquals(setOf("primary:Work/Notes", "primary:Work/Notes/sub"), tree.closed.toSet())
    }

    private fun file(name: String, size: Long = 1L) = TreeChild("id-$name", name, false, size, 1L)

    private fun folder(name: String, modified: Long = 1L) = TreeChild("id-$name", name, true, null, modified)

    /** The folder has two notes, a picture, a hidden folder, a folder with a note and one without. */
    private suspend fun listedWork(): FolderListing.Listed {
        tree.grants[work] = Intent.FLAG_GRANT_READ_URI_PERMISSION
        tree.children[ROOT] = listOf(
            file("a.md"),
            file("b.md"),
            file("p.png"),
            folder(".git"),
            folder("sub"),
            folder("empty"),
        )
        tree.children["id-sub"] = listOf(file("deep.md"))
        tree.children["id-empty"] = emptyList()
        return repo.list(work) as FolderListing.Listed
    }

    private suspend fun FolderListing.Listed.outdated(vararg ids: String) = repo.isOutdated(work, this, ids.toSet())

    @Test
    fun `S8-A212 - a list is outdated by a note that came, went, was renamed or changed`() = runBlocking {
        val listing = listedWork()
        val before = tree.children.getValue(ROOT)
        assertFalse("nothing happened", listing.outdated(ROOT, "id-sub"))

        for ((what, now) in mapOf(
            "came" to before + file("c.md"),
            "went" to before.drop(1),
            "was renamed" to listOf(file("z.md")) + before.drop(1),
            "changed" to listOf(file("a.md", size = 2L)) + before.drop(1),
            "a closed subfolder has a new date" to before.map { if (it.name == "sub") folder("sub", 2L) else it },
        )) {
            tree.children[ROOT] = now
            assertTrue(what, listing.outdated(ROOT))
        }
        tree.children[ROOT] = before
        tree.children["id-sub"] = listOf(file("deep.md"), file("deeper.md"))
        assertTrue("in a subfolder shown open", listing.outdated(ROOT, "id-sub"))
        assertFalse("a subfolder not shown is not asked", listing.outdated(ROOT))
    }

    @Test
    fun `S8-A212 - what the list does not show, another order and no answer leave it as it is`() = runBlocking {
        val listing = listedWork()
        val before = tree.children.getValue(ROOT)
        for ((what, now) in mapOf(
            "a picture and a hidden folder" to
                before.filterNot { it.name == "p.png" }.map { if (it.name == ".git") folder(".git", 9L) else it },
            "another order" to before.reversed(),
            "no answer" to null,
        )) {
            if (now == null) tree.children.remove(ROOT) else tree.children[ROOT] = now
            assertFalse(what, listing.outdated(ROOT))
        }
        tree.children[ROOT] = before.take(1)
        tree.loading += ROOT
        assertFalse("an answer still loading", listing.outdated(ROOT))
    }

    @Test
    fun `S8-A212 - asking whether a list is outdated is one question a folder, off the main thread, no waiting`() =
        runBlocking {
            val listing = listedWork()
            tree.listingThreads.clear()
            tree.waitedWhileLoading.clear()

            listing.outdated(ROOT, "id-sub")

            assertEquals(listOf(false, false), tree.waitedWhileLoading.toList())
            assertTrue(tree.listingThreads.none { it == Looper.getMainLooper().thread })
        }

    private companion object {
        const val ROOT = "primary:Work/Notes"
        const val STORAGE = "com.android.externalstorage.documents"
        const val DRIVE = "com.google.android.apps.docs.storage"
        const val IN_PHONE = "Internal storage"
    }
}
