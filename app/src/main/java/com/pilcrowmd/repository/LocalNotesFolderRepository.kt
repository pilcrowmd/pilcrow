// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.res.Resources
import android.net.Uri
import android.provider.DocumentsContract
import com.pilcrowmd.R
import com.pilcrowmd.domain.folders.ChildSource
import com.pilcrowmd.domain.folders.FolderLabels
import com.pilcrowmd.domain.folders.ListedChild
import com.pilcrowmd.domain.folders.NoteListing
import com.pilcrowmd.domain.folders.ParentHint
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.ReplacedFolder
import com.pilcrowmd.storage.StoredFolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * [NotesFolderRepository] over the Storage Access Framework, with the list kept in [store].
 *
 * Two picks are the same folder when they have the same provider and the same tree document ID,
 * whatever else differs in the URI (F1/P13). Every provider call runs on [ioDispatcher].
 * [resources] puts a folder's place into words when it is added (P15). [favorites]: removing a folder
 * also removes the favorites that only its grant opened (S8-A173, #54). [kept]: Find again takes what the
 * app remembers of the folder's files along (S8-A197, #58).
 */
@Suppress("TooManyFunctions") // implements NotesFolderRepository, one function per call
class LocalNotesFolderRepository(
    private val tree: DocumentTree,
    private val store: NotesFolderStore,
    private val resources: Resources,
    private val favorites: FavoritesStore,
    private val kept: KeptFiles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : NotesFolderRepository {

    // Add, remove and Find again each read the list and write it back.
    private val edits = Mutex()

    // Bumped on every listing, so availability is looked at again whenever the list is (on return
    // to the app, on refresh): a grant revoked meanwhile shows at once.
    private val grantChecks = MutableStateFlow(0)

    override val folders: Flow<List<NotesFolder>> = combine(store.folders, grantChecks) { stored, _ ->
        val grants = grants()
        stored.map { it.toNotesFolder(available = it.treeUri in grants) }
    }.flowOn(ioDispatcher)

    override suspend fun add(treeUri: Uri): AddFolderResult = withContext(ioDispatcher) {
        if (!DocumentsContract.isTreeUri(treeUri)) return@withContext AddFolderResult.NotAFolder
        edits.withLock {
            val current = store.folders.first()
            val at = current.indexOfFirst { sameFolder(it.treeUri, treeUri) }
            if (at >= 0) return@withLock AddFolderResult.AlreadyListed(renewIfLost(current, at, treeUri))
            val added = take(treeUri) ?: return@withLock AddFolderResult.PermissionRefused
            store.setFolders(current + added)
            AddFolderResult.Added(added.toNotesFolder(available = true))
        }
    }

    override suspend fun remove(treeUri: Uri) = withContext(ioDispatcher) {
        edits.withLock {
            store.setFolders(store.folders.first().filterNot { it.treeUri == treeUri })
            runCatching { tree.releaseTree(treeUri) }
            recheckGrants() // S8-A180: the list went out before the grant did, and Recent asks about both
            dropFavoritesOnlyIn(treeUri)
        }
    }

    /**
     * S8-A173 (#54): the favorites opened through [treeUri] (same provider and tree) that no grant still
     * held opens: neither one of their own nor another folder's on the same tree. Without the folder they
     * could only say "needs reopening". A favorite opened through the picker has a URI of its own and
     * stays, as does one whose grant is still held. Find again does not come here, so it drops none.
     * Grants that cannot be read drop none, and a favorites write that fails leaves the folder removed.
     */
    private suspend fun dropFavoritesOnlyIn(treeUri: Uri) {
        val held = runCatching { tree.persistedTrees() }.getOrNull() ?: return
        try {
            favorites.favorites.first()
                .filter { fav -> sameFolder(fav.uri, treeUri) }
                .filter { fav -> held.none { it == fav.uri || opensFolder(it, fav.uri) } }
                .forEach { favorites.remove(it.uri) }
        } catch (_: IOException) {
            // The folder is gone either way; a favorite left behind says "needs reopening", as before.
        }
    }

    // A grant on a whole folder (`tree/<id>`, no document part) of the same tree. A grant on one of its
    // documents opens that document only.
    private fun opensFolder(grant: Uri, uri: Uri): Boolean = grant.pathSegments.size == 2 && sameFolder(grant, uri)

    override suspend fun findAgain(old: Uri, picked: Uri): AddFolderResult = withContext(ioDispatcher) {
        if (!DocumentsContract.isTreeUri(picked)) return@withContext AddFolderResult.NotAFolder
        val result = edits.withLock {
            val current = store.folders.first()
            val at = current.indexOfFirst { it.treeUri == old }
            if (at < 0) return@withLock null
            current.withIndex().firstOrNull { it.index != at && sameFolder(it.value.treeUri, picked) }?.let {
                return@withLock AddFolderResult.AlreadyListed(it.value.toNotesFolder(it.value.treeUri in grants()))
            }
            val found = take(picked) ?: return@withLock AddFolderResult.PermissionRefused
            moveFilesOfReplaced() // one the app did not finish comes first
            // One write, so an app that ends right after it still knows which files to move, and whose access to
            // give back (UnusedGrants does, once no file needs the old folder).
            val replaced = store.replaced.first().filterNot { it.treeUri == old } + ReplacedFolder(old, picked)
            store.replaceFolder(current.toMutableList().also { it[at] = found }, picked, replaced)
            recheckGrants() // S8-A180: a folder found again under the same URI changes no list
            moveFilesOfReplaced()
            AddFolderResult.Added(found.toNotesFolder(available = true))
        }
        // The old folder is no longer listed: this is a plain add, and the folder gets the tick.
        result ?: add(picked).also { added ->
            when (added) {
                is AddFolderResult.Added -> store.setSelectedFolder(added.folder.treeUri)
                is AddFolderResult.AlreadyListed -> store.setSelectedFolder(added.folder.treeUri)
                else -> Unit
            }
        }
    }

    override suspend fun finishFindAgain() = withContext(ioDispatcher) { edits.withLock { moveFilesOfReplaced() } }

    /**
     * S8-A197 (#58): the files of each folder replaced and not yet done move to the same path in the folder
     * found, where that is a file; the others stay as they are. Can run again after it was cut short: what
     * has moved is no longer in the old folder. A list that cannot be written is left for the next start.
     */
    private suspend fun moveFilesOfReplaced() {
        for ((old, picked) in store.replaced.first()) {
            if (picked == null) continue
            try {
                kept.move(kept.remembered().mapNotNull { movedTo(it, old, picked) })
                val done = store.replaced.first().map { if (it.treeUri == old) it.copy(movingTo = null) else it }
                store.setReplaced(done)
            } catch (_: IOException) {
                // Still marked as moving.
            }
        }
    }

    /**
     * The move of the file [uri] from the folder [old] to [picked]; null when it stays. A file in the folder
     * that was opened with an access of its own (the file picker) moves only when it is lost.
     */
    private suspend fun movedTo(uri: Uri, old: Uri, picked: Uri): FileMove? {
        val places = placesIn(old, picked, uri)
        if (places.isEmpty() || (!isInTree(uri, old) && !kept.isLost(uri))) return null
        for (id in places) {
            val to = tree.documentUri(picked, id)
            val file = tree.documentAt(to)?.takeUnless { it.isFolder } ?: continue
            return FileMove(uri, to, file.name.ifEmpty { return null })
        }
        return null
    }

    override val replacedFolders: Flow<Set<Uri>> = store.replaced
        .map { list -> list.filter { it.movingTo == null }.mapTo(LinkedHashSet<Uri>()) { it.treeUri } }

    override suspend fun giveBackIfUnused(treeUri: Uri, open: Set<Uri>) = withContext(ioDispatcher) {
        edits.withLock {
            val listed = store.folders.first().any { it.treeUri == treeUri } // added again: its access is its own
            if (!listed && isNeeded(treeUri, open)) return@withLock
            // To the end from here: the caller watches the list written below, and its new value ends this call.
            withContext(NonCancellable) {
                if (!listed) runCatching { tree.releaseTree(treeUri) }
                try {
                    store.setReplaced(store.replaced.first().filterNot { it.treeUri == treeUri })
                } catch (_: IOException) {
                    // Looked at again the next time; giving back what is not held does nothing.
                }
                recheckGrants()
                kept.accessChanged()
            }
        }
    }

    private suspend fun isNeeded(treeUri: Uri, open: Set<Uri>): Boolean {
        if (open.any { isInTree(it, treeUri) }) return true
        val inFolder = kept.remembered().filter { isInTree(it, treeUri) }
        if (inFolder.isEmpty() || kept.isGone(tree.documentUri(treeUri, tree.rootId(treeUri)))) return false
        return inFolder.any { !kept.isLost(it) }
    }

    override fun recheckGrants() {
        grantChecks.update { it + 1 }
    }

    override suspend fun list(treeUri: Uri): FolderListing = withContext(ioDispatcher) {
        grantChecks.update { it + 1 }
        if (treeUri !in grants()) return@withContext FolderListing.Unavailable
        val rootId = runCatching { tree.rootId(treeUri) }.getOrNull()
            ?: return@withContext FolderListing.Unavailable
        val name = store.folders.first().firstOrNull { it.treeUri == treeUri }?.name ?: rootId
        val context = coroutineContext
        val answers = HashMap<String, List<ListedChild>>()
        val source = ChildSource { id ->
            listedChildren { tree.childrenOrNull(treeUri, id, waitWhileLoading = true) }?.also { answers[id] = it }
        }
        val root = NoteListing.build(rootId, name, source) { context.ensureActive() }
        root?.let { FolderListing.Listed(it, answers) } ?: FolderListing.Unavailable
    }

    override suspend fun isOutdated(treeUri: Uri, listing: FolderListing.Listed, folderIds: Set<String>): Boolean =
        withContext(ioDispatcher) {
            folderIds.any { id ->
                ensureActive()
                val now = listedChildren { tree.childrenIfComplete(treeUri, id) }
                now != null && NoteListing.differs(listing.answers[id], now)
            }
        }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a folder that cannot be read: nothing made
    override suspend fun createNote(treeUri: Uri, folderId: String, fileName: String): NewNoteResult =
        withContext(ioDispatcher) {
            if (!runCatching { tree.canWrite(treeUri) }.getOrDefault(false)) return@withContext NewNoteResult.ReadOnly
            val names = try {
                tree.childrenOrNull(treeUri, folderId, waitWhileLoading = true)?.map { it.name }
            } catch (e: Exception) {
                null
            } ?: return@withContext NewNoteResult.Failed
            if (names.any { it.equals(fileName, ignoreCase = true) }) return@withContext NewNoteResult.NameTaken
            // Waiting on a cloud folder can be long; a create no longer wanted is never made.
            ensureActive()
            val created = tree.createDocument(treeUri, folderId, NOTE_MIME_TYPE, fileName)
                ?: return@withContext NewNoteResult.Failed
            if (tree.describe(created)?.name == fileName) return@withContext NewNoteResult.Created(created)
            // Safeguard 1: not the file asked for (or it cannot be told), so it goes again.
            tree.deleteDocument(created)
            NewNoteResult.Failed
        }

    override fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit> = callbackFlow {
        val handles = CopyOnWriteArrayList<AutoCloseable>()
        try {
            withContext(ioDispatcher) {
                for (id in folderIds) {
                    runCatching { tree.watch(treeUri, id) { trySend(Unit) } }.getOrNull()?.let(handles::add)
                }
            }
            awaitClose()
        } finally {
            // Closing gives the open listings back to the provider; it must happen even when cancelled.
            withContext(NonCancellable + ioDispatcher) { handles.forEach { runCatching { it.close() } } }
        }
    }

    override fun noteUri(treeUri: Uri, documentId: String): Uri = tree.documentUri(treeUri, documentId)

    override fun documentIdOf(documentUri: Uri): String? = runCatching {
        DocumentsContract.getDocumentId(documentUri)
    }.getOrNull()

    override suspend fun noteStats(documentUri: Uri): DocumentStats? = withContext(ioDispatcher) {
        tree.documentStats(documentUri)
    }

    override suspend fun noteAnswer(documentUri: Uri): StatsAnswer = withContext(ioDispatcher) {
        tree.documentAnswer(documentUri)
    }

    // Provider failures arrive as several exception types; any of them means "could not be read".
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun listedChildren(read: () -> List<TreeChild>?): List<ListedChild>? = try {
        read()?.map {
            ListedChild(it.documentId, it.name, it.isFolder, it.lastModified, it.size)
        }
    } catch (e: Exception) {
        null
    }

    /**
     * The listed folder at [at], picked again as [picked]. When its grant is gone, the fresh one from
     * this pick is kept, under the picked URI, so the folder is available again in the same place.
     */
    @Suppress("SwallowedException") // a refused grant leaves the entry as it was: unavailable
    private suspend fun renewIfLost(current: List<StoredFolder>, at: Int, picked: Uri): NotesFolder {
        val listed = current[at]
        if (listed.treeUri in grants()) return listed.toNotesFolder(available = true)
        try {
            tree.takeTreeReadWrite(picked)
        } catch (e: SecurityException) {
            return listed.toNotesFolder(available = false)
        }
        val renewed = listed.copy(treeUri = picked)
        store.setFolders(current.toMutableList().also { it[at] = renewed })
        // The same URI picked again leaves the stored list as it was, so nothing else would say the
        // folder is available again.
        recheckGrants()
        return renewed.toNotesFolder(available = true)
    }

    /** Takes the grant on [treeUri] and describes the folder; null when Android refuses the grant. */
    @Suppress("SwallowedException") // the refusal is the answer, reported as PermissionRefused
    private fun take(treeUri: Uri): StoredFolder? {
        try {
            tree.takeTreeReadWrite(treeUri)
        } catch (e: SecurityException) {
            return null
        }
        val rootId = tree.rootId(treeUri)
        val authority = treeUri.authority
        val name = tree.displayName(treeUri, rootId)
            ?: rootId.substringAfterLast('/').substringAfter(':').ifEmpty { rootId }
        val parentHint = when (val hint = FolderLabels.parentHintFromDocumentId(authority, rootId)) {
            is ParentHint.Named -> hint.name
            ParentHint.InternalStorage -> resources.getString(R.string.folder_source_internal)
            ParentHint.SdCard -> resources.getString(R.string.folder_source_sd)
            // Section 6: only another app's folder is named after the app ("Notes - Drive").
            ParentHint.Unknown ->
                authority?.takeIf { it != DocumentFolders.EXTERNAL_STORAGE }?.let { tree.providerLabel(it) }
        }
        return StoredFolder(treeUri, name, parentHint)
    }

    private fun StoredFolder.toNotesFolder(available: Boolean) =
        NotesFolder(treeUri, name, parentHint, available, storageOf(treeUri), available && tree.canWrite(treeUri))

    /** S8-A143 T7: the storage [treeUri] is on, in words; the source app's name for another app's folder. */
    private fun storageOf(treeUri: Uri): String? {
        val rootId = runCatching { tree.rootId(treeUri) }.getOrNull() ?: return null
        return when (FolderLabels.storageHint(treeUri.authority, rootId)) {
            ParentHint.InternalStorage -> resources.getString(R.string.folder_source_internal)
            ParentHint.SdCard -> resources.getString(R.string.folder_source_sd)
            else -> treeUri.authority?.takeIf { it != DocumentFolders.EXTERNAL_STORAGE }?.let(tree::providerLabel)
        }
    }

    private fun sameFolder(a: Uri, b: Uri): Boolean = a.authority == b.authority &&
        runCatching { tree.rootId(a) == tree.rootId(b) }.getOrDefault(false)

    private fun grants(): Set<Uri> = runCatching { tree.persistedTrees().toSet() }.getOrDefault(emptySet())
}

/** S8-A143 T9: the type a new note is made with; the name carries the `.md`. */
private const val NOTE_MIME_TYPE = "text/markdown"
