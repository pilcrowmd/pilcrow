// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import com.pilcrowmd.repository.MovedFilesRig.Companion.fileOf
import com.pilcrowmd.repository.MovedFilesRig.Companion.inTree
import com.pilcrowmd.repository.MovedFilesRig.Companion.treeOf
import com.pilcrowmd.repository.MovedFilesRig.Doc
import com.pilcrowmd.storage.Favorite
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.RecentFile
import com.pilcrowmd.storage.ScrollAnchor
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.storage.mediaRowKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** S8-A197 (#58) part B: the user shows the app where the file of a lost row is now. */
@RunWith(RobolectricTestRunner::class)
class KeptFilesFoundAsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val rig by lazy { MovedFilesRig(temp) }
    private val provider get() = rig.provider

    private val lost = fileOf("primary:Docs/old.md")
    private val picked = fileOf("primary:Docs/new.md")
    private val above = Favorite(fileOf("primary:Docs/x.md"), "x.md", 3L)
    private val below = Favorite(fileOf("primary:Docs/y.md"), "y.md", 1L)

    private suspend fun rows() = rig.favorites.favorites.first()

    @Before
    fun setUp() = runBlocking {
        provider.docs["primary:Docs/new.md"] = Doc("new.md")
        rig.favorites.add(below.uri, below.name, below.addedAt)
        rig.favorites.add(lost, "old.md", 2L)
        rig.favorites.add(above.uri, above.name, above.addedAt)
    }

    @After
    fun tearDown() = rig.close()

    @Test
    fun `the picked file takes the row's place, with its own name and the old star date`() = runBlocking {
        rig.storage.addRecent(RecentFile(lost, "old.md", 8L))

        assertTrue(rig.kept().foundAs(lost, picked))

        assertEquals(listOf(above, Favorite(picked, "new.md", 2L), below), rows())
        assertEquals(listOf(RecentFile(picked, "new.md", 8L)), rig.storage.recentFiles.first())
        assertTrue("its access is kept", picked in provider.held)
    }

    @Test
    fun `the access is taken before the list is written`() = runBlocking {
        val watched = object : FavoritesStore by rig.favorites {
            override suspend fun move(moves: List<FileMove>) {
                provider.log += "write"
                rig.favorites.move(moves)
            }
        }

        rig.kept(favorites = watched).foundAs(lost, picked)

        assertEquals(listOf("take", "write"), provider.log)
    }

    @Test
    fun `a refused access changes nothing`() = runBlocking {
        val before = rows()
        provider.refuse = true

        assertFalse(rig.kept().foundAs(lost, picked))

        assertEquals(before, rows())
    }

    @Test
    fun `a list that cannot be written leaves the row, and gives the access back`() = runBlocking {
        val before = rows()
        val full = object : FavoritesStore by rig.favorites {
            override suspend fun move(moves: List<FileMove>) = throw IOException("disk full")
        }

        assertFalse(rig.kept(favorites = full).foundAs(lost, picked))

        assertEquals(before, rows())
        assertFalse(picked in provider.held)
    }

    @Test
    fun `a list that cannot be written is said also when the picked file has a row of its own`() = runBlocking {
        rig.favorites.add(picked, "new.md", 9L)
        val before = rows()
        val full = object : FavoritesStore by rig.favorites {
            override suspend fun move(moves: List<FileMove>) = throw IOException("disk full")
        }

        assertFalse(rig.kept(favorites = full).foundAs(lost, picked))

        assertEquals(before, rows())
        assertTrue("its own row needs the access", picked in provider.held)
    }

    @Test
    fun `Favorites written and the rest not - the new row keeps its access`() = runBlocking {
        val full = object : StorageManager by rig.storage {
            override suspend fun moveFiles(moves: List<FileMove>) = throw IOException("disk full")
        }

        assertFalse(rig.kept(storage = full).foundAs(lost, picked))

        assertEquals(listOf(above, Favorite(picked, "new.md", 2L), below), rows())
        assertTrue(picked in provider.held)
    }

    @Test
    fun `a file that is a favorite already - the lost row goes, the other stays, no second access is kept`() =
        runBlocking {
            val media = fileOf("document:12", "com.android.providers.media.documents")
            provider.docs["document:12"] = Doc("new.md")
            provider.held += media
            rig.favorites.remove(below.uri)
            rig.favorites.add(media, "new.md", 9L)
            // The picked file is known by the row of the media index the starred one names.
            val aliases = FileAliases { if (it == picked) setOf(mediaRowKey(12)) else emptySet() }

            assertTrue(rig.kept(aliases).foundAs(lost, picked))

            assertEquals(listOf(Favorite(media, "new.md", 9L), above), rows())
            assertFalse(picked in provider.held)
        }

    @Test
    fun `the same file starred twice, both lost - the other row opens again`() = runBlocking {
        val sameFile = inTree(treeOf("primary:Docs"), "primary:Docs/new.md") // its folder's access is gone
        rig.favorites.add(sameFile, "new.md", 9L)

        rig.kept().foundAs(lost, picked)

        assertEquals(listOf(Favorite(picked, "new.md", 9L), above, below), rows())
    }

    @Test
    fun `a lost Recent row is found the same way, and a row of that file that opens is left alone`() = runBlocking {
        val folder = treeOf("primary:Docs")
        val opens = inTree(folder, "primary:Docs/old.md")
        rig.favorites.remove(lost)
        rig.favorites.add(opens, "old.md", 2L)
        provider.docs["primary:Docs/old.md"] = Doc("old.md")
        provider.held += folder
        rig.storage.addRecent(RecentFile(lost, "old.md", 8L)) // picked once; that access is gone

        rig.kept().foundAs(lost, picked)

        assertEquals(listOf(picked), rig.storage.recentFiles.first().map { it.uri })
        assertTrue(opens in rows().map { it.uri })
    }

    @Test
    fun `the file is in Recent under another address, lost too - one row, and it opens`() = runBlocking {
        val sameFile = inTree(treeOf("primary:Docs"), "primary:Docs/new.md") // its folder's access is gone
        rig.favorites.remove(lost)
        rig.storage.addRecent(RecentFile(lost, "old.md", 8L))
        rig.storage.addRecent(RecentFile(sameFile, "new.md", 9L))

        assertTrue(rig.kept().foundAs(lost, picked))

        assertEquals(listOf(RecentFile(picked, "new.md", 9L)), rig.storage.recentFiles.first())
        assertTrue("it opens", rig.kept().opens(picked))
    }

    @Test
    fun `the file is in Recent under another address that opens - that row stays and takes the reading place`() =
        runBlocking {
            val sameFile = inTree(treeOf("primary:Docs"), "primary:Docs/new.md")
            provider.held += treeOf("primary:Docs")
            rig.favorites.remove(lost)
            rig.storage.addRecent(RecentFile(lost, "old.md", 8L))
            rig.storage.addRecent(RecentFile(sameFile, "new.md", 9L))
            rig.storage.saveLastFileUri(lost)
            rig.storage.saveScrollPosition(lost, ScrollAnchor(7, 3))

            assertTrue(rig.kept().foundAs(lost, picked))

            assertEquals(listOf(RecentFile(sameFile, "new.md", 9L)), rig.storage.recentFiles.first())
            assertFalse("the access just taken has no use", picked in provider.held)
            assertEquals("the last file opens", sameFile, rig.storage.lastFileUri.first())
            assertEquals(ScrollAnchor(7, 3), rig.storage.getScrollPosition(sameFile))
        }

    @Test
    fun `a favorite that opens, and a Recent row of the same file that does not - that row opens again too`() =
        runBlocking {
            val sameFile = inTree(treeOf("primary:Docs"), "primary:Docs/new.md") // its folder's access is gone
            provider.held += picked
            rig.favorites.add(picked, "new.md", 9L)
            rig.storage.addRecent(RecentFile(sameFile, "new.md", 9L))

            assertTrue(rig.kept().foundAs(lost, picked))

            assertEquals(listOf(picked), rig.storage.recentFiles.first().map { it.uri })
        }

    @Test
    fun `the very same file picked again only needs its access`() = runBlocking {
        provider.docs["primary:Docs/old.md"] = Doc("old.md")

        assertTrue(rig.kept().foundAs(lost, lost))

        assertEquals(listOf(above, Favorite(lost, "old.md", 2L), below), rows())
        assertTrue(lost in provider.held)
    }

    @Test
    fun `a row removed while the picker was open is not put back`() = runBlocking {
        rig.favorites.remove(lost)

        rig.kept().foundAs(lost, picked)

        assertEquals(listOf(above, below), rows())
        assertFalse(picked in provider.held)
    }
}
