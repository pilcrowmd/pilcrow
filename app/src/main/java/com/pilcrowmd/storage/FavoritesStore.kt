// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.net.Uri
import kotlinx.coroutines.flow.Flow

/** A starred file as remembered: where it is, what it was called when starred, and when. */
data class Favorite(val uri: Uri, val name: String, val addedAt: Long)

/**
 * S8-A147: the starred files, matched by file ([fileKey]), not by URI: a file starred through the
 * picker is in it when asked with its My folders URI, and the other way round. S8-A149: also when
 * the two URIs come from different providers, through each favorite's [aliases] and the asked URI's
 * own [mediaKey].
 */
class FavoriteSet(uris: Collection<Uri>, aliases: (Uri) -> Set<String> = { emptySet() }) {
    // Each stored URI with every key it is known by. A list saved before S8-A149 can hold one file
    // under two providers' URIs; both are kept here, so one un-star can remove both.
    private val starred: Map<Uri, Set<String>> =
        uris.associateWith { uri -> (listOfNotNull(fileKey(uri), mediaKey(uri)) + aliases(uri)).toSet() }

    operator fun contains(uri: Uri): Boolean = starredAs(uri).isNotEmpty()

    /** Every URI the file [uri] names was starred under; empty when it is not starred. */
    fun starredAs(uri: Uri): List<Uri> = starredAs(uri, emptySet())

    /** The same, when the file [uri] names is also [knownAs] those keys ([FileAliases]). */
    fun starredAs(uri: Uri, knownAs: Set<String>): List<Uri> {
        val asked = listOfNotNull(fileKey(uri), mediaKey(uri)) + knownAs
        return starred.filterValues { keys -> asked.any { it in keys } }.keys.toList()
    }

    override fun equals(other: Any?): Boolean = other is FavoriteSet && other.starred == starred

    override fun hashCode(): Int = starred.hashCode()

    companion object {
        val EMPTY = FavoriteSet(emptyList())
    }
}

/**
 * S8-A139 T2: the files the user starred (file-panel spec, Favorites tab). Kept apart from
 * [StorageManager] and [NotesFolderStore] in its own preferences file.
 *
 * Grants: this store only remembers; it never takes or releases a persistable URI grant. The caller
 * takes the grant through `FileRepository.takePersistableUriPermission` before [add], as an open does
 * for recents. Removing a favorite must NOT release the grant: recents or the open document may use
 * the same URI, and the grant cap makes a wrongly kept grant cheaper than a wrongly dropped one.
 * Whether a grant is still referenced is a separate rule, decided where the lists meet (`UnusedGrants`).
 */
interface FavoritesStore {
    /** The favorites, newest first, one per file ([fileKey]). No limit. */
    val favorites: Flow<List<Favorite>>

    /**
     * Star [uri]. Already starred, under this URI or another URI of the same file ([fileKey]): it moves
     * to the top and takes this [uri], [name] and [addedAt]; the file is never in the list twice.
     */
    suspend fun add(uri: Uri, name: String, addedAt: Long)

    /**
     * Un-star the file [uri] names, under whichever of its URIs it was starred ([fileKey]). Not starred:
     * nothing happens. Never touches the file or its grant.
     */
    suspend fun remove(uri: Uri)

    /**
     * S8-A197 (#58): each moved favorite takes its new URI and name in one write, all together. Its place in
     * the list and its star date stay. When the file is a favorite already, the moved row goes and the
     * other stays. A favorite not in the list (any more) is not added.
     */
    suspend fun move(moves: List<FileMove>)
}
