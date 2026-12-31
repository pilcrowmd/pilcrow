// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * One entry of a folder, as the documents provider lists it. [size] and [lastModified] are null
 * when the provider does not know them.
 */
data class TreeChild(
    val documentId: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long? = null,
    val lastModified: Long? = null,
)

/** A note's name and, when its provider reports it, its size in bytes. */
data class NoteFile(val name: String, val size: Long?)

/**
 * The few Storage Access Framework calls folder access needs, kept apart so the path rules in
 * [LocalFolderAccessRepository] can be tested without a documents provider.
 */
@Suppress("TooManyFunctions") // one call per SAF operation; the notes folders (M-162b) need eight more
interface DocumentTree {
    /** Persisted folder grants with read access. */
    fun persistedTrees(): List<Uri>

    fun takeTree(treeUri: Uri)

    /** Document IDs from the root of [treeUri] down to [documentId], or null when it is not inside. */
    fun pathFromRoot(treeUri: Uri, documentId: String): List<String>?

    fun children(treeUri: Uri, folderId: String): List<TreeChild>

    /**
     * The folder's entries, or null when the provider could not list it. With [waitWhileLoading], a
     * provider still loading the folder is given time to finish (the notes list); without it, its
     * first answer is used (picture lookup, unchanged).
     */
    fun childrenOrNull(treeUri: Uri, folderId: String, waitWhileLoading: Boolean = false): List<TreeChild>?

    /**
     * S8-A212: the folder's entries if the provider has them all now. Null, with no waiting, while it is still
     * loading them: it tells of the rest itself ([watch]).
     */
    fun childrenIfComplete(treeUri: Uri, folderId: String): List<TreeChild>? = childrenOrNull(treeUri, folderId)

    /**
     * S8-A213: as [childrenOrNull] with no waiting, but without dates and sizes, for looking a name up. The
     * provider reads those from every file: 1,000 files took 1.8 s without them and 3.4 s with (Android 11).
     */
    fun childNamesOrNull(treeUri: Uri, folderId: String): List<TreeChild>? = childrenOrNull(treeUri, folderId)

    fun documentUri(treeUri: Uri, documentId: String): Uri

    /** The name and size of any openable [uri], or null when it has no readable name. */
    fun describe(uri: Uri): NoteFile?

    /** The document ID of [treeUri]'s top folder. */
    fun rootId(treeUri: Uri): String

    /**
     * M-162b: keep read AND write access to a notes folder across restarts, so a note opened from it
     * can be saved by the existing save path; read only when the provider will not grant write.
     */
    fun takeTreeReadWrite(treeUri: Uri)

    /** Give back the persisted grant on [treeUri], with exactly the access Android holds for it. */
    fun releaseTree(treeUri: Uri)

    /** The document's display name, or null when the provider does not give one. */
    fun displayName(treeUri: Uri, documentId: String): String?

    /** The name of the app behind [authority] ("Drive"), or null when it is not known. */
    fun providerLabel(authority: String): String?

    /**
     * Calls [onChange] when the provider reports a change in the folder [folderId], until closed.
     * Android's FileSystemProvider watches a directory only while a listing of it is open, so the
     * listing stays open until then. A provider that cannot be watched gives a handle that does nothing.
     */
    fun watch(treeUri: Uri, folderId: String, onChange: () -> Unit): AutoCloseable

    /** S8-A197: the file or folder [documentUri] names now; null when there is none, or no answer. */
    fun documentAt(documentUri: Uri): TreeChild? = null

    /** One document's date and size, in one query (M4); null when the provider does not answer. */
    fun documentStats(documentUri: Uri): DocumentStats?

    /**
     * S8-A90: [documentStats], but telling a document the provider says is gone from one it did not
     * answer about (offline, slow, refused). Only the first is a delete.
     */
    fun documentAnswer(documentUri: Uri): StatsAnswer =
        documentStats(documentUri)?.let { StatsAnswer.Known(it) } ?: StatsAnswer.Unknown

    /** S8-A143 T9: whether the kept grant on [treeUri] includes write (a read-only provider's does not). */
    fun canWrite(treeUri: Uri): Boolean = false

    /**
     * S8-A143 T9: a new, empty document [displayName] of type [mimeType] in the folder [parentId] of
     * [treeUri]. Its URI, or null when the provider made none. The provider may change the name.
     */
    fun createDocument(treeUri: Uri, parentId: String, mimeType: String, displayName: String): Uri? = null

