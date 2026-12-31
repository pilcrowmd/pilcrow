// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.storage.fileKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * S8-A197 (#58): the files the app remembers (Favorites, Recent, kept unsaved text), and moving what it
 * remembers to the place a file has now. Only the app's own lists change; no file is ever written.
 */
class KeptFiles(
    private val favorites: FavoritesStore,
    private val storage: StorageManager,
    private val files: FileRepository,
    private val drafts: DraftRepository,
    private val aliases: FileAliases = FileAliases.NONE,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _changes = MutableSharedFlow<List<FileMove>>(
        extraBufferCapacity = CHANGES_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * The files that have just moved in the lists; empty when only the access to some file changed. Kept
     * unsaved text goes along from here, where it is known which document is open (`KeptTextMover`).
     */
    val changes: SharedFlow<List<FileMove>> = _changes.asSharedFlow()

    /** Access to some file was taken or given back, and no list says so. */
    fun accessChanged() {
        _changes.tryEmit(emptyList())
    }

    /** Every file remembered, by the URI it is remembered under. */
    suspend fun remembered(): Set<Uri> = favorites.favorites.first().map { it.uri }.toSet() +
        storage.recentFiles.first().map { it.uri } +
        drafts.list().map { it.uri }.filterNot(NewNoteDraft::isOne)

    /** Whether [uri] still opens: the access to it is held and its provider has the file. */
    suspend fun opens(uri: Uri): Boolean = withContext(ioDispatcher) {
        files.hasPersistedPermission(uri) && files.checkFile(uri) is FileCheck.Present
    }

    /** Whether [uri] is lost for sure: its access is gone, or its provider says there is no such file. */
    suspend fun isLost(uri: Uri): Boolean = withContext(ioDispatcher) {
        !files.hasPersistedPermission(uri) || isGone(uri)
    }

    /** Whether the provider of [uri] says there is no such file or folder. No answer at all is not that. */
    suspend fun isGone(uri: Uri): Boolean = files.checkFile(uri) == FileCheck.Missing

    /**
     * Each file of [moves] is at its new place from here on, in Favorites and in everything kept per file.
     * One whose new place has a row in Favorites or Recent already, under whatever URI, becomes that one, and
     * that row stays. A row for it that does not open takes the URI that does, so no list keeps a dead one.
     *
     * @throws IOException when a list cannot be written; what is already moved stays moved.
     */
    suspend fun move(moves: List<FileMove>) = withContext(ioDispatcher) {
        if (moves.isEmpty()) return@withContext accessChanged()
        val moving = moves.mapTo(HashSet()) { it.from }
        val others = favorites.favorites.first().map { it.uri }.filterNot { it in moving }
        val starred = FavoriteSet(others, aliases::aliasesOf)
        val recent = FavoriteSet(
            storage.recentFiles.first().map { it.uri }.filterNot { it in moving },
            aliases::aliasesOf,
        )
        val renewed = mutableListOf<FileMove>()
        val placed = moves.map { move ->
            val knownAs = aliases.aliasesOf(move.to)
            val listed = (starred.starredAs(move.to, knownAs) + recent.starredAs(move.to, knownAs)).distinct()
            // Another row opens the file: go by its URI. One that is lost too takes the URI that opens.
            val (open, lost) = listed.partition { opens(it) }
            val to = open.firstOrNull() ?: move.to
            renewed += lost.map { FileMove(it, to, move.name) }
            move.copy(to = to)
        }
        if (renewed.isNotEmpty()) favorites.move(renewed)
        favorites.move(placed)
        storage.moveFiles(placed + renewed)
        _changes.tryEmit(placed + renewed)
        Unit
    }

    /**
     * The user showed that the lost file [old] is [picked]: it takes the place of [old] wherever that is
     * kept, also under another URI of the same file that is lost as well. The lasting access comes first;
     * false when it is refused, and then nothing changed, or when a list cannot be written.
     */
    suspend fun foundAs(old: Uri, picked: Uri): Boolean = withContext(ioDispatcher) {
        val heldBefore = files.hasPersistedPermission(picked)
        if (files.takePersistableUriPermission(picked).isFailure && !heldBefore) return@withContext false
        val written = try {
            val name = files.displayName(picked)
            val same = remembered().filter { it != old && it != picked && fileKey(it) == fileKey(old) && isLost(it) }
            move((listOf(old) + same).map { FileMove(it, picked, name) })
            true
        } catch (_: IOException) {
            false
        }
        // The file was listed under another URI, or nothing was written: the access just taken has no use.
        if (!heldBefore && picked !in remembered()) files.releasePersistableUriPermission(picked)
        written
    }

    private companion object {
        const val CHANGES_BUFFER = 16
    }
}
