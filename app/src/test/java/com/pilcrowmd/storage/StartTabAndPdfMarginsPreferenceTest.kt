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
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.ui.components.FilePanelTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A171: "PDF margins" and "Start tab" default to what every earlier version did, are read back by a new
 * process, and fall back to the default on a value this version does not know.
 */
@RunWith(RobolectricTestRunner::class)
class StartTabAndPdfMarginsPreferenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file by lazy { tempFolder.newFile("s8_a171.preferences_pb") }

    /** Runs [block] on a store of its own over the same file, closed after: one run of the app. */
    private fun run(block: suspend (LocalStorageManager, DataStore<Preferences>) -> Unit) = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        block(LocalStorageManager(context, store), store)
        job.cancelAndJoin()
    }

    @Test
    fun `the defaults are Recent and Normal`() = run { storage, _ ->
        assertEquals(StartTab.RECENT, storage.startTab.first())
        assertEquals(PdfMargins.NORMAL, storage.pdfMargins.first())
    }

    @Test
    fun `both choices survive a restart`() {
        run { storage, _ ->
            storage.setStartTab(StartTab.MY_FOLDERS)
            storage.setPdfMargins(PdfMargins.NARROW)
        }
        run { storage, _ ->
            assertEquals(StartTab.MY_FOLDERS, storage.startTab.first())
            assertEquals(PdfMargins.NARROW, storage.pdfMargins.first())
        }
    }

    @Test
    fun `an unknown stored value reads as the default`() = run { storage, store ->
        store.edit {
            it[stringPreferencesKey("start_tab")] = "STATISTICS"
            it[stringPreferencesKey("pdf_margins")] = "HUGE"
        }
        assertEquals(StartTab.RECENT, storage.startTab.first())
        assertEquals(PdfMargins.NORMAL, storage.pdfMargins.first())
    }

    /** The panel opens the tab by this name; a name it does not know would silently open Recent. */
    @Test
    fun `every start tab is a tab of the panel`() {
        assertEquals(FilePanelTab.entries.map { it.name }.toSet(), StartTab.entries.map { it.name }.toSet())
    }
}
