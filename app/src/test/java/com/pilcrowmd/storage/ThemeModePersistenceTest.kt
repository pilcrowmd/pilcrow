// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * M-92: the AMOLED choice survives a restart through the existing storage abstraction — the theme is
 * stored by name, so a new [ThemeMode] needs no new mechanism. The "restart" is a second
 * [LocalStorageManager] over the same file, opened after the first store's scope has ended, so the
 * value can only come from disk.
 */
@RunWith(RobolectricTestRunner::class)
class ThemeModePersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    private fun open(file: File): LocalStorageManager {
        val context: Context = ApplicationProvider.getApplicationContext()
        val scope = CoroutineScope(Dispatchers.IO + Job()).also { scopes += it }
        return LocalStorageManager(context, PreferenceDataStoreFactory.create(scope = scope) { file })
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancelAndWait() }
    }

    @Test
    fun `AMOLED survives a restart`() = runBlocking {
        val file = tempFolder.newFile("theme_mode_test.preferences_pb")
        val first = open(file)
        first.setThemeMode(ThemeMode.AMOLED)
        assertEquals(ThemeMode.AMOLED, first.themeMode.first())

        scopes.single().coroutineContext[Job]!!.cancelAndJoin()

        assertEquals(ThemeMode.AMOLED, open(file).themeMode.first())
    }

    @Test
    fun `Follow system and the night theme survive a restart, and default to off and Dark`() = runBlocking {
        val file = tempFolder.newFile("follow_system_test.preferences_pb")
        val first = open(file)
        assertEquals(false, first.followSystemTheme.first())
        assertEquals(ThemeMode.DARK, first.nightTheme.first())
        first.setFollowSystemTheme(true)
        first.setNightTheme(ThemeMode.AMOLED)

        scopes.single().coroutineContext[Job]!!.cancelAndJoin()

        val second = open(file)
        assertEquals(true, second.followSystemTheme.first())
        assertEquals(ThemeMode.AMOLED, second.nightTheme.first())
    }

    @Test
    fun `picking a fixed theme turns Follow system off in the same write`() = runBlocking {
        val store = open(tempFolder.newFile("fixed_theme_test.preferences_pb"))
        store.setFollowSystemTheme(true)
        store.setThemeMode(ThemeMode.LIGHT)
        assertEquals(false, store.followSystemTheme.first())
        assertEquals(ThemeMode.LIGHT, store.themeMode.first())
    }

    @Test
    fun `Confirm before exit defaults to on and survives a restart`() = runBlocking {
        val file = tempFolder.newFile("confirm_exit_test.preferences_pb")
        val first = open(file)
        assertEquals(true, first.confirmExit.first())
        first.setConfirmExit(false)

        scopes.single().coroutineContext[Job]!!.cancelAndJoin()

        assertEquals(false, open(file).confirmExit.first())
    }
}
