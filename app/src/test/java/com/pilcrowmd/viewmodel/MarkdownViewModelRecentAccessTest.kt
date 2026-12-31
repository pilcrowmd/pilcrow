// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.RecentFile
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * S8-A180 item 10: a Recent row says whether its file can still be opened. For a file in one of My folders
 * that hangs on the folder's grant, so the rows are asked about again when a folder comes or goes, though
 * the Recent list itself does not change.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelRecentAccessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val vmStore = ViewModelStore()
    private val revoked = java.util.concurrent.ConcurrentHashMap.newKeySet<Uri>()
    private val folderChanges = MutableStateFlow(0)
    private lateinit var context: Context
    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("recent_access_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    private inner class FakeRepo : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText("# note\n", isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = uri !in revoked
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private fun newViewModel(): MarkdownViewModel {
        val parseHeadings = ParseMarkdownHeadingsUseCase()
        val vm = MarkdownViewModel(
            repository = FakeRepo(),
            storage = storage,
            parseHeadingsUseCase = parseHeadings,
            searchUseCase = SearchMarkdownUseCase(parseHeadings),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
            folderChanges = folderChanges,
        )
        vmStore.put("vm", vm)
        return vm
    }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(POLL_MS)
        }
        assertEquals(message, expected, actual())
    }

    private val inFolder = Uri.parse("content://test/tree/notes/document/a.md")
    private val picked = Uri.parse("content://test/document/b.md")

    /** Each Recent row's file and whether it can still be opened, newest first. */
    private fun MarkdownViewModel.rows() = recentFiles.value.map { it.uri to it.available }

    @Test
    fun aRowFollowsItsFolderComingAndGoingWithTheListUnchanged() = runBlocking {
        storage.addRecent(RecentFile(picked, "b.md", 1L))
        storage.addRecent(RecentFile(inFolder, "a.md", 2L))
        val vm = newViewModel()
        awaitValue(listOf(inFolder to true, picked to true), "both files open") { vm.rows() }

        revoked += inFolder // the folder was removed, and its grant with it
        folderChanges.value++
        awaitValue(listOf(inFolder to false, picked to true), "the folder's file needs reopening") { vm.rows() }

        revoked -= inFolder // and found again
        folderChanges.value++
        awaitValue(listOf(inFolder to true, picked to true), "it opens again") { vm.rows() }
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
