// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
        scope.cancel()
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
}
