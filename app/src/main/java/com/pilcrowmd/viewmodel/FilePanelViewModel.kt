// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pilcrowmd.di.AppContainer
import com.pilcrowmd.repository.DocumentFolders
import com.pilcrowmd.repository.FileCheck
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.KeptFiles
import com.pilcrowmd.storage.Favorite
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.PanelButton
import com.pilcrowmd.storage.PanelHintStore
import com.pilcrowmd.storage.ProviderLabels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One Recent row of the file panel (S8-A142 T4). [folder] is null when the file's ID does not name
 * its folder (most providers other than device storage).
 */
data class PanelRecentRow(
    val uri: Uri,
    val name: String,
    val folder: String?,
    val lastOpened: Long,
    val available: Boolean,
    // S8-A142 T5: the provider says the file is gone. Only asked of a row that still has its grant.
    val missing: Boolean = false,
    // S8-A210: the app keeps a copy, which opens when the file itself cannot be read.
    val hasCopy: Boolean = false,
) {
    /** Whether a tap can open the row. */
    val opens: Boolean get() = available || hasCopy
}

/**
 * One Favorites row (S8-A142 T6). [lastModified] is the provider's "edited" time, null until asked or
 * when the provider gives none. [available]: the persisted grant is still held.
 */
data class PanelFavoriteRow(
    val uri: Uri,
    val name: String,
    val folder: String?,
    val addedAt: Long,
    val lastModified: Long?,
    val available: Boolean,
    val missing: Boolean,
)

/**
 * The Recent list as panel rows, in the order given (newest first), each marked from [checks]. S8-A152:
 * a file whose URI does not name its folder shows its provider's name from [labels] ("Downloads").
 */
fun panelRecentRows(
    recents: List<RecentFileUi>,
    checks: Map<Uri, FileCheck> = emptyMap(),
    labels: Map<String, String> = emptyMap(),
): List<PanelRecentRow> = recents.map {
    PanelRecentRow(
        it.uri,
        it.displayName,
        folderNameOf(it.uri) ?: labels[it.uri.authority],
        it.lastOpened,
        it.available,
        missing = it.available && checks[it.uri] == FileCheck.Missing,
        hasCopy = it.hasCopy,
    )
}

/** S8-A197: the favorites whose file is called something else now. */
private fun renamedFavorites(starred: List<Favorite>, checks: Map<Uri, FileCheck>): List<FileMove> =
    starred.mapNotNull { favorite ->
        val name = (checks[favorite.uri] as? FileCheck.Present)?.name
        if (name == null || name == favorite.name) null else FileMove(favorite.uri, favorite.uri, name)
    }

private fun folderNameOf(uri: Uri): String? {
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    return DocumentFolders.folderNameOf(uri.authority, id)
}

/**
 * S8-A142: the file panel's own state, apart from the document: which files are starred (so ⋮
 * offers "Add to Favorites" only for the others), the add itself, (T5) which files are gone, and (T6)
 * the Favorites rows, their removal and the reader star.
 *
 * Grant: a Recent row already holds the persistable grant taken when it was opened, so adding it to
 * Favorites takes none ([FavoritesStore] contract). Writes run in [viewModelScope]; DataStore moves
 * its own I/O off the main thread.
 */
