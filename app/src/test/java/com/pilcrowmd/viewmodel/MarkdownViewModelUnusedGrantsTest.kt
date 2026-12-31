// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftInfo
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.ReplacedFolders
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.repository.isInTree
import com.pilcrowmd.storage.DEFAULT_MAX_RECENTS
import com.pilcrowmd.storage.Favorite
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.RecentFile
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/**
 * S8-A180 item 9: a file's own permission goes back to Android once the file is in neither Recent nor
 * Favorites and is not open, however it left. A folder's never does. The clock is Robolectric's paused one,
 * so "not given back" is asserted after the time it would have taken.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelUnusedGrantsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val vmStore = ViewModelStore()
    private val released = CopyOnWriteArrayList<Uri>()
    private var stranded = emptyList<StrandedSlot>()
    private val favorites = MemoryFavorites()
    private lateinit var context: Context
    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("unused_grants_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    private class MemoryFavorites : FavoritesStore {
        override val favorites = MutableStateFlow<List<Favorite>>(emptyList())

        override suspend fun add(uri: Uri, name: String, addedAt: Long) {
            favorites.value = listOf(Favorite(uri, name, addedAt)) + favorites.value.filterNot { it.uri == uri }
        }

        override suspend fun remove(uri: Uri) {
            favorites.value = favorites.value.filterNot { it.uri == uri }
        }

        override suspend fun move(moves: List<FileMove>) = error("unused")
    }

    private inner class FakeRepo : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText("# note\n", isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = uri !in released
        override suspend fun releasePersistableUriPermission(uri: Uri) {
            released += uri
        }
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(stranded)
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private fun newViewModel(
        drafts: DraftRepository = DraftRepository.None,
        storage: StorageManager = this.storage,
        folders: ReplacedFolders = ReplacedFolders.None,
        fileMoves: Flow<List<FileMove>> = emptyFlow(),
    ): MarkdownViewModel {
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
            drafts = drafts,
            favorites = favorites,
            replacedFolders = folders,
            fileMoves = fileMoves,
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

    private val note = Uri.parse("content://test/document/note.md")
    private val other = Uri.parse("content://test/document/other.md")

    /** Real time for what runs on IO, then the paused clock past the wait before a permission goes back. */
    private fun letSettle() = repeat(3) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(UnusedGrants.SETTLE_MS))
    }

    private fun assertReleased(message: String, vararg uris: Uri) {
        letSettle()
        awaitValue(uris.toList(), message) { released.toList() }
    }

    private fun MarkdownViewModel.openAndAwait(uri: Uri) {
        openPickedFile(uri)
        awaitValue(uri, "$uri is open") { currentDocument.value?.uri }
        awaitValue(uri, "$uri is in Recent") { recentFiles.value.firstOrNull()?.uri }
        letSettle()
    }

    private fun MarkdownViewModel.closeAndAwait() {
        closeFile()
        awaitValue(null, "closed") { currentDocument.value }
        letSettle()
    }

    @Test
    fun aClosedFileRemovedFromRecentGivesItsPermissionBack() {
        val vm = newViewModel()
        vm.openAndAwait(note)
        vm.closeAndAwait()
        assertReleased("kept while in Recent")

        vm.removeRecent(note)

        assertReleased("given back, once", note)
    }

    @Test
    fun aFavoriteKeepsItUntilItIsUnstarredToo() = runBlocking {
        val vm = newViewModel()
        vm.openAndAwait(note)
        vm.closeAndAwait()
        favorites.add(note, "note.md", 1L)

        vm.clearRecents()
        assertReleased("kept as a favorite")

        favorites.remove(note)
        assertReleased("given back", note)
    }

    @Test
    fun anUnstarredFileStillInRecentKeepsIt() = runBlocking {
        val vm = newViewModel()
        vm.openAndAwait(note)
        vm.closeAndAwait()
        favorites.add(note, "note.md", 1L)
        letSettle()

        favorites.remove(note)

        assertReleased("kept in Recent")
    }

    @Test
    fun anOpenFileKeepsItUntilItIsClosed() {
        // The remembered last file would keep it as well, so here nothing is remembered.
        val forgetful = object : StorageManager by storage {
            override suspend fun saveLastFileUri(uri: Uri) = Unit
        }
        val vm = newViewModel(storage = forgetful)
        vm.openAndAwait(note)

        vm.removeRecent(note)
        assertReleased("kept while open")

        vm.closeAndAwait()
        assertReleased("given back", note)
    }

    @Test
    fun aFilePushedOutOfRecentGivesItBack() = runBlocking {
        storage.addRecent(RecentFile(note, "note.md", 1L))
        val vm = newViewModel()
        letSettle()
        for (i in 2..DEFAULT_MAX_RECENTS) storage.addRecent(RecentFile(Uri.parse("content://t/$i.md"), "$i.md", 1L * i))
        assertReleased("kept while Recent has room")

        vm.openAndAwait(other)

        assertReleased("the oldest one gives it back", note)
    }

    /** The star moves a favorite to the top by removing and adding it: two writes, one step for the user. */
    @Test
    fun aFavoriteWrittenAgainKeepsIt() = runBlocking {
        favorites.add(note, "note.md", 1L)
        newViewModel()
        letSettle()

        favorites.remove(note)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(UnusedGrants.SETTLE_MS / 2))
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        favorites.add(note, "note.md", 2L)

        assertReleased("kept")
    }

    @Test
    fun aFileFromAFolderAndTheFolderItselfAreLeftAlone() = runBlocking {
        val tree = DocumentsContract.buildTreeDocumentUri("test", "Notes")
        val inFolder = DocumentsContract.buildDocumentUriUsingTree(tree, "Notes/a.md")
        for (uri in listOf(tree, inFolder, note)) storage.addRecent(RecentFile(uri, "a.md", 1L))
        val vm = newViewModel()
        awaitValue(3, "precondition: all are in Recent") { vm.recentFiles.value.size }
        letSettle()

        vm.clearRecents()

        assertReleased("only the picked file's", note)
    }

    @Test
    fun aFileWithUnsavedTextOrAKeptSaveKeepsIt() = runBlocking {
        for (uri in listOf(note, other)) storage.addRecent(RecentFile(uri, "a.md", 1L))
        stranded = listOf(StrandedSlot("slot", other, "other.md"))
        val drafts = object : DraftRepository by DraftRepository.None {
            override suspend fun list() = listOf(DraftInfo(note, "", 1L, 5))
        }
        val vm = newViewModel(drafts)
        awaitValue(2, "precondition: both are in Recent") { vm.recentFiles.value.size }
        letSettle()

        vm.clearRecents()

        assertReleased("both kept")

        // The kept save is dealt with: the file is looked at again at the next change, not forgotten.
        stranded = emptyList()
        vm.openAndAwait(Uri.parse("content://test/document/third.md"))
        assertReleased("the one without unsaved text", other)
    }

    @Test
    fun aNoteBackCanReturnToKeepsIt() = runBlocking {
        storage.addRecent(RecentFile(note, "a.md", 1L))
        val vm = newViewModel()
        awaitValue(1, "precondition: it is in Recent") { vm.recentFiles.value.size }
        vm.setLinkBackNotes(setOf(note))
        letSettle()

        vm.clearRecents()
        assertReleased("kept for Back")

        vm.setLinkBackNotes(emptySet())
        assertReleased("given back", note)
    }

    // S8-A197 (#58)

    /** The replaced folder [tree], asked about with the documents in use; it goes when none is in it. */
    private class OneReplaced(val tree: Uri) : ReplacedFolders {
        val asked = CopyOnWriteArrayList<Set<Uri>>()
        val left = MutableStateFlow(setOf(tree))
        override val replacedFolders = left
        override suspend fun giveBackIfUnused(treeUri: Uri, open: Set<Uri>) {
            asked += open
            if (open.none { isInTree(it, treeUri) }) left.value = emptySet()
        }
    }

    @Test
    fun aReplacedFolderIsGivenBackOnceTheDocumentOfItIsClosed() = runBlocking {
        val tree = DocumentsContract.buildTreeDocumentUri("test", "Old")
        val inOld = DocumentsContract.buildDocumentUriUsingTree(tree, "Old/a.md")
        favorites.add(DocumentsContract.buildDocumentUriUsingTree(tree, "Old/gone.md"), "gone.md", 1L)
        val folders = OneReplaced(tree)
        val vm = newViewModel(folders = folders)
        vm.loadFile(inOld)
        awaitValue(inOld, "open") { vm.currentDocument.value?.uri }
        letSettle()
        assertEquals("kept while its document is open", setOf(tree), folders.left.value)
        assertEquals("a favorite is not a document in use", setOf(inOld), folders.asked.last())

        vm.closeAndAwait()

        awaitValue(emptySet<Uri>(), "given back") { folders.left.value }
    }

    @Test
    fun aReplacedFolderIsKeptWhileASaveIsKeptForAFileOfIt() {
        val tree = DocumentsContract.buildTreeDocumentUri("test", "Old")
        val inOld = DocumentsContract.buildDocumentUriUsingTree(tree, "Old/a.md")
        stranded = listOf(StrandedSlot("slot", inOld, "a.md"))
        val folders = OneReplaced(tree)

        newViewModel(folders = folders)

        awaitValue(true, "asked") {
            letSettle()
            folders.asked.isNotEmpty()
        }
        assertEquals(setOf(tree), folders.left.value)
    }

    @Test
    fun keptTextGoesAlongWithItsFile() = runBlocking {
        val drafts = LocalDraftRepository(tempFolder.newFolder("kept"))
        drafts.write(Draft(note, "typed", "LF", ByteFingerprint.of("# note\n"), 1L)).getOrThrow()
        val moves = MutableSharedFlow<List<FileMove>>()
        newViewModel(drafts, fileMoves = moves)
        awaitValue(1, "the ViewModel listens") { moves.subscriptionCount.value }

        moves.emit(listOf(FileMove(note, other, "other.md")))

        awaitValue(listOf(other), "kept under the new URI") { runBlocking { drafts.list() }.map { it.uri } }
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
