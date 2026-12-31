// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * GitHub #53: "Code ligatures" defaults to ON, because the code font has always drawn them and an update must
 * not change how anybody's code looks. A choice of OFF survives a restart: a second [LocalStorageManager] over
 * the same file, opened after the first store's scope has ended, so the value can only come from disk.
 */
@RunWith(RobolectricTestRunner::class)
class CodeLigaturesPreferenceTest {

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
    fun `ligatures are ON by default`() = runBlocking {
        assertTrue(open(tempFolder.newFile("code_ligatures_default.preferences_pb")).codeLigatures.first())
    }

    @Test
    fun `the setting persists both ways`() = runBlocking {
        val storage = open(tempFolder.newFile("code_ligatures_both_ways.preferences_pb"))
        storage.setCodeLigatures(false)
        assertFalse(storage.codeLigatures.first())
        storage.setCodeLigatures(true)
        assertTrue(storage.codeLigatures.first())
    }

    @Test
    fun `OFF survives a restart`() = runBlocking {
        val file = tempFolder.newFile("code_ligatures_restart.preferences_pb")
        open(file).setCodeLigatures(false)

        scopes.single().coroutineContext[Job]!!.cancelAndJoin()

        assertFalse(open(file).codeLigatures.first())
    }
}
