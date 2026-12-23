// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.IOException

/** S8-A174: the file panel's buttons that show a label until they were tapped once. Stored by name. */
enum class PanelButton { NEW_FILE, OPEN_FILE, ADD_FOLDER, NEW_FILE_HERE }

/** S8-A152: the file panel's one-time hints. */
interface PanelHintStore {
    /** The swipe hint (S8-A154: on any tab) has been shown once; it never shows again. */
    val swipeHintShown: Flow<Boolean>

    suspend fun markSwipeHintShown()

    /** S8-A174: the buttons tapped at least once, on any start. None after an update from a version without this. */
    val tappedButtons: Flow<Set<PanelButton>>

    suspend fun markButtonTapped(button: PanelButton)

    companion object {
        /** No store: the hint counts as shown, so nothing ever shows it. */
        val NONE: PanelHintStore = object : PanelHintStore {
            override val swipeHintShown: Flow<Boolean> = flowOf(true)

            override suspend fun markSwipeHintShown() = Unit

            override val tappedButtons: Flow<Set<PanelButton>> = flowOf(emptySet())

            override suspend fun markButtonTapped(button: PanelButton) = Unit
        }
    }
}

// Process-singleton, like the other preferences stores: one DataStore per file per process.
private val Context.panelHintsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "panel_hints",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** [PanelHintStore] in its own Preferences DataStore file, `panel_hints`. */
class LocalPanelHintStore(
    context: Context,
    // Injected for tests (an ephemeral store per test); production uses the process singleton.
    private val dataStore: DataStore<Preferences> = context.applicationContext.panelHintsDataStore,
) : PanelHintStore {
    private val swipeHintKey = booleanPreferencesKey("recent_swipe_hint_shown")

    override val swipeHintShown: Flow<Boolean> =
        dataStore.data
            .map { it[swipeHintKey] ?: false }
            // A file that cannot be read: count the hint as shown. A hint is never worth a crash.
            .catch { if (it is IOException) emit(true) else throw it }
            .distinctUntilChanged()

    override suspend fun markSwipeHintShown() {
        try {
            dataStore.edit { it[swipeHintKey] = true }
        } catch (_: IOException) {
            // Not written: the hint may show once more on a later start. Nothing else depends on it.
        }
    }

    private val tappedButtonsKey = stringSetPreferencesKey("tapped_buttons")

    override val tappedButtons: Flow<Set<PanelButton>> =
        dataStore.data
            .map { stored ->
                val names = stored[tappedButtonsKey].orEmpty()
                PanelButton.entries.filterTo(mutableSetOf()) { it.name in names }.toSet()
            }
            // A file that cannot be read: the labels show, as before any tap.
            .catch { if (it is IOException) emit(emptySet()) else throw it }
            .distinctUntilChanged()

    override suspend fun markButtonTapped(button: PanelButton) {
        try {
            dataStore.edit { it[tappedButtonsKey] = it[tappedButtonsKey].orEmpty() + button.name }
        } catch (_: IOException) {
            // Not written: the label shows again on a later start, until the next tap.
        }
    }
}
