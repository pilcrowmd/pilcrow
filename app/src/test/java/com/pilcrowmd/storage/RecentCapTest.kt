// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A139 T3: the Recent list keeps at most `maxRecents` files, newest first, on the real DataStore.
 * One more add than the cap is made, so a list that grows past the cap, or is cut below it, fails.
 * Each add is awaited (a suspend call into DataStore) before the list is read, so no write is in
 * flight when `first()` subscribes.
 */
@RunWith(RobolectricTestRunner::class)
class RecentCapTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
    }

    @After
    fun tearDown() {
        scope.cancelAndWait()
    }

    private fun storage(maxRecents: Int?): LocalStorageManager {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            tempFolder.newFile("recent_cap_test.preferences_pb")
        }
        return if (maxRecents == null) {
            LocalStorageManager(context, dataStore)
        } else {
            LocalStorageManager(context, dataStore, maxRecents)
        }
    }

    private fun file(n: Int) = RecentFile(Uri.parse("content://test/f$n.md"), "f$n.md", n.toLong())

    private fun addThenRead(storage: LocalStorageManager, adds: Int): List<RecentFile> = runBlocking {
        (1..adds).forEach { storage.addRecent(file(it)) }
        storage.recentFiles.first()
    }

    /**
     * S8-A165 (F-06): a write to another preference (a scroll position, saved as the reader scrolls)
     * does not emit Recent again. The second add is the barrier: DataStore applies writes in order, so
     * once its list arrives the scroll write before it has been seen too.
     */
    @Test
    fun anUnrelatedWriteDoesNotEmitRecentAgain() = runBlocking {
        val storage = storage(maxRecents = null)
        storage.addRecent(file(1))
        val seen = java.util.Collections.synchronizedList(mutableListOf<List<RecentFile>>())
        val collector = scope.launch { storage.recentFiles.collect { seen += it } }
        withTimeout(AWAIT_MS) { while (seen.isEmpty()) delay(POLL_MS) }
        storage.saveScrollPosition(file(1).uri, ScrollAnchor(index = 3))
        storage.addRecent(file(2))
        withTimeout(AWAIT_MS) { while (seen.size < 2 || seen.last().size < 2) delay(POLL_MS) }
        collector.cancel()
        assertEquals("one list per change to Recent", listOf(1, 2), seen.map { it.size })
    }

    @Test
    fun aCapOf30KeepsThe30NewestFirst() {
        val kept = addThenRead(storage(30), adds = 31)
        assertEquals(30, kept.size)
        assertEquals("newest first", file(31), kept.first())
        assertEquals("the oldest of the 31 is dropped", file(2), kept.last())
    }

    @Test
    fun aCapOf8KeepsThe8NewestFirst() {
        val kept = addThenRead(storage(8), adds = 9)
        assertEquals(8, kept.size)
        assertEquals(file(9), kept.first())
        assertEquals(file(2), kept.last())
    }

    @Test
    fun withoutACapTheListKeeps8AsItAlwaysHas() {
        val kept = addThenRead(storage(null), adds = 9)
        assertEquals(8, kept.size)
        assertEquals(file(9), kept.first())
        assertEquals(file(2), kept.last())
    }

    @Test
    fun theCapIs30WithThePanelOnAnd8WithItOff() {
        assertEquals(30, recentCapFor(filePanel = true))
        assertEquals(8, recentCapFor(filePanel = false))
    }

    @Test
    fun aCapBelowOneIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { storage(0) }
        assertThrows(IllegalArgumentException::class.java) { storage(-1) }
    }

    // ── S8-A168 (F-18): names the record's own separators could break ──────────────────────────

    @Test
    fun aNameWithATabANewlineOrAPercentIsKept() = runBlocking {
        val names = listOf("a\tb.md", "a\nb.md", "100%.md", "50%25 off.md", "zażółć.md")
        val storage = storage(maxRecents = null)
        names.forEachIndexed { i, name -> storage.addRecent(RecentFile(file(i).uri, name, i.toLong())) }
        assertEquals(names.reversed(), storage.recentFiles.first().map { it.displayName })
    }

    /** Records written before the names were encoded: read as they are, also after the next write. */
    @Test
    fun recordsOfAnOlderVersionStillLoadWithAPercentInTheName() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            tempFolder.newFile("old_recents.preferences_pb")
        }
        dataStore.edit {
            it[stringPreferencesKey("recent_files")] =
                "content://test/f2.md\t50%25 off.md\t2\ncontent://test/f1.md\t100%.md\t1"
        }
        val storage = LocalStorageManager(context, dataStore)
        assertEquals(listOf("50%25 off.md", "100%.md"), storage.recentFiles.first().map { it.displayName })

        storage.addRecent(file(3))
        val after = storage.recentFiles.first()
        assertEquals(listOf("f3.md", "50%25 off.md", "100%.md"), after.map { it.displayName })
        assertEquals(listOf(3L, 2L, 1L), after.map { it.lastOpened })
    }

    private companion object {
        const val AWAIT_MS = 5_000L
        const val POLL_MS = 5L
    }
}
