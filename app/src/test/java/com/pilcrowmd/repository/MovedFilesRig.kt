// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.LocalFavoritesStore
import com.pilcrowmd.storage.LocalNotesFolderStore
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * S8-A197 (#58): one storage provider with its files and the access the app holds, and the app's real lists
 * over it. As on Android, a file answers only through a URI whose access is held, and through a folder only
 * when it is in that folder.
 */
internal class MovedFilesRig(private val temp: TemporaryFolder) {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun preferences(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { temp.newFile("$name.preferences_pb") }

    val provider = Provider()
    val folderStore = LocalNotesFolderStore(context, preferences("folders"))
    val favorites = LocalFavoritesStore(context, preferences("favorites"))
    val storage = LocalStorageManager(context, preferences("prefs"))
    val drafts = LocalDraftRepository(temp.newFolder("drafts"), scope)

    fun kept(
        aliases: FileAliases = FileAliases.NONE,
        favorites: FavoritesStore = this.favorites,
        storage: StorageManager = this.storage,
    ) = KeptFiles(favorites, storage, provider, drafts, aliases)

    fun folders(kept: KeptFiles = kept()) =
        LocalNotesFolderRepository(provider, folderStore, context.resources, favorites, kept)

    fun close() = scope.cancelAndWait()

    /** A file (or, with a null [text], a folder) and the folders whose access reaches it when IDs are no paths. */
    class Doc(val name: String, val text: String? = "", val parents: Set<String> = emptySet())

    class Provider :
        DocumentTree,
        FileRepository {
        val docs = ConcurrentHashMap<String, Doc>()
        val held: MutableSet<Uri> = ConcurrentHashMap.newKeySet()
        val log = CopyOnWriteArrayList<String>()
        var refuse = false
        var offline = false
        val silent: MutableSet<String> = ConcurrentHashMap.newKeySet() // IDs that get no answer

        private fun reaches(uri: Uri): Boolean {
            if (uri in held) return true
            if (!DocumentsContract.isTreeUri(uri)) return false
            val root = DocumentsContract.getTreeDocumentId(uri)
            if (held.none { it.authority == uri.authority && it == treeOf(root, uri.authority!!) }) return false
            val id = DocumentsContract.getDocumentId(uri)
            return id == root || id.startsWith("$root/") || root in docs[id]?.parents.orEmpty()
        }

        private fun docOf(uri: Uri): Doc? =
            if (!offline && reaches(uri)) docs[DocumentsContract.getDocumentId(uri)] else null

        override fun documentAt(documentUri: Uri): TreeChild? = docOf(documentUri)?.let {
            TreeChild(DocumentsContract.getDocumentId(documentUri), it.name, isFolder = it.text == null, size = 1L)
        }

        override suspend fun checkFile(uri: Uri): FileCheck = when {
            offline || DocumentsContract.getDocumentId(uri) in silent -> FileCheck.Unknown
            !reaches(uri) && !DocumentsContract.isTreeUri(uri) -> FileCheck.Unknown
            else -> docOf(uri)?.let { FileCheck.Present(1L, it.name) } ?: FileCheck.Missing
        }

        override suspend fun readFile(uri: Uri): Result<FileText> = docOf(uri)?.text
            ?.let { Result.success(FileText(it, isUtf8 = true)) } ?: Result.failure(IOException("no such file"))

        override suspend fun displayName(uri: Uri): String = docOf(uri)?.name ?: uri.lastPathSegment.orEmpty()

        override fun hasPersistedPermission(uri: Uri): Boolean = uri in held ||
            (DocumentsContract.isTreeUri(uri) && held.any { isInTree(uri, it) && it.pathSegments.size == 2 })

        override fun hasPersistedWritePermission(uri: Uri) = hasPersistedPermission(uri)

        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> {
            if (refuse) return Result.failure(SecurityException("refused"))
            log += "take"
            held += uri
            return Result.success(Unit)
        }

        override suspend fun releasePersistableUriPermission(uri: Uri) {
            log += "release"
            held -= uri
        }

        override fun takeTreeReadWrite(treeUri: Uri) {
            if (refuse) throw SecurityException("refused")
            held += treeUri
        }

        override fun releaseTree(treeUri: Uri) {
            held -= treeUri
        }

        override fun persistedTrees() = held.filter { DocumentsContract.isTreeUri(it) }
        override fun canWrite(treeUri: Uri) = treeUri in held
        override fun documentUri(treeUri: Uri, documentId: String): Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        override fun rootId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)
        override fun displayName(treeUri: Uri, documentId: String): String? = null
        override fun providerLabel(authority: String): String? = null

        override suspend fun strandedSlots() = Result.success(emptyList<StrandedSlot>())
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = error("no file may be written")
        override suspend fun recoverPendingSaves() = error("unused")
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = error("unused")
        override suspend fun discardSlot(key: String) = error("unused")
        override fun takeTree(treeUri: Uri) = error("unused")
        override fun pathFromRoot(treeUri: Uri, documentId: String) = error("unused")
        override fun children(treeUri: Uri, folderId: String) = error("unused")
        override fun childrenOrNull(treeUri: Uri, folderId: String, waitWhileLoading: Boolean) = error("unused")
        override fun describe(uri: Uri) = error("unused")
        override fun watch(treeUri: Uri, folderId: String, onChange: () -> Unit) = error("unused")
        override fun documentStats(documentUri: Uri) = error("unused")
    }

    companion object {
        const val STORAGE = "com.android.externalstorage.documents"

        fun treeOf(documentId: String, authority: String = STORAGE): Uri =
            DocumentsContract.buildTreeDocumentUri(authority, documentId)

        fun fileOf(documentId: String, authority: String = STORAGE): Uri =
            DocumentsContract.buildDocumentUri(authority, documentId)

        fun inTree(tree: Uri, documentId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
    }
}
