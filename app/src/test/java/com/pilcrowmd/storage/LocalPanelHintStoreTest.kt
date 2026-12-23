// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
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

/** S8-A152: the Recent swipe hint's flag starts unshown and, once marked, stays shown in a new store. */
@RunWith(RobolectricTestRunner::class)
class LocalPanelHintStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun theFlagStartsUnshownAndOnceMarkedSurvivesANewStore() = runBlocking {
        val file = tempFolder.newFile("panel_hints_test.preferences_pb")
        val first = CoroutineScope(Dispatchers.IO + Job())
        val store = LocalPanelHintStore(
            ApplicationProvider.getApplicationContext(),
            PreferenceDataStoreFactory.create(scope = first) { file },
        )
        assertEquals(false, store.swipeHintShown.first())
        store.markSwipeHintShown()
        assertEquals(true, store.swipeHintShown.first())
        first.coroutineContext[Job]!!.cancelAndJoin()

        // A later start: a fresh DataStore over the same file.
        val second = CoroutineScope(Dispatchers.IO + Job())
        val again = LocalPanelHintStore(
            ApplicationProvider.getApplicationContext(),
            PreferenceDataStoreFactory.create(scope = second) { file },
        )
        assertEquals(true, again.swipeHintShown.first())
        second.coroutineContext[Job]!!.cancelAndJoin()
    }

    /** S8-A174. The file already holds the swipe hint, as one written by 1.1.7 does: no button counts as tapped. */
    @Test
    fun eachTappedButtonIsKeptOnItsOwnAndSurvivesANewStore() = runBlocking {
        val file = tempFolder.newFile("panel_hints_buttons_test.preferences_pb")
        val first = CoroutineScope(Dispatchers.IO + Job())
        val store = LocalPanelHintStore(
            ApplicationProvider.getApplicationContext(),
            PreferenceDataStoreFactory.create(scope = first) { file },
        )
        store.markSwipeHintShown()
        assertEquals(emptySet<PanelButton>(), store.tappedButtons.first())
        store.markButtonTapped(PanelButton.OPEN_FILE)
        assertEquals(setOf(PanelButton.OPEN_FILE), store.tappedButtons.first())
        store.markButtonTapped(PanelButton.ADD_FOLDER)
        first.coroutineContext[Job]!!.cancelAndJoin()

        val second = CoroutineScope(Dispatchers.IO + Job())
        val again = LocalPanelHintStore(
            ApplicationProvider.getApplicationContext(),
            PreferenceDataStoreFactory.create(scope = second) { file },
        )
        assertEquals(setOf(PanelButton.OPEN_FILE, PanelButton.ADD_FOLDER), again.tappedButtons.first())
        second.coroutineContext[Job]!!.cancelAndJoin()
    }
}
