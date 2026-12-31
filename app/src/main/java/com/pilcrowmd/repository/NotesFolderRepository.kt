// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import com.pilcrowmd.domain.folders.FolderEntry
import com.pilcrowmd.domain.folders.ListedChild
import kotlinx.coroutines.flow.Flow

/**
 * An added notes folder. [available] is false once Android no longer lists a persisted read grant
 * for [treeUri] (revoked, or the source app is gone): the list shows it greyed, with Find again (F4).
 */
data class NotesFolder(
    val treeUri: Uri,
    val name: String,
    val parentHint: String?,
    val available: Boolean,
    /** S8-A143 T7: the storage the folder is on ("Internal storage", "SD card", "Drive"); null when unknown. */
    val storage: String? = null,
    /** S8-A143 T9: the kept grant includes write, so a new note can be made in the folder. */
    val writable: Boolean = false,
)

/** S8-A143 T9: what came of making a new note in a folder. */
sealed interface NewNoteResult {
    data class Created(val uri: Uri) : NewNoteResult

    /** A file of that name (in any capitalisation) is already in the folder. */
    data object NameTaken : NewNoteResult

    /** The folder's grant is read only. */
    data object ReadOnly : NewNoteResult

    /** The provider made no file, or not the one asked for (which was then deleted). */
    data object Failed : NewNoteResult
}

sealed interface AddFolderResult {
    data class Added(val folder: NotesFolder) : AddFolderResult

    /** F1/P13: the folder is in the list already; the existing entry gets the tick. */
    data class AlreadyListed(val folder: NotesFolder) : AddFolderResult

    /** F1/P7: the picker returned something that is not a folder. */
    data object NotAFolder : AddFolderResult

    /** Android would not keep access to the folder. */
    data object PermissionRefused : AddFolderResult
}

sealed interface FolderListing {
    /** [answers]: what the provider said of each folder read, by its ID, for [NotesFolderRepository.isOutdated]. */
    data class Listed(val root: FolderEntry, val answers: Map<String, List<ListedChild>> = emptyMap()) : FolderListing

    /** No grant, or the folder could not be read: never shown as an empty list (F4). */
    data object Unavailable : FolderListing
}

/**
 * M-162b: the notes folders the user added (spec section 2) and their notes (section 3). Read
 * only, but for one write (S8-A143 T9): [createNote] makes a new, empty note, and deletes it again
 * only when it is not the one asked for. Nothing here renames a file or deletes one the user has.
 */
@Suppress("TooManyFunctions") // one abstraction for the added folders; splitting it would split the grant logic
interface NotesFolderRepository : ReplacedFolders {
    /** The added folders in the order added, each with whether its grant still holds. */
    val folders: Flow<List<NotesFolder>>

    suspend fun add(treeUri: Uri): AddFolderResult

    /** F5: drops the folder from the list and gives back its grant. Never touches a file. */
    suspend fun remove(treeUri: Uri)

    /**
     * F4/P11: [picked] takes the place of [old] in the list, which keeps its position, and gets the
     * tick. Refused when [picked] is another folder already in the list. S8-A197 (#58): what the app
     * remembers of the files in [old] moves to the same path in [picked], where a file is there.
     */
    suspend fun findAgain(old: Uri, picked: Uri): AddFolderResult

    /** S8-A197: moves the files of a [findAgain] the app did not finish (it was ended), if there is one. */
    suspend fun finishFindAgain() {}

    /**
     * S8-A143 T7: look at each folder's grant again, so [folders] says at once which ones lost it.
     * A listing does this too; this is for when nothing gets listed.
     */
    fun recheckGrants()

    /**
     * S8-A143 T9: a new, empty note [fileName] in the folder [folderId] of [treeUri], off the main
     * thread. Refused when the grant is read only or a file of that name (in any capitalisation) is
     * already there. Safeguard 1: a file the provider makes under another name (one that appeared
     * meanwhile, or characters it does not take) is deleted again, so no file is left that the user
     * did not ask for.
     */
    suspend fun createNote(treeUri: Uri, folderId: String, fileName: String): NewNoteResult

    /** L1-L5, off the main thread (L7). */
    suspend fun list(treeUri: Uri): FolderListing

    /** L6: emits when any of the folders [folderIds] inside [treeUri] changes, while collected. */
    fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit>

    /**
     * S8-A212: whether the folders [folderIds] of [treeUri] now hold something other than [listing] says.
     * One query for each, for a folder nothing watched while it was closed. A folder that gives no answer is
     * not outdated.
     */
    suspend fun isOutdated(treeUri: Uri, listing: FolderListing.Listed, folderIds: Set<String>): Boolean = false

    /** The document URI the reader opens for the note [documentId] of the folder [treeUri]. */
    fun noteUri(treeUri: Uri, documentId: String): Uri

    /** The document ID [documentUri] names (tree-based or not), or null when it names no document. */
    fun documentIdOf(documentUri: Uri): String?

    /** The note's current date and size, off the main thread (M4); null when the provider cannot answer. */
    suspend fun noteStats(documentUri: Uri): DocumentStats?

    /** S8-A90: the open file's date and size, or whether the provider says it is gone ([StatsAnswer]). */
    suspend fun noteAnswer(documentUri: Uri): StatsAnswer =
        noteStats(documentUri)?.let { StatsAnswer.Known(it) } ?: StatsAnswer.Unknown
}
