// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * S8-A139 T2: the favorites list reads back exactly as it was written (encode/decode round trip). Every
 * assertion reads `favorites.first()` AFTER a suspending write that has returned, so the DataStore write
 * is done before the read. Where a test builds several store instances they all share ONE DataStore;
 * no test reopens the file with a new DataStore, so a real process restart is not exercised here.
 */
@RunWith(RobolectricTestRunner::class)
class LocalFavoritesStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var dataStore: DataStore<Preferences>

    private val a = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AWork%2Fa.md")
    private val b = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AHome%2Fb.md")
    private val c = Uri.parse("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3D9")

    // S8-A147: file a.md as My folders reaches it, through the folder's tree grant (same document id as a).
    private val aInTree = Uri.parse(
        "content://com.android.externalstorage.documents/tree/primary%3AWork/document/primary%3AWork%2Fa.md",
    )

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        file = tempFolder.newFile("favorites_test.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
    }

    @After
    fun tearDown() {
        scope.cancelAndWait()
    }

    private fun store(): LocalFavoritesStore {
        val context: Context = ApplicationProvider.getApplicationContext()
        return LocalFavoritesStore(context, dataStore)
    }

    @Test
    fun `empty by default`() = runBlocking {
        assertEquals(emptyList<Favorite>(), store().favorites.first())
    }

    private val moved = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ANew%2Fb2.md")

    @Test
    fun `S8-A197 - a moved favorite keeps its place and its star date`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.add(c, "c.md", 3L)

        store.move(listOf(FileMove(b, moved, "b2.md")))

        assertEquals(
            listOf(Favorite(c, "c.md", 3L), Favorite(moved, "b2.md", 2L), Favorite(a, "a.md", 1L)),
            store.favorites.first(),
        )
    }

    @Test
    fun `S8-A197 - a file that is a favorite already keeps that row, and the moved one goes`() = runBlocking {
        val store = store()
        store.add(aInTree, "a.md", 1L)
        store.add(b, "b.md", 2L)

        store.move(listOf(FileMove(b, a, "other name.md"))) // a names the same file as aInTree

        assertEquals(listOf(Favorite(aInTree, "a.md", 1L)), store.favorites.first())
    }

    @Test
    fun `S8-A197 - the same file under a new URI, and a name alone, change the row in place`() = runBlocking {
        val store = store()
        store.add(aInTree, "a.md", 1L)
        store.add(b, "b.md", 2L)

        store.move(listOf(FileMove(aInTree, a, "a.md"), FileMove(b, b, "new.md")))

        assertEquals(listOf(Favorite(b, "new.md", 2L), Favorite(a, "a.md", 1L)), store.favorites.first())
    }

    @Test
    fun `S8-A197 - a file no longer starred is not starred by a move`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)

        store.move(listOf(FileMove(b, moved, "b2.md")))

        assertEquals(listOf(Favorite(a, "a.md", 1L)), store.favorites.first())
    }

    @Test
    fun `newest first, with no limit`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.add(c, "c.md", 3L)
        assertEquals(
            listOf(Favorite(c, "c.md", 3L), Favorite(b, "b.md", 2L), Favorite(a, "a.md", 1L)),
            store.favorites.first(),
        )

        // Far past any plausible cap (Recent's is 30): nothing is dropped, order holds.
        val many = 100
        repeat(many) { i -> store.add(Uri.parse("content://x/doc/$i"), "n$i", 10L + i) }
        val all = store.favorites.first()
        assertEquals(many + 3, all.size)
        assertEquals("n${many - 1}", all.first().name)
        assertEquals("a.md", all.last().name)
    }

    @Test
    fun `adding a starred uri again moves it to the top and updates it, once`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.add(a, "a-renamed.md", 5L)
        assertEquals(
            listOf(Favorite(a, "a-renamed.md", 5L), Favorite(b, "b.md", 2L)),
            store.favorites.first(),
        )
    }

    @Test
    fun `remove drops only that uri, and an unknown uri changes nothing`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.remove(c)
        assertEquals(listOf(Favorite(b, "b.md", 2L), Favorite(a, "a.md", 1L)), store.favorites.first())
        store.remove(b)
        assertEquals(listOf(Favorite(a, "a.md", 1L)), store.favorites.first())
        store.remove(a)
        assertEquals(emptyList<Favorite>(), store.favorites.first())
    }

    @Test
    fun `S8-A147 one file starred from the picker and from a folder is one favorite, newest kept`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.add(aInTree, "a.md", 3L)
        assertEquals(
            listOf(Favorite(aInTree, "a.md", 3L), Favorite(b, "b.md", 2L)),
            store.favorites.first(),
        )
    }

    @Test
    fun `S8-A147 removing through the other URI of the same file un-stars it`() = runBlocking {
        val store = store()
        store.add(a, "a.md", 1L)
        store.add(b, "b.md", 2L)
        store.remove(aInTree)
        assertEquals(listOf(Favorite(b, "b.md", 2L)), store.favorites.first())
    }

    @Test
    fun `S8-A147 a list saved with the file twice reads it once, the newest, and keeps the rest`() = runBlocking {
        fun record(uri: Uri, name: String, at: Long) = "${Uri.encode(uri.toString())}\t${Uri.encode(name)}\t$at"
        val raw = listOf(record(aInTree, "a.md", 3L), record(b, "b.md", 2L), record(a, "a.md", 1L)).joinToString("\n")
        dataStore.edit { it[stringPreferencesKey("records")] = raw }
        assertEquals(
            listOf(Favorite(aInTree, "a.md", 3L), Favorite(b, "b.md", 2L)),
            store().favorites.first(),
        )
    }

    @Test
    fun `a name holding tabs and newlines round-trips through the same DataStore and splits no record`() = runBlocking {
        store().add(a, "a\tb\nc", 1L)
        store().add(b, "100% %41 plain", 2L)
        assertEquals(
            listOf(Favorite(b, "100% %41 plain", 2L), Favorite(a, "a\tb\nc", 1L)),
            store().favorites.first(),
        )
    }

    @Test
    fun `a corrupt record is dropped, not thrown, and its good neighbours stay`() = runBlocking {
        val good1 = "${Uri.encode(a.toString())}\t${Uri.encode("a.md")}\t1"
        val good2 = "${Uri.encode(b.toString())}\t${Uri.encode("b.md")}\t2"
        val tooFew = Uri.encode(c.toString())
        val notANumber = "${Uri.encode(c.toString())}\tname\tnot-a-number"
        val emptyUri = "\tname\t3"
        val tooMany = "x\ty\t4\tz"
        val raw = listOf(good1, tooFew, notANumber, emptyUri, tooMany, good2).joinToString("\n")
        dataStore.edit { it[stringPreferencesKey("records")] = raw }

        val store = store()
        assertEquals(listOf(Favorite(a, "a.md", 1L), Favorite(b, "b.md", 2L)), store.favorites.first())

        // The next write is not blocked by the bad records either.
        store.add(c, "c.md", 9L)
        assertEquals(
            listOf(Favorite(c, "c.md", 9L), Favorite(a, "a.md", 1L), Favorite(b, "b.md", 2L)),
            store.favorites.first(),
        )
    }

    @Test
    fun `a record that is nothing but garbage reads as empty`() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("records")] = "\u0000\u0000\n\t\t\n%" }
        assertEquals(emptyList<Favorite>(), store().favorites.first())
    }
}