class FilePanelViewModel(
    private val favoritesStore: FavoritesStore,
    private val files: FileRepository,
    private val kept: KeptFiles,
    private val aliases: FileAliases = FileAliases.NONE,
    private val hints: PanelHintStore = PanelHintStore.NONE,
    private val labels: ProviderLabels = ProviderLabels.NONE,
) : ViewModel() {

    /**
     * S8-A152: the swipe hint (S8-A154: any tab) was shown once. True until the store answers, so the hint never
     * flashes up on a start where it was shown before.
     */
    val swipeHintShown: StateFlow<Boolean> = hints.swipeHintShown
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    /** S8-A152: the swipe hint has shown; never again. */
    fun markSwipeHintShown() {
        viewModelScope.launch { hints.markSwipeHintShown() }
    }

    private val _tappedButtons = MutableStateFlow<Set<PanelButton>?>(null)

    /** S8-A174: the panel buttons tapped at least once, which need no label any more. Null until the store answers. */
    val tappedButtons: StateFlow<Set<PanelButton>?> = _tappedButtons.asStateFlow()

    // The taps of this run, kept apart so one made before the store has answered is not lost.
    private var tappedNow = emptySet<PanelButton>()

    init {
        // S8-A197: files moved, or their access came or went: ask about the rows again.
        viewModelScope.launch { kept.changes.collect { checkFiles(asked) } }
        viewModelScope.launch {
            hints.tappedButtons.collect { stored -> _tappedButtons.value = stored + tappedNow }
        }
    }

    /**
     * S8-A174: [button] was tapped. Known here at once, before the write lands, so a panel that shows
     * again right after the tap already leaves the label out.
     */
    fun markButtonTapped(button: PanelButton) {
        if (button in tappedNow || button in _tappedButtons.value.orEmpty()) return
        tappedNow += button
        _tappedButtons.update { it?.plus(button) }
        viewModelScope.launch { hints.markButtonTapped(button) }
    }

    private val _providerLabels = MutableStateFlow<Map<String, String>>(emptyMap())

    /** S8-A152: each row's provider name by authority, for a row whose URI does not name its folder. */
    val providerLabels: StateFlow<Map<String, String>> = _providerLabels.asStateFlow()

    // S8-A149: a favorite's alias in a folder exists only while a folder grant covers it, so the set
    // is worked out again on each [checkFiles] (panel resume, list change), not only when it changes.
    private val aliasRefresh = MutableStateFlow(0)

    /** The starred files, matched by file, not by URI (S8-A147, [FavoriteSet]), across providers (S8-A149). */
    val favoriteUris: StateFlow<FavoriteSet> = combine(favoritesStore.favorites, aliasRefresh) { list, _ ->
        starredSet(list)
    }.flowOn(Dispatchers.IO) // aliases are Binder calls
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FavoriteSet.EMPTY)

    private val _fileChecks = MutableStateFlow<Map<Uri, FileCheck>>(emptyMap())

    /** S8-A142 T5: the last answer for each row's file, from [checkFiles]. */
    val fileChecks: StateFlow<Map<Uri, FileCheck>> = _fileChecks.asStateFlow()

    /**
     * S8-A142 T6: the Favorites tab, newest added first, each row marked from [fileChecks]: "edited"
     * from the provider's last-modified time, missing when the provider says the file is gone. A
     * favorite whose grant is gone is not asked, as on Recent.
     */
    val favoriteRows: StateFlow<List<PanelFavoriteRow>> = combine(
        favoritesStore.favorites,
        _fileChecks,
        _providerLabels,
    ) { list, checks, names ->
        list.map { fav ->
            val available = files.hasPersistedPermission(fav.uri)
            val check = checks[fav.uri]
            PanelFavoriteRow(
                uri = fav.uri,
                name = fav.name,
                folder = folderNameOf(fav.uri) ?: names[fav.uri.authority],
                addedAt = fav.addedAt,
                lastModified = (check as? FileCheck.Present)?.lastModified,
                available = available,
                missing = available && check == FileCheck.Missing,
            )
        }
    }.flowOn(Dispatchers.IO) // the grant look-up is a Binder call per row: off the main thread
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private var checking: Job? = null
    private var asked = emptyList<Uri>()

    /**
     * Ask the provider about each of [uris] and each favorite that still holds its grant (T6), one
     * query each, on IO in the repository, and publish the answers together. Called when the panel
     * resumes and when its lists change; a newer call replaces a running one, so the answers are
     * cached until the next resume or list change. S8-A197 (#58): a favorite whose file answers under
     * another name takes that name, shown and stored; one that does not answer keeps the name it has.
     */
    fun checkFiles(uris: List<Uri>) {
        asked = uris
        checking?.cancel()
        aliasRefresh.update { it + 1 }
        checking = viewModelScope.launch {
            val starred = withContext(Dispatchers.IO) {
                favoritesStore.favorites.first().filter { files.hasPersistedPermission(it.uri) }
            }
            val all = (uris + starred.map { it.uri }).distinct()
            _providerLabels.value = withContext(Dispatchers.IO) {
                // Only rows whose URI does not name their folder need the provider's name.
                all.filter { folderNameOf(it) == null }.mapNotNull { it.authority }.distinct()
                    .mapNotNull { a -> labels.labelOf(a)?.let { a to it } }.toMap()
            }
            val checks = all.associateWith { files.checkFile(it) }
            _fileChecks.value = checks
            val renamed = renamedFavorites(starred, checks)
            try {
                if (renamed.isNotEmpty()) favoritesStore.move(renamed)
            } catch (_: IOException) {
                // The names stay as they were; the next look at the panel takes them.
            }
        }
    }

    private val _message = MutableStateFlow<FolderMessage?>(null)

    /** S8-A197: Find again on a file was refused; shown once, then [messageShown]. */
    val message: StateFlow<FolderMessage?> = _message.asStateFlow()

    fun messageShown() {
        _message.value = null
    }

    /** S8-A197 (#58): the user picked the file the lost row [old] stands for ([KeptFiles.foundAs]). */
    fun findAgain(old: Uri, picked: Uri) {
        viewModelScope.launch {
            val found = favoriteWrites.withLock { kept.foundAs(old, picked) }
            if (!found) _message.value = FolderMessage.FILE_REFUSED
        }
    }

    /** One change to Favorites at a time, so two quick taps on the star are two toggles, never one. */
    private val favoriteWrites = Mutex()

    /** Star [uri]; the same file starred under another provider's URI becomes this one entry (S8-A149). */
    fun addFavorite(uri: Uri, name: String) {
        viewModelScope.launch {
            favoriteWrites.withLock {
                starredAs(uri).forEach { favoritesStore.remove(it) }
                favoritesStore.add(uri, name, System.currentTimeMillis())
            }
        }
    }

    /** T6: un-star [uri]. The file is left alone, and its grant too, here: `UnusedGrants` decides about it. */
    fun removeFavorite(uri: Uri) {
        viewModelScope.launch { favoriteWrites.withLock { starredAs(uri).forEach { favoritesStore.remove(it) } } }
    }

    /**
     * T6: the reader star. Starred: un-star. Not starred: keep the grant first, then star, so the row
     * can open the file later. A file opened with a grant that cannot be kept ("Open with" from
     * another app) is still starred; its row then says it needs reopening, as on Recent. Each toggle
     * reads the list after the one before it has written ([favoriteWrites]).
     */
    fun toggleFavorite(uri: Uri, name: String) {
        viewModelScope.launch {
            favoriteWrites.withLock {
                val starredAs = starredAs(uri)
                if (starredAs.isNotEmpty()) {
                    starredAs.forEach { favoritesStore.remove(it) }
                } else {
                    val held = withContext(Dispatchers.IO) { files.hasPersistedPermission(uri) }
                    if (!held) files.takePersistableUriPermission(uri)
                    favoritesStore.add(uri, name, System.currentTimeMillis())
                }
            }
        }
    }

    /** Every URI the file [uri] names was starred under, across providers (S8-A149). */
    private suspend fun starredAs(uri: Uri): List<Uri> =
        withContext(Dispatchers.IO) { starredSet(favoritesStore.favorites.first()) }.starredAs(uri)

    private fun starredSet(list: List<Favorite>) = FavoriteSet(list.map { it.uri }, aliases::aliasesOf)

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun provideFactory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = FilePanelViewModel(
                container.favoritesStore,
                container.fileRepository,
                container.keptFiles,
                container.fileAliases,
                container.panelHintStore,
                container.providerLabels,
            ) as T
        }
    }
}
