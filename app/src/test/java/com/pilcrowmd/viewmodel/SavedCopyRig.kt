// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.SavedCopies
import com.pilcrowmd.repository.SavedCopyFileRepository
import com.pilcrowmd.repository.SavedCopyFiles
import com.pilcrowmd.repository.StatsAnswer
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.repository.decodeUtf8
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.PANEL_MAX_RECENTS
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileDescriptor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** S8-A210: the real preferences, saved copies, drafts and ViewModel in [folder], over fake other apps ([Lenders]). */
class SavedCopyRig(private val folder: File) {
    val lenders = Lenders()
    val folderChanges = MutableSharedFlow<Any?>(extraBufferCapacity = 1)

    /** Runs when a copy's bytes are written but the copy is not there yet. */
    @Volatile
    var fsync: (FileDescriptor) -> Unit = {}

    private val storageScope = CoroutineScope(Dispatchers.IO + Job())
    val storage = LocalStorageManager(
        ApplicationProvider.getApplicationContext(),
        newStore("saved_copy"),
        PANEL_MAX_RECENTS,
    )
    val files = SavedCopyFiles(folder) { fsync(it) }
    val repository = SavedCopyFileRepository(lenders, files)

    // Each copy gets a later time than the one before it, however fast they are written.
    private val clock = AtomicLong()
    val copies = SavedCopies(files, storage, repository, now = clock::incrementAndGet)
    val drafts = LocalDraftRepository(folder)

    val appInfo = object : AppInfo {
        override val versionName = "test"
    }

    fun newVm(): MarkdownViewModel {
        val parseHeadings = ParseMarkdownHeadingsUseCase()
        return MarkdownViewModel(
            repository = repository,
            storage = storage,
            parseHeadingsUseCase = parseHeadings,
            searchUseCase = SearchMarkdownUseCase(parseHeadings),
            pdfExporter = mockk(relaxed = true),
            appInfo = appInfo,
            drafts = drafts,
            changeCheck = OpenFileChangeCheck(answer = lenders::stats),
            folderChanges = folderChanges,
            savedCopies = copies,
        )
    }

    /** Its file is there from the start: DataStore throws at a read that falls together with the very first write. */
    fun newStore(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = storageScope) { File(folder, "$name.preferences_pb") }
            .also { store -> runBlocking { store.edit { it[booleanPreferencesKey("file_is_there")] = true } } }

    fun close() = storageScope.cancelAndWait()

    /** Other apps' files: [texts] can be read while they are in it; [lasting] are the ones the app may always read. */
    class Lenders : FileRepository {
        val texts = ConcurrentHashMap<Uri, ByteArray>()
        val lasting: MutableSet<Uri> = ConcurrentHashMap.newKeySet()
        val saved = CopyOnWriteArrayList<Uri>()

        /** Every address the check for changes by other apps has asked about. */
        val asked = CopyOnWriteArrayList<Uri>()

        fun stats(uri: Uri): StatsAnswer {
            asked += uri
            val size = texts[uri]?.size ?: return StatsAnswer.Unknown
            return StatsAnswer.Known(DocumentStats(lastModified = null, size = size.toLong()))
        }

        fun lend(uri: Uri, text: String) = texts.set(uri, text.toByteArray())

        /** What a read of a file that is not in [texts] says. */
        var refusal: Exception = SecurityException("the loan is over")

        override suspend fun readFile(uri: Uri): Result<FileText> =
            texts[uri]?.let { Result.success(decodeUtf8(it)) } ?: Result.failure(refusal)

        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> {
            saved += uri
            texts[uri] = content.toByteArray()
            return Result.success(Unit)
        }
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment.orEmpty()
        override fun hasPersistedPermission(uri: Uri) = uri in lasting
        override fun hasPersistedWritePermission(uri: Uri) = uri in lasting
        override suspend fun strandedSlots() = Result.success(emptyList<StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }
}