    /** S8-A143 T9: deletes [documentUri]; false when the provider did not. */
    fun deleteDocument(documentUri: Uri): Boolean = false
}

/** A document's last-modified time and size; each null when the provider does not give it. */
data class DocumentStats(val lastModified: Long?, val size: Long?)

/** S8-A90: what the provider said about one document. */
sealed interface StatsAnswer {
    /** Its date and size. */
    data class Known(val stats: DocumentStats) : StatsAnswer

    /** The provider says there is no such document: it was deleted. */
    data object Gone : StatsAnswer

    /** No answer either way: offline, slow, refused, or no row-level reply. Not a delete. */
    data object Unknown : StatsAnswer
}

/** [DocumentTree] over the real content resolver. */
@Suppress("TooManyFunctions") // implements DocumentTree, one function per call
class ProviderDocumentTree(
    private val resolver: ContentResolver,
    private val packageManager: PackageManager,
    // How long to wait for a provider still loading a folder (see childrenOrNull); short in tests.
    private val loadingWaitMs: Long = LOADING_WAIT_MS,
) : DocumentTree {

    override fun persistedTrees(): List<Uri> = resolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri }

    override fun takeTree(treeUri: Uri) {
        resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    override fun rootId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    /** Columns are found by name: a provider may leave out the ones it does not know (SIZE). */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // any provider failure means "no name"
    override fun describe(uri: Uri): NoteFile? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (!cursor.moveToFirst() || name < 0 || cursor.isNull(name)) return@use null
                NoteFile(
                    name = cursor.getString(name),
                    size = if (size < 0 || cursor.isNull(size)) null else cursor.getLong(size),
                )
            }?.takeIf { it.name.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    /**
     * `findDocumentPath` on a tree-based URI: the provider itself checks that the document is under
     * the tree, and throws when it is not, so a sibling folder can never pass.
     */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // "not inside" arrives as any of several
    override fun pathFromRoot(treeUri: Uri, documentId: String): List<String>? = try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        DocumentsContract.findDocumentPath(resolver, uri)?.path
    } catch (e: Exception) {
        null
    }

    override fun children(treeUri: Uri, folderId: String): List<TreeChild> = childrenOrNull(treeUri, folderId).orEmpty()

    /**
     * A cloud provider can answer before it has every entry, flagging the cursor with
     * [DocumentsContract.EXTRA_LOADING]. With waitWhileLoading, the cursor then stays open until the provider signals a
     * change (or [loadingWaitMs] passes), and the folder is asked again; after [MAX_LOADING_WAITS]
     * waits, what the provider has is used. Callers are on an IO thread, so blocking here is fine.
     */
    override fun childrenOrNull(treeUri: Uri, folderId: String, waitWhileLoading: Boolean): List<TreeChild>? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        var waitsLeft = if (waitWhileLoading) MAX_LOADING_WAITS else 0
        var children: List<TreeChild>? = null
        var loading = true
        while (loading) {
            val cursor = resolver.query(uri, childProjection, null, null, null) ?: return null
            cursor.use {
                loading = waitsLeft > 0 && it.isLoading()
                if (loading) {
                    it.awaitChange(loadingWaitMs)
                    waitsLeft--
                } else {
                    children = it.toChildren()
                }
            }
        }
        return children
    }

    override fun childrenIfComplete(treeUri: Uri, folderId: String): List<TreeChild>? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        val cursor = resolver.query(uri, childProjection, null, null, null) ?: return null
        return cursor.use { if (it.isLoading()) null else it.toChildren() }
    }

    override fun childNamesOrNull(treeUri: Uri, folderId: String): List<TreeChild>? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        return resolver.query(uri, nameProjection, null, null, null)?.use { it.toChildren() }
    }

    override fun documentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    @Suppress("SwallowedException") // the refusal of write is the answer: fall back to read
    override fun takeTreeReadWrite(treeUri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(treeUri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            // A read-only provider: keep what it does grant. If read is refused too, that throws.
            resolver.takePersistableUriPermission(treeUri, read)
        }
    }

    override fun releaseTree(treeUri: Uri) {
        val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == treeUri } ?: return
        var flags = 0
        if (grant.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (grant.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if (flags != 0) resolver.releasePersistableUriPermission(treeUri, flags)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways
    override fun displayName(treeUri: Uri, documentId: String): String? = try {
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways
    override fun providerLabel(authority: String): String? = try {
        packageManager.resolveContentProvider(authority, 0)?.loadLabel(packageManager)?.toString()
    } catch (e: Exception) {
        null
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways: no document
    override fun documentAt(documentUri: Uri): TreeChild? = try {
        resolver.query(documentUri, childProjection, null, null, null)?.use { it.toChildren() }?.firstOrNull()
            ?.takeUnless { saysNoFile(documentUri, it.lastModified, it.size) }
    } catch (e: Exception) {
        null
    }

    override fun watch(treeUri: Uri, folderId: String, onChange: () -> Unit): AutoCloseable {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val cursor = resolver.query(uri, projection, null, null, null) ?: return AutoCloseable {}
        val notify = onChange
        // No handler: the change arrives on a binder thread, and the caller only signals from it.
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) = notify()
        }
        cursor.registerContentObserver(observer)
        return AutoCloseable {
            cursor.unregisterContentObserver(observer)
            cursor.close()
        }
    }

    override fun canWrite(treeUri: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways: nothing made
    override fun createDocument(treeUri: Uri, parentId: String, mimeType: String, displayName: String): Uri? = try {
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        DocumentsContract.createDocument(resolver, parent, mimeType, displayName)
    } catch (e: Exception) {
        null
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways: not deleted
    override fun deleteDocument(documentUri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(resolver, documentUri)
    } catch (e: Exception) {
        false
    }

    override fun documentStats(documentUri: Uri): DocumentStats? =
        (documentAnswer(documentUri) as? StatsAnswer.Known)?.stats

    // A missing document: the provider throws FileNotFoundException, or answers with no row. Every
    // other failure (a provider that is offline or dead, a refused grant) says nothing about it.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    override fun documentAnswer(documentUri: Uri): StatsAnswer = try {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        resolver.query(documentUri, projection, null, null, null)?.use {
            if (!it.moveToFirst()) {
                StatsAnswer.Gone
            } else {
                StatsAnswer.Known(DocumentStats(it.longOrNull(0), it.longOrNull(1)))
            }
        } ?: StatsAnswer.Unknown
    } catch (e: FileNotFoundException) {
        StatsAnswer.Gone
    } catch (e: Exception) {
        StatsAnswer.Unknown
    }
}

/**
 * S8-A197 (F-3 of S8-A193): Downloads answers for a file it knows by its path (`raw:` IDs) with a row of no
 * date and size 0 once that path is empty, as java.io.File does. A real file there has a date, an empty one
 * too. Only those IDs: another provider may state no dates at all.
 */
internal fun saysNoFile(uri: Uri, lastModified: Long?, size: Long?): Boolean =
    uri.authority == DocumentFolders.DOWNLOADS &&
        runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()?.startsWith("raw:") == true &&
        (lastModified ?: 0L) == 0L &&
        (size ?: 0L) == 0L

private fun Cursor.longOrNull(column: Int): Long? = if (column < 0 || isNull(column)) null else getLong(column)

private val nameProjection = arrayOf(
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
)

private val childProjection = nameProjection + arrayOf(
    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    DocumentsContract.Document.COLUMN_SIZE,
)

private fun Cursor.isLoading(): Boolean = extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true

/** The rows of a cursor queried with [childProjection] or [nameProjection]. */
private fun Cursor.toChildren(): List<TreeChild> {
    val modified = getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
    val size = getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
    return buildList {
        while (moveToNext()) {
            add(
                TreeChild(
                    documentId = getString(0),
                    name = getString(1).orEmpty(),
                    isFolder = getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    lastModified = longOrNull(modified),
                    size = longOrNull(size),
                ),
            )
        }
    }
}

/** Blocks until the provider reports a change on this cursor, or [timeoutMs] passes. */
private fun Cursor.awaitChange(timeoutMs: Long) {
    val changed = CountDownLatch(1)
    val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) = changed.countDown()
    }
    registerContentObserver(observer)
    try {
        changed.await(timeoutMs, TimeUnit.MILLISECONDS)
    } finally {
        unregisterContentObserver(observer)
    }
}

private const val LOADING_WAIT_MS = 10_000L
private const val MAX_LOADING_WAITS = 2
