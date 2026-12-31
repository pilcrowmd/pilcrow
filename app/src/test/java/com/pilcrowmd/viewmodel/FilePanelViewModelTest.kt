// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModelStore
import com.pilcrowmd.repository.DraftRepository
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
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.storage.fileKey
import com.pilcrowmd.storage.mediaRowKey
import com.pilcrowmd.storage.withMoved
import com.pilcrowmd.testing.MainDispatcherSuite
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** S8-A142 T4: the file panel's Favorites state and the Recent rows it shows. */
// Dispatchers.setMain: its own JVM, away from the Compose tests (the split rule in app/build.gradle.kts).
@Category(MainDispatcherSuite::class)
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class FilePanelViewModelTest {

    /**
     * A store whose add SUSPENDS (yield) before it writes, so no assertion can pass by running inline. It
     * matches files by [fileKey], as the [FavoritesStore] contract says (S8-A147).
     */
    private class FakeStore : FavoritesStore {
        val state = MutableStateFlow<List<Favorite>>(emptyList())

        /** Each write, logged once it has COMPLETED: a barrier the empty start cannot satisfy. */
        val ops = MutableStateFlow<List<String>>(emptyList())
        override val favorites = state
        override suspend fun add(uri: Uri, name: String, addedAt: Long) {
            yield()
            state.update { listOf(Favorite(uri, name, addedAt)) + it.filter { f -> fileKey(f.uri) != fileKey(uri) } }
            ops.update { it + "add" }
        }
        override suspend fun remove(uri: Uri) {
            yield()
            state.update { it.filter { f -> fileKey(f.uri) != fileKey(uri) } }
            ops.update { it + "remove" }
        }
        override suspend fun move(moves: List<FileMove>) {
            yield()
            state.update { list ->
                list.withMoved(moves, { it.uri }) { row, move -> row.copy(uri = move.to, name = move.name) }
            }
            ops.update { it + "move" }
        }
    }

    /** Answers [checkFile] from [answers] after a suspension, like the real repository on IO. */
    private class FakeFiles(
        private val answers: Map<Uri, FileCheck>,
        // Read on IO by hasPersistedPermission while the ViewModel adds to it: a concurrent set (S8-A170).
        val granted: MutableSet<Uri> = ConcurrentHashMap.newKeySet(),
    ) : FileRepository by mockk() {
        val asked = mutableListOf<Uri>()
        val taken = mutableListOf<Uri>()
        override fun hasPersistedPermission(uri: Uri): Boolean = uri in granted
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> {
            yield()
            taken += uri
            granted += uri
            return Result.success(Unit)
        }
        override suspend fun checkFile(uri: Uri): FileCheck {
            yield()
            asked += uri
            return answers[uri] ?: FileCheck.Unknown
        }
    }

    private val storage =
        mockk<StorageManager>(relaxed = true) { every { recentFiles } returns flowOf(emptyList()) }

    private fun kept(store: FavoritesStore, files: FileRepository) =
        KeptFiles(store, storage, files, DraftRepository.None)

    private fun vm(
        store: FavoritesStore = FakeStore(),
        files: FileRepository = FakeFiles(emptyMap()),
        aliases: FileAliases = FileAliases.NONE,
        hints: PanelHintStore = PanelHintStore.NONE,
        labels: ProviderLabels = ProviderLabels.NONE,
    ) = FilePanelViewModel(store, files, kept(store, files), aliases, hints, labels)
        .also { vmStore.put("vm-${vmStore.keys().size}", it) }

    // Every ViewModel built here, so tearDown can cancel each viewModelScope before releasing Main: the
    // starred set is worked out on IO and kept 5 s after its last collector, and a scope left running
    // would touch Dispatchers.Main while the next test class swaps it.
    private val vmStore = ViewModelStore()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        vmStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun addingAFavoriteStoresItAndTheStarredSetFollows() = runBlocking {
        val store = FakeStore()
        val vm = vm(store)
        val uri = Uri.parse("content://p/trip")
        vm.addFavorite(uri, "trip.md")
        // Barrier on what the call publishes: the starred set, collected through the ViewModel.
        val starred = withTimeout(5_000) { vm.favoriteUris.first { uri in it } }
        assertEquals(FavoriteSet(listOf(uri)), starred)
        assertEquals("trip.md", store.state.value.single().name)
    }

    @Test
    fun recentRowsNameTheFolderFromADeviceStorageUri() {
        val onDevice = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FNotes%2Ftrip.md",
        )
        val elsewhere = Uri.parse("content://com.example.provider/plan")
        val rows = panelRecentRows(
            listOf(RecentFileUi(onDevice, "trip.md", 1L, true), RecentFileUi(elsewhere, "plan.md", 2L, false)),
        )
        assertEquals("Notes", rows[0].folder)
        assertNull(rows[1].folder)
        assertEquals(listOf("trip.md", "plan.md"), rows.map { it.name })
        assertEquals(false, rows[1].available)
    }

    @Test
    fun checkFilesPublishesEachAnswerOnceAll() = runBlocking {
        val here = Uri.parse("content://p/here")
        val gone = Uri.parse("content://p/gone")
        val files = FakeFiles(mapOf(here to FileCheck.Present(5L), gone to FileCheck.Missing))
        val vm = vm(files = files)
        vm.checkFiles(listOf(here, gone, here))
        val checks = withTimeout(5_000) { vm.fileChecks.first { it.isNotEmpty() } }
        assertEquals(mapOf(here to FileCheck.Present(5L), gone to FileCheck.Missing), checks)
        assertEquals("each file asked once", listOf(here, gone), files.asked)
    }

    @Test
    fun onlyARowThatHasItsGrantCanBeMissing() {
        val gone = Uri.parse("content://p/gone")
        val lost = Uri.parse("content://p/lost")
        val checks = mapOf(gone to FileCheck.Missing, lost to FileCheck.Missing)
        val rows = panelRecentRows(
            listOf(RecentFileUi(gone, "gone.md", 1L, true), RecentFileUi(lost, "lost.md", 2L, false)),
            checks,
        )
        assertEquals(listOf(true, false), rows.map { it.missing })
    }

    // S8-A197 (#58)

    /** A favorite [name] under [uri], its access held, whose provider gives [check]. */
    private fun checkedFavorite(uri: Uri, name: String, check: FileCheck): Pair<FakeStore, FilePanelViewModel> {
        val store = FakeStore().apply { state.value = listOf(Favorite(uri, name, 7L)) }
        val vm = vm(store, FakeFiles(mapOf(uri to check), granted = mutableSetOf(uri)))
        vm.checkFiles(emptyList())
        return store to vm
    }

    @Test
    fun `a favorite whose file answers under another name takes that name`() = runBlocking {
        val uri = Uri.parse("content://p/1")
        val (store, vm) = checkedFavorite(uri, "old.md", FileCheck.Present(5L, "new.md"))

        val row = withTimeout(5_000) { vm.favoriteRows.first { r -> r.any { it.name == "new.md" } } }.single()

        assertEquals(uri, row.uri)
        assertEquals("stored, with its star date", listOf(Favorite(uri, "new.md", 7L)), store.state.value)
    }

    @Test
    fun `a favorite that gives no answer, or no name, keeps the name it has`() = runBlocking {
        for (check in listOf(FileCheck.Unknown, FileCheck.Missing, FileCheck.Present(5L, null))) {
            val (store, vm) = checkedFavorite(Uri.parse("content://p/1"), "old.md", check)
            withTimeout(5_000) { vm.fileChecks.first { it.isNotEmpty() } }
            yield()
            assertEquals("$check", listOf("old.md"), store.state.value.map { it.name })
            assertEquals("$check: nothing written", emptyList<String>(), store.ops.value)
        }
    }

    @Test
    fun `Find again puts the picked file in the row's place, and a refused one is said`() = runBlocking {
        val old = Uri.parse("content://p/old")
        val picked = Uri.parse("content://p/picked")
        val rows = listOf(Favorite(Uri.parse("content://p/a"), "a.md", 9L), Favorite(old, "old.md", 7L))
        val store = FakeStore().apply { state.value = rows }
        var refuse = true
        val granted: MutableSet<Uri> = ConcurrentHashMap.newKeySet()
        val files = object : FileRepository by FakeFiles(emptyMap(), granted) {
            override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> {
                yield()
                if (refuse) return Result.failure(SecurityException("no"))
                granted += uri
                return Result.success(Unit)
            }
            override suspend fun displayName(uri: Uri) = "picked.md"
        }
        val vm = vm(store, files)

        vm.findAgain(old, picked)
        withTimeout(5_000) { vm.message.first { it == FolderMessage.FILE_REFUSED } }
        assertEquals("nothing changed", rows, store.state.value)
        vm.messageShown()
        assertNull(vm.message.value)

        refuse = false
        vm.findAgain(old, picked)
        withTimeout(5_000) { store.state.first { it != rows } }
        assertEquals(listOf(rows[0], Favorite(picked, "picked.md", 7L)), store.state.value)
    }

    // S8-A142 T6

    @Test
    fun checkFilesAlsoAsksAboutFavoritesThatHoldTheirGrant() = runBlocking {
        val recent = Uri.parse("content://p/recent")
        val starred = Uri.parse("content://p/starred")
        val lost = Uri.parse("content://p/lost")
        val store = FakeStore().apply {
            state.value = listOf(Favorite(starred, "s.md", 2L), Favorite(lost, "l.md", 1L))
        }
        val granted: MutableSet<Uri> = ConcurrentHashMap.newKeySet<Uri>().apply { add(starred) }
        val files = FakeFiles(mapOf(starred to FileCheck.Present(9L)), granted = granted)
        val vm = vm(store, files)
        vm.checkFiles(listOf(recent))
        withTimeout(5_000) { vm.fileChecks.first { it.isNotEmpty() } }
        assertEquals(listOf(recent, starred), files.asked)
    }

    @Test
    fun favoriteRowsCarryTheEditedTimeAndTheMissingMark() = runBlocking {
        val here = Uri.parse("content://p/here")
        val gone = Uri.parse("content://p/gone")
        val store = FakeStore().apply {
            state.value = listOf(Favorite(here, "here.md", 2L), Favorite(gone, "gone.md", 1L))
        }
        val files = FakeFiles(
            mapOf(here to FileCheck.Present(77L), gone to FileCheck.Missing),
            granted = mutableSetOf(here, gone),
        )
        val vm = vm(store, files)
        vm.checkFiles(emptyList())
        val rows = withTimeout(5_000) { vm.favoriteRows.first { r -> r.size == 2 && r.any { it.missing } } }
        assertEquals(listOf("here.md", "gone.md"), rows.map { it.name })
        assertEquals(77L, rows[0].lastModified)
        assertEquals(listOf(false, true), rows.map { it.missing })
    }

    @Test
    fun theStarKeepsTheGrantThenStarsAndATapAgainUnstars() = runBlocking {
        val store = FakeStore()
        val files = FakeFiles(emptyMap())
        val vm = vm(store, files)
        val uri = Uri.parse("content://p/open")
        vm.toggleFavorite(uri, "open.md")
        withTimeout(5_000) { store.state.first { it.isNotEmpty() } }
        assertEquals(listOf(uri), files.taken)
        vm.toggleFavorite(uri, "open.md")
        withTimeout(5_000) { store.state.first { it.isEmpty() } }
        assertEquals("the un-star takes no grant", listOf(uri), files.taken)
    }

    @Test
    fun removeFavoriteUnstarsOnlyThatFile() = runBlocking {
        val keep = Uri.parse("content://p/keep")
        val drop = Uri.parse("content://p/drop")
        val store = FakeStore().apply { state.value = listOf(Favorite(keep, "k", 2L), Favorite(drop, "d", 1L)) }
        val vm = vm(store)
        vm.removeFavorite(drop)
        val left = withTimeout(5_000) { store.state.first { it.size == 1 } }
        assertEquals(listOf(keep), left.map { it.uri })
    }

    @Test
    fun twoQuickTapsOnTheStarAreTwoTogglesAndEndUnstarred() = runBlocking {
        val store = FakeStore()
        val vm = vm(store, FakeFiles(emptyMap()))
        val uri = Uri.parse("content://p/quick")
        // No wait between the taps: the fake store suspends, so without one-at-a-time writes the second
        // tap reads the same empty list and stars again instead of un-starring.
        vm.toggleFavorite(uri, "quick.md")
        vm.toggleFavorite(uri, "quick.md")
        val ops = withTimeout(5_000) { store.ops.first { it.size >= 2 } }
        assertEquals(listOf("add", "remove"), ops)
        assertEquals(emptyList<Favorite>(), store.state.value)
    }

    @Test
    fun s8a147AFileStarredFromThePickerIsStarredWhenOpenedFromAFolderAndItsStarUnstarsIt() = runBlocking {
        val picker = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ANotes%2Ftrip.md")
        val inFolder = Uri.parse(
            "content://com.android.externalstorage.documents/tree/primary%3ANotes/document/primary%3ANotes%2Ftrip.md",
        )
        val store = FakeStore().apply { state.value = listOf(Favorite(picker, "trip.md", 1L)) }
        val files = FakeFiles(emptyMap())
        val vm = vm(store, files)
        // Barrier on what the ViewModel publishes: the starred set, filled from the store.
        val starred = withTimeout(5_000) { vm.favoriteUris.first { picker in it } }
        assertEquals("the folder's URI of the same file is starred too", true, inFolder in starred)

        vm.toggleFavorite(inFolder, "trip.md")
        val ops = withTimeout(5_000) { store.ops.first { it.isNotEmpty() } }
        assertEquals("the star un-stars the file, it does not star it twice", listOf("remove"), ops)
        assertEquals(emptyList<Favorite>(), store.state.value)
        assertEquals("the un-star takes no grant", emptyList<Uri>(), files.taken)
    }

    // S8-A149: the URIs logged on the emulator (Fresh_API37) for /sdcard/Documents/PanelTest/a.md: the
    // picker's Documents root hands out the media provider's URI, My folders the external-storage one.
    private val mediaPicker = Uri.parse("content://com.android.providers.media.documents/document/document%3A112")
    private val inPanelTest = Uri.parse(
        "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FPanelTest/document/" +
            "primary%3ADocuments%2FPanelTest%2Fa.md",
    )

    /** What the media store answered there: both URIs are row 112, and the folder grant covers it. */
    private val emulatorAliases = FileAliases { uri ->
        when (uri) {
            mediaPicker -> setOf(mediaRowKey(112), fileKey(inPanelTest))
            inPanelTest -> setOf(mediaRowKey(112))
            else -> emptySet()
        }
    }

    @Test
    fun s8a149AFileStarredThroughTheMediaPickerIsStarredInItsFolder() = runBlocking {
        val store = FakeStore().apply { state.value = listOf(Favorite(mediaPicker, "a.md", 1L)) }
        val vm = vm(store, aliases = emulatorAliases)
        // Barrier on what the ViewModel publishes: a set that holds the favorite at all.
        val starred = withTimeout(5_000) { vm.favoriteUris.first { mediaPicker in it } }
        assertEquals("the folder row of the same file shows the star", true, inPanelTest in starred)
    }

    @Test
    fun s8a149AFileStarredInItsFolderIsStarredWhenOpenedThroughTheMediaPicker() = runBlocking {
        val store = FakeStore().apply { state.value = listOf(Favorite(inPanelTest, "a.md", 1L)) }
        val vm = vm(store, aliases = emulatorAliases)
        val starred = withTimeout(5_000) { vm.favoriteUris.first { inPanelTest in it } }
        assertEquals("the reader star of the picker's URI shows", true, mediaPicker in starred)
    }

    @Test
    fun s8a149TheStarInTheFolderUnstarsAFileStarredThroughTheMediaPicker() = runBlocking {
        val store = FakeStore().apply { state.value = listOf(Favorite(mediaPicker, "a.md", 1L)) }
        val files = FakeFiles(emptyMap())
        val vm = vm(store, files, emulatorAliases)
        vm.toggleFavorite(inPanelTest, "a.md")
        val ops = withTimeout(5_000) { store.ops.first { it.isNotEmpty() } }
        assertEquals("the star un-stars the file, it does not star it twice", listOf("remove"), ops)
        assertEquals(emptyList<Favorite>(), store.state.value)
    }

    @Test
    fun s8a149RemoveFromFavoritesInTheFolderRemovesAFileStarredThroughTheMediaPicker() = runBlocking {
        val store = FakeStore().apply { state.value = listOf(Favorite(mediaPicker, "a.md", 1L)) }
        val vm = vm(store, aliases = emulatorAliases)
        vm.removeFavorite(inPanelTest)
        // Barrier on the completed write; FakeStore logs "remove" whether or not it matched.
        withTimeout(5_000) { store.ops.first { it.isNotEmpty() } }
        assertEquals("the favorite starred under the picker's URI is gone", emptyList<Favorite>(), store.state.value)
    }

    @Test
    fun s8a149AFolderAddedAfterTheStarIsMatchedOnTheNextCheck() = runBlocking<Unit> {
        val folderGranted = AtomicBoolean(false) // read on IO by the ViewModel
        val aliases = FileAliases { uri ->
            if (uri == mediaPicker && folderGranted.get()) setOf(mediaRowKey(112), fileKey(inPanelTest)) else emptySet()
        }
        val store = FakeStore().apply { state.value = listOf(Favorite(mediaPicker, "a.md", 1L)) }
        val vm = vm(store, aliases = aliases)
        val before = withTimeout(5_000) { vm.favoriteUris.first { mediaPicker in it } }
        assertEquals("no folder grant yet: no folder URI to match", false, inPanelTest in before)
        folderGranted.set(true)
        vm.checkFiles(emptyList())
        // Barrier on the set the check republishes; without the refresh it never comes and this times out.
        withTimeout(5_000) { vm.favoriteUris.first { inPanelTest in it } }
    }

    @Test
    fun s8a149AddingAFileStarredUnderTheOtherProviderLeavesOneFavorite() = runBlocking {
        val store = FakeStore().apply { state.value = listOf(Favorite(mediaPicker, "a.md", 1L)) }
        val vm = vm(store, aliases = emulatorAliases)
        vm.addFavorite(inPanelTest, "a.md")
        withTimeout(5_000) { store.ops.first { "add" in it } }
        assertEquals(listOf(inPanelTest), store.state.value.map { it.uri })
    }

    @Test
    fun s8a149OneUnstarRemovesAFileSavedUnderBothProviders() = runBlocking<Unit> {
        // A list saved before this fix can hold the same file under both providers' URIs.
        val store = FakeStore().apply {
            state.value = listOf(Favorite(mediaPicker, "a.md", 2L), Favorite(inPanelTest, "a.md", 1L))
        }
        val vm = vm(store, aliases = emulatorAliases)
        vm.removeFavorite(inPanelTest)
        // Barrier on the outcome itself: the store starts non-empty, so this cannot pass before the write.
        withTimeout(5_000) { store.state.first { it.isEmpty() } }
    }

    // S8-A152

    /** A hint store whose write SUSPENDS before it lands, so the barrier below cannot pass inline. */
    private class FakeHints(shown: Boolean = false) : PanelHintStore {
        val state = MutableStateFlow(shown)
        var marks = 0
        override val swipeHintShown = state
        override suspend fun markSwipeHintShown() {
            yield()
            marks++
            state.value = true
        }

        val tapped = MutableStateFlow(emptySet<PanelButton>())
        override val tappedButtons = tapped

        /** Held until completed, so a test can look before the write lands. */
        val tapWrite = CompletableDeferred<Unit>()

        override suspend fun markButtonTapped(button: PanelButton) {
            tapWrite.await()
            tapped.value += button
        }
    }

    // S8-A174

    @Test
    fun aTapBeforeTheStoreAnswersIsInItsFirstAnswerAndStoredOnce() = runBlocking<Unit> {
        val answer = CompletableDeferred<Unit>()
        val marks = mutableListOf<PanelButton>()
        val hints = object : PanelHintStore by PanelHintStore.NONE {
            override val tappedButtons = flow {
                answer.await()
                emit(setOf(PanelButton.ADD_FOLDER)) // read before the write below landed
            }
            override suspend fun markButtonTapped(button: PanelButton) {
                marks += button
            }
        }
        val vm = vm(hints = hints)
        vm.markButtonTapped(PanelButton.NEW_FILE)
        vm.markButtonTapped(PanelButton.NEW_FILE)
        assertEquals("not read yet", null, vm.tappedButtons.value)
        answer.complete(Unit)
        val first = withTimeout(5_000) { vm.tappedButtons.first { it != null } }
        assertEquals(setOf(PanelButton.ADD_FOLDER, PanelButton.NEW_FILE), first)
        assertEquals(listOf(PanelButton.NEW_FILE), marks)
    }

    @Test
    fun aTappedPanelButtonIsKnownAtOnceStoredAndKnownOnALaterStart() = runBlocking<Unit> {
        val hints = FakeHints()
        val vm = vm(hints = hints)
        // Null until the store answers, so a label that is gone cannot flash; wait for its empty set.
        withTimeout(5_000) { vm.tappedButtons.first { it == emptySet<PanelButton>() } }
        vm.markButtonTapped(PanelButton.OPEN_FILE)
        assertEquals("precondition: not written yet", emptySet<PanelButton>(), hints.tapped.value)
        assertEquals("known before the write lands", setOf(PanelButton.OPEN_FILE), vm.tappedButtons.value)
        hints.tapWrite.complete(Unit)
        withTimeout(5_000) { hints.tapped.first { it == setOf(PanelButton.OPEN_FILE) } }
        val later = vm(hints = hints)
        withTimeout(5_000) { later.tappedButtons.first { it == setOf(PanelButton.OPEN_FILE) } }
    }

    @Test
    fun theSwipeHintIsPendingUntilMarkedAndThenNeverAgain() = runBlocking {
        val hints = FakeHints()
        val vm = vm(hints = hints)
        // The ViewModel starts at "shown" (true) so the hint cannot flash; wait for the store's false.
        withTimeout(5_000) { vm.swipeHintShown.first { !it } }
        vm.markSwipeHintShown()
        withTimeout(5_000) { vm.swipeHintShown.first { it } }
        assertEquals(1, hints.marks)
        // A later start (a new ViewModel over the same store) sees it shown.
        assertEquals(true, vm(hints = hints).swipeHintShown.let { f -> withTimeout(5_000) { f.first { it } } })
    }

    @Test
    fun aRecentRowWhoseUriNamesNoFolderShowsItsProviderName() {
        val picked = Uri.parse("content://com.android.providers.downloads.documents/document/msf%3A42")
        val rows = panelRecentRows(
            listOf(RecentFileUi(picked, "showcase-reading.md", 1L, true)),
            labels = mapOf("com.android.providers.downloads.documents" to "Downloads"),
        )
        assertEquals("Downloads", rows.single().folder)
    }

    @Test
    fun checkFilesNamesEachRowsProviderOnce() = runBlocking {
        val a = Uri.parse("content://p.one/a")
        val b = Uri.parse("content://p.one/b")
        val c = Uri.parse("content://p.two/c")
        val asked = mutableListOf<String>()
        val vm = vm(
            labels = ProviderLabels { authority ->
                asked += authority
                if (authority == "p.one") "One" else null
            },
        )
        vm.checkFiles(listOf(a, b, c))
        val labels = withTimeout(5_000) { vm.providerLabels.first { it.isNotEmpty() } }
        assertEquals(mapOf("p.one" to "One"), labels)
        assertEquals(listOf("p.one", "p.two"), asked)
    }
}
