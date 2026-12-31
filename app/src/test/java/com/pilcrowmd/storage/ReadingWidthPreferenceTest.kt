// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.ReadingWidth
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

/** S8-A159: the tablet reader's Reading width is Medium until chosen, and keeps what was chosen. */
@RunWith(RobolectricTestRunner::class)
class ReadingWidthPreferenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storage: LocalStorageManager
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(Dispatchers.IO + Job())
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            tempFolder.newFile("reading_width_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        scope.cancelAndWait()
    }

    @Test
    fun `medium is the default`() = runBlocking {
        assertEquals(ReadingWidth.MEDIUM, storage.readingWidth.first())
    }

    @Test
    fun `every choice persists`() = runBlocking {
        for (width in listOf(ReadingWidth.NARROW, ReadingWidth.WIDE, ReadingWidth.MEDIUM)) {
            storage.setReadingWidth(width)
            assertEquals(width, storage.readingWidth.first())
        }
    }

    @Test
    fun `an unknown stored value reads as the default`() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("reading_width")] = "HUGE" }
        assertEquals(ReadingWidth.MEDIUM, storage.readingWidth.first())
    }
}
