// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.repository.MovedFilesRig.Companion.fileOf
import com.pilcrowmd.repository.MovedFilesRig.Companion.inTree
import com.pilcrowmd.repository.MovedFilesRig.Companion.treeOf
import com.pilcrowmd.repository.MovedFilesRig.Doc
import com.pilcrowmd.storage.Favorite
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.RecentFile
import com.pilcrowmd.storage.ReplacedFolder
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.storage.fileKey
import com.pilcrowmd.storage.mediaKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** S8-A197 (#58) part A: Find again on a folder takes its Favorites and Recent rows along. */
@RunWith(RobolectricTestRunner::class)
class FindAgainMovesFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val rig by lazy { MovedFilesRig(temp) }
    private val provider get() = rig.provider

    private val old = treeOf("primary:Old")
    private val new = treeOf("primary:New")

    private fun oldFile(path: String) = inTree(old, "primary:Old/$path")
    private fun newFile(path: String) = inTree(new, "primary:New/$path")

    private suspend fun rows() = rig.favorites.favorites.first()
    private suspend fun recent() = rig.storage.recentFiles.first()

    /** The folder Old, added; its files are in New now. */
    @Before
    fun setUp() = runBlocking {
        provider.docs["primary:New/a.md"] = Doc("a.md", "a")
        provider.docs["primary:New/sub/s.md"] = Doc("s.md", "s")
        rig.folders().add(old)
        Unit
    }

    @After
    fun tearDown() = rig.close()

    @Test
    fun `its favorites come along, subfolders too, each in its place with its star date`() = runBlocking {
        val elsewhere = fileOf("primary:Else/e.md")
        rig.favorites.add(oldFile("a.md"), "a.md", 1L)
        rig.favorites.add(elsewhere, "e.md", 2L)
        rig.favorites.add(oldFile("sub/s.md"), "s.md", 3L)

        rig.folders().findAgain(old, new)

        assertEquals(
            listOf(
                Favorite(newFile("sub/s.md"), "s.md", 3L),
                Favorite(elsewhere, "e.md", 2L),
                Favorite(newFile("a.md"), "a.md", 1L),
            ),
            rows(),
        )
    }

    @Test
    fun `its Recent rows come along`() = runBlocking {
        rig.storage.addRecent(RecentFile(oldFile("sub/s.md"), "s.md", 5L))

        rig.folders().findAgain(old, new)

        assertEquals(listOf(RecentFile(newFile("sub/s.md"), "s.md", 5L)), recent())
    }

    @Test
    fun `a file that is not in the new folder stays as it is, and so does one that is a folder there now`() =
        runBlocking {
            provider.docs["primary:New/dir.md"] = Doc("dir.md", text = null)
            rig.favorites.add(oldFile("gone.md"), "gone.md", 1L)
            rig.favorites.add(oldFile("dir.md"), "dir.md", 2L)
            rig.favorites.add(oldFile("a.md"), "a.md", 3L)

            rig.folders().findAgain(old, new)

            assertEquals(listOf(newFile("a.md"), oldFile("dir.md"), oldFile("gone.md")), rows().map { it.uri })
        }

    @Test
    fun `a file that is a favorite already keeps that row, also under another provider's URI`() = runBlocking {
        val media = fileOf("document:12", "com.android.providers.media.documents")
        provider.docs["document:12"] = Doc("s.md", "s")
        provider.held += media
        val aliases = FileAliases { if (it == media) setOf(fileKey(newFile("sub/s.md"))) else emptySet() }
        rig.favorites.add(fileOf("primary:New/a.md"), "a.md", 1L)
        provider.held += fileOf("primary:New/a.md")
        rig.favorites.add(media, "s.md", 2L)
        rig.favorites.add(oldFile("a.md"), "a.md", 3L)
        rig.favorites.add(oldFile("sub/s.md"), "s.md", 4L)

        rig.folders(rig.kept(aliases)).findAgain(old, new)

        assertEquals(
            listOf(Favorite(media, "s.md", 2L), Favorite(fileOf("primary:New/a.md"), "a.md", 1L)),
            rows(),
        )
        assertEquals("the fixture's other key", "media\u000012", mediaKey(media))
    }

    @Test
    fun `a row for the same file that is lost too opens again through the folder found`() = runBlocking {
        rig.favorites.add(fileOf("primary:New/a.md"), "a.md", 1L) // no access held
        rig.favorites.add(oldFile("a.md"), "a.md", 2L)

        rig.folders().findAgain(old, new)

        assertEquals(listOf(Favorite(newFile("a.md"), "a.md", 1L)), rows())
    }

    @Test
    fun `a Recent row for the same file that is lost too opens again through the folder found`() = runBlocking {
        rig.storage.addRecent(RecentFile(oldFile("a.md"), "a.md", 5L))
        rig.storage.addRecent(RecentFile(fileOf("primary:New/a.md"), "a.md", 6L)) // no access held

        rig.folders().findAgain(old, new)

        assertEquals(listOf(RecentFile(newFile("a.md"), "a.md", 6L)), recent())
    }

    @Test
    fun `a provider with fixed IDs - the same ID in the folder found is the same file`() = runBlocking {
        val drive = "com.example.cloud"
        val was = treeOf("f1", drive)
        val found = treeOf("f9", drive)
        provider.docs["n1"] = Doc("renamed.md", "x", parents = setOf("f9"))
        provider.docs["n2"] = Doc("left.md", "x", parents = setOf("f1"))
        val folders = rig.folders()
        folders.add(was)
        rig.favorites.add(inTree(was, "n1"), "n1.md", 1L)
        rig.favorites.add(inTree(was, "n2"), "n2.md", 2L)

        folders.findAgain(was, found)

        assertEquals(
            listOf(Favorite(inTree(was, "n2"), "n2.md", 2L), Favorite(inTree(found, "n1"), "renamed.md", 1L)),
            rows(),
        )
    }

    @Test
    fun `picking the folder above finds the very same file, not one of its name`() = runBlocking {
        provider.docs["primary:Docs/Old/a.md"] = Doc("a.md", "mine")
        provider.docs["primary:Docs/a.md"] = Doc("a.md", "another")
        val folders = rig.folders()
        val inDocs = treeOf("primary:Docs/Old")
        folders.add(inDocs)
        rig.favorites.add(inTree(inDocs, "primary:Docs/Old/a.md"), "a.md", 1L)

        folders.findAgain(inDocs, treeOf("primary:Docs"))

        assertEquals(inTree(treeOf("primary:Docs"), "primary:Docs/Old/a.md"), rows().single().uri)
    }

    @Test
    fun `a file of the folder that was picked by itself comes along only when it is lost`() = runBlocking {
        val lost = fileOf("primary:Old/a.md")
        val opens = fileOf("primary:Old/sub/s.md")
        provider.docs["primary:Old/sub/s.md"] = Doc("s.md", "s")
        provider.held += opens
        rig.favorites.add(lost, "a.md", 1L)
        rig.favorites.add(opens, "s.md", 2L)

        rig.folders().findAgain(old, new)

        assertEquals(listOf(opens, newFile("a.md")), rows().map { it.uri })
    }

    @Test
    fun `it works when Android has already taken the old access away`() = runBlocking {
        rig.favorites.add(oldFile("a.md"), "a.md", 1L)
        provider.held.clear()

        rig.folders().findAgain(old, new)

        assertEquals(listOf(Favorite(newFile("a.md"), "a.md", 1L)), rows())
    }

    @Test
    fun `the same folder picked again keeps its rows, and its access`() = runBlocking {
        provider.docs["primary:Old/a.md"] = Doc("a.md", "a")
        rig.favorites.add(oldFile("a.md"), "a.md", 1L)
        provider.held.clear()
        val folders = rig.folders()

        folders.findAgain(old, old)
        folders.giveBackIfUnused(old, emptySet())

        assertEquals(listOf(Favorite(oldFile("a.md"), "a.md", 1L)), rows())
        assertEquals(setOf(old), provider.held.toSet())
        assertEquals("nothing left to give back", emptySet<Uri>(), folders.replacedFolders.first())
    }

    @Test
    fun `a refused access changes nothing`() = runBlocking {
        rig.favorites.add(oldFile("a.md"), "a.md", 1L)
        provider.refuse = true

        assertEquals(AddFolderResult.PermissionRefused, rig.folders().findAgain(old, new))

        assertEquals(listOf(oldFile("a.md")), rows().map { it.uri })
        assertEquals(listOf(old), rig.folderStore.folders.first().map { it.treeUri })
    }

    @Test
    fun `the app ended after Favorites and before Recent - the next start moves the rest`() = runBlocking {
        rig.favorites.add(oldFile("a.md"), "a.md", 1L)
        rig.storage.addRecent(RecentFile(oldFile("a.md"), "a.md", 5L))
        rig.storage.addRecent(RecentFile(oldFile("sub/s.md"), "s.md", 6L))
        val endsThere = object : StorageManager by rig.storage {
            override suspend fun moveFiles(moves: List<FileMove>) = throw IOException("ended")
        }
        val folders = rig.folders(rig.kept(storage = endsThere))
        assertTrue(folders.findAgain(old, new) is AddFolderResult.Added)
        assertEquals("half moved", listOf(newFile("a.md")), rows().map { it.uri })
        assertEquals("half moved", listOf(oldFile("sub/s.md"), oldFile("a.md")), recent().map { it.uri })
        assertEquals("the old access is not up for giving back yet", emptySet<Uri>(), folders.replacedFolders.first())

        val nextStart = rig.folders()
        nextStart.finishFindAgain()

        assertEquals(listOf(newFile("sub/s.md"), newFile("a.md")), recent().map { it.uri })
        assertEquals(setOf(old), nextStart.replacedFolders.first())

        // Done is done: a file that turns up in the new folder later is not taken along by a start.
        rig.favorites.add(oldFile("later.md"), "later.md", 9L)
        provider.docs["primary:New/later.md"] = Doc("later.md")
        nextStart.finishFindAgain()
        assertTrue(oldFile("later.md") in rows().map { it.uri })
    }

    @Test
    fun `the old folder's access goes back only when no file opens through it`() = runBlocking {
        provider.docs["primary:Old"] = Doc("Old", text = null) // the old folder is still there, with this file
        provider.docs["primary:Old/stays.md"] = Doc("stays.md")
        rig.favorites.add(oldFile("stays.md"), "stays.md", 1L)
        rig.favorites.add(oldFile("a.md"), "a.md", 2L)
        val folders = rig.folders()
        folders.findAgain(old, new)
        assertEquals(setOf(old), folders.replacedFolders.first())

        folders.giveBackIfUnused(old, emptySet())
        assertTrue("a favorite opens through it", old in provider.held)

        rig.favorites.remove(oldFile("stays.md"))
        folders.giveBackIfUnused(old, setOf(oldFile("open.md")))
        assertTrue("the open document needs it", old in provider.held)

        folders.giveBackIfUnused(old, setOf(newFile("a.md")))
        assertEquals(setOf(new), provider.held.toSet())
        assertEquals(emptySet<Uri>(), folders.replacedFolders.first())
    }

    @Test
    fun `a file left behind that is gone does not keep the old access, so its row offers Find again`() = runBlocking {
        rig.favorites.add(oldFile("gone.md"), "gone.md", 1L)
        val folders = rig.folders()
        folders.findAgain(old, new)

        folders.giveBackIfUnused(old, emptySet())

        assertEquals(setOf(new), provider.held.toSet())
        assertEquals(listOf(oldFile("gone.md")), rows().map { it.uri })
    }

    @Test
    fun `no answer about a file left behind keeps the old access`() = runBlocking {
        provider.docs["primary:Old"] = Doc("Old", text = null)
        rig.favorites.add(oldFile("cloud.md"), "cloud.md", 1L)
        val folders = rig.folders()
        folders.findAgain(old, new)

        provider.offline = true
        folders.giveBackIfUnused(old, emptySet())
        assertTrue("offline says nothing about the file", old in provider.held)

        provider.offline = false
        folders.giveBackIfUnused(old, emptySet())
        assertEquals("gone from the folder", setOf(new), provider.held.toSet())
    }

    @Test
    fun `an old folder that is gone itself needs no access, whatever its files answer`() = runBlocking {
        rig.favorites.add(oldFile("cloud.md"), "cloud.md", 1L)
        val folders = rig.folders()
        folders.findAgain(old, new)
        provider.silent += "primary:Old/cloud.md"

        folders.giveBackIfUnused(old, emptySet())

        assertEquals(setOf(new), provider.held.toSet())
    }

    /** The list of replaced folders is what the caller watches: its new value ends the call that wrote it. */
    @Test
    fun `giving back runs to its end when the caller is cancelled by it, so the lists look again`() = runBlocking {
        var watcher: Job? = null
        val watched = object : NotesFolderStore by rig.folderStore {
            override suspend fun setReplaced(replaced: List<ReplacedFolder>) {
                rig.folderStore.setReplaced(replaced)
                watcher?.cancel()
                currentCoroutineContext().ensureActive() // as a DataStore write ends for a cancelled caller
            }
        }
        val kept = rig.kept()
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        val folders = LocalNotesFolderRepository(provider, watched, resources, rig.favorites, kept)
        folders.findAgain(old, new)
        val lookAgain = async(start = CoroutineStart.UNDISPATCHED) { kept.changes.first() }

        watcher = launch(start = CoroutineStart.LAZY) { folders.giveBackIfUnused(old, emptySet()) }
        watcher.join()

        assertTrue("control: it was cancelled", watcher.isCancelled)
        assertEquals(setOf(new), provider.held.toSet())
        assertEquals(emptyList<FileMove>(), withTimeoutOrNull(5_000) { lookAgain.await() })
        lookAgain.cancel()
    }

    @Test
    fun `an old folder added again keeps its access`() = runBlocking {
        val folders = rig.folders()
        folders.findAgain(old, new)
        folders.add(old)

        folders.giveBackIfUnused(old, emptySet())

        assertEquals(setOf(old, new), provider.held.toSet())
    }
}
