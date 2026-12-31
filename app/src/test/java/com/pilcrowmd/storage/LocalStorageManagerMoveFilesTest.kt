// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A197 (#58): what is kept per file goes with a file that moved. */
@RunWith(RobolectricTestRunner::class)
class LocalStorageManagerMoveFilesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val storage by lazy {
        LocalStorageManager(
            ApplicationProvider.getApplicationContext(),
            PreferenceDataStoreFactory.create(scope = scope) { tempFolder.newFile("move.preferences_pb") },
        )
    }

    private val old = Uri.parse("content://p/document/old")
    private val new = Uri.parse("content://p/document/new")
    private val other = Uri.parse("content://p/document/other")
    private val move = listOf(FileMove(old, new, "new.md"))

    @After
    fun tearDown() = scope.cancelAndWait()

    @Test
    fun `a Recent row keeps its place and its time`() = runBlocking {
        storage.addRecent(RecentFile(old, "old.md", 1L))
        storage.addRecent(RecentFile(other, "other.md", 2L))

        storage.moveFiles(move)

        assertEquals(
            listOf(RecentFile(other, "other.md", 2L), RecentFile(new, "new.md", 1L)),
            storage.recentFiles.first(),
        )
    }

    @Test
    fun `a file in Recent already keeps its own row`() = runBlocking {
        storage.addRecent(RecentFile(new, "new.md", 1L))
        storage.addRecent(RecentFile(old, "old.md", 2L))

        storage.moveFiles(move)

        assertEquals(listOf(RecentFile(new, "new.md", 1L)), storage.recentFiles.first())
    }

    @Test
    fun `the reading position, the render mode and the last file go along`() = runBlocking {
        storage.saveScrollPosition(old, ScrollAnchor(7, 30))
        storage.saveScrollPosition(other, ScrollAnchor(1, 2))
        storage.setRenderModeOverride(old, RenderMode.PLAIN)
        storage.saveLastFileUri(old)

        storage.moveFiles(move)

        assertEquals(ScrollAnchor(7, 30), storage.getScrollPosition(new))
        assertEquals(mapOf(other to ScrollAnchor(1, 2), new to ScrollAnchor(7, 30)), storage.scrollPositions.first())
        assertEquals(RenderMode.PLAIN, storage.getRenderModeOverride(new))
        assertNull(storage.getRenderModeOverride(old))
        assertEquals(new, storage.lastFileUri.first())
    }

    @Test
    fun `a reading position the file has in its new place wins, and a name alone moves nothing`() = runBlocking {
        storage.saveScrollPosition(old, ScrollAnchor(7, 30))
        storage.saveScrollPosition(new, ScrollAnchor(3, 0))
        storage.saveScrollPosition(other, ScrollAnchor(1, 2))
        storage.saveLastFileUri(other)

        storage.moveFiles(move + FileMove(other, other, "renamed.md"))

        assertEquals(mapOf(new to ScrollAnchor(3, 0), other to ScrollAnchor(1, 2)), storage.scrollPositions.first())
        assertEquals(other, storage.lastFileUri.first())
    }
}
