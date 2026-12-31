// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// Process-singleton, like the other preferences stores: one DataStore per file per process.
private val Context.favoritesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "favorites",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** [FavoritesStore] in its own Preferences DataStore file, `favorites`. */
class LocalFavoritesStore(
    context: Context,
    // Injected for tests (an ephemeral store per test); production uses the process singleton.
    private val dataStore: DataStore<Preferences> = context.applicationContext.favoritesDataStore,
) : FavoritesStore {

    private val recordsKey = stringPreferencesKey("records")

    // Tab separates fields, newline separates records. Each field is percent-encoded, so a name
    // holding a tab or a newline round-trips exactly and can never split a record.
    private val fieldSep = "\t"
    private val recordSep = "\n"
    private val fieldCount = 3 // uri, name, addedAt

    // The stored order IS the display order: newest first.
    override val favorites: Flow<List<Favorite>> =
        dataStore.data.map { decode(it[recordsKey]) }.distinctUntilChanged()

    override suspend fun add(uri: Uri, name: String, addedAt: Long) {
        dataStore.edit { prefs ->
            val key = fileKey(uri)
            val rest = decode(prefs[recordsKey]).filterNot { fileKey(it.uri) == key }
            prefs[recordsKey] = encode(listOf(Favorite(uri, name, addedAt)) + rest)
        }
    }

    override suspend fun remove(uri: Uri) {
        dataStore.edit { prefs ->
            val key = fileKey(uri)
            val current = decode(prefs[recordsKey])
            val rest = current.filterNot { fileKey(it.uri) == key }
            if (rest.size == current.size) return@edit
            if (rest.isEmpty()) prefs.remove(recordsKey) else prefs[recordsKey] = encode(rest)
        }
    }

    override suspend fun move(moves: List<FileMove>) {
        dataStore.edit { prefs ->
            val current = decode(prefs[recordsKey])
            val moved = current.withMoved(moves, { it.uri }) { row, move -> row.copy(uri = move.to, name = move.name) }
            if (moved != current) prefs[recordsKey] = encode(moved)
        }
    }

    private fun encode(list: List<Favorite>): String = list.joinToString(recordSep) { favorite ->
        listOf(favorite.uri.toString(), favorite.name, favorite.addedAt.toString())
            .joinToString(fieldSep) { Uri.encode(it) }
    }

    // A record that does not parse is dropped, never thrown: one bad record must not hide the rest.
    // S8-A147: a list saved before files were matched by [fileKey] can hold one file under two URIs
    // (picker and My folders); it reads as one favorite, the newest, and the next write keeps only that.
    private fun decode(raw: String?): List<Favorite> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(recordSep).mapNotNull { record ->
            val parts = record.split(fieldSep).map { Uri.decode(it) }
            if (parts.size != fieldCount || parts[0].isEmpty()) return@mapNotNull null
            val addedAt = parts[2].toLongOrNull() ?: return@mapNotNull null
            Favorite(Uri.parse(parts[0]), parts[1], addedAt)
        }.distinctBy { fileKey(it.uri) }
    }
}
