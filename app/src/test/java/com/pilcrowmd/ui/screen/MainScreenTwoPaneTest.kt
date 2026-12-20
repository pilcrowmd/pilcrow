// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.content.res.Configuration
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.di.Clock
import com.pilcrowmd.di.InstallSource
import com.pilcrowmd.domain.folders.FolderEntry
import com.pilcrowmd.domain.folders.NoteEntry
import com.pilcrowmd.domain.folders.SeenRecord
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.repository.AddFolderResult
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.FolderListing
import com.pilcrowmd.repository.NewNoteResult
import com.pilcrowmd.repository.NotesFolder
import com.pilcrowmd.repository.NotesFolderRepository
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.NoteMarksStore
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.StoredFolder
import com.pilcrowmd.viewmodel.FileLoadState
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.NotesFoldersViewModel
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * S8-A144 T10: the real [MainScreen] on a tablet in landscape (1280 x 800 dp), file panel on: the panel
 * and the open document side by side, New file over unsaved edits asking first, Settings full screen, and
 * no Files entry beside the panel. Every step waits on the state it publishes (the open document, the
 * prompt), never on the line after the call.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
class MainScreenTwoPaneTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tree = Uri.parse("content://docs/tree/Notes")
    private val note = DocumentsContract.buildDocumentUriUsingTree(tree, "plan-id")

    private lateinit var storageScope: CoroutineScope
    private lateinit var storage: LocalStorageManager

    @After
    fun tearDown() {
        val storageJob = storageScope.coroutineContext.job
        storageJob.cancel()
        awaitTrue("the storage scope never settled") { storageJob.isCompleted }
    }

    private val fileRepo = object : FileRepository {
        override suspend fun readFile(uri: Uri): Result<FileText> = when (uri) {
            note -> Result.success(FileText(PLAN_TEXT, isUtf8 = true))
            else -> Result.failure(IOException("unreadable: $uri"))
        }
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = "plan.md"
        override fun hasPersistedPermission(uri: Uri) = true
        override fun hasPersistedWritePermission(uri: Uri) = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    /** One added folder holding plan.md. */
    private val folderRepo = object : NotesFolderRepository {
        override val folders = MutableStateFlow(listOf(NotesFolder(tree, "Notes", null, available = true)))
        override suspend fun add(treeUri: Uri) = AddFolderResult.NotAFolder
        override suspend fun remove(treeUri: Uri) = Unit
        override fun recheckGrants() = Unit
        override suspend fun findAgain(old: Uri, picked: Uri) = AddFolderResult.NotAFolder
        override suspend fun list(treeUri: Uri) = FolderListing.Listed(
            FolderEntry(
                "root",
                "Notes",
                emptyList(),
                listOf(NoteEntry("plan-id", "plan.md", null, null)),
            ),
        )
        override fun changes(treeUri: Uri, folderIds: Set<String>): Flow<Unit> = emptyFlow()
        override fun noteUri(treeUri: Uri, documentId: String): Uri =
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        override fun documentIdOf(documentUri: Uri): String? =
            runCatching { DocumentsContract.getDocumentId(documentUri) }.getOrNull()
        override suspend fun noteStats(documentUri: Uri): DocumentStats? = null
        override suspend fun createNote(treeUri: Uri, folderId: String, fileName: String) = NewNoteResult.Failed
    }

    private val folderStore = object : NotesFolderStore {
        override val folders = MutableStateFlow(listOf(StoredFolder(tree, "Notes", null)))
        override val selectedFolder = MutableStateFlow<Uri?>(tree)
        override val expanded = MutableStateFlow<Set<String>>(emptySet())
        override suspend fun setFolders(folders: List<StoredFolder>) = Unit
        override suspend fun setSelectedFolder(uri: Uri?) = Unit
        override suspend fun setExpanded(keys: Set<String>) = Unit
    }

    private val marksStore = object : NoteMarksStore {
        override suspend fun get(treeUri: Uri): Map<String, SeenRecord>? = null
        override suspend fun put(treeUri: Uri, records: Map<String, SeenRecord>) = Unit
        override suspend fun drop(treeUri: Uri) = Unit
    }

    private fun viewModel(): MarkdownViewModel {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val ds = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("files_return.preferences_pb")
        }
        val parse = ParseMarkdownHeadingsUseCase()
        storage = LocalStorageManager(context, ds)
        return MarkdownViewModel(
            repository = fileRepo,
            storage = storage,
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    private fun prompts() = WelcomePromptsViewModel(
        storage,
        object : InstallSource {
            override fun isPlayInstall() = false
            override fun firstInstallTimeMillis(): Long? = null
        },
        object : AppInfo {
            override val versionName = "test"
        },
        Clock { 0L },
    )

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        assertTrue(message, condition())
    }

    /** A window the test can turn: null is the window the class qualifiers give. */
    private var window by mutableStateOf<Configuration?>(null)

    private fun showMainScreen(vm: MarkdownViewModel, filePanel: Boolean = true) {
        compose.setContent {
            val turned = window ?: LocalConfiguration.current
            CompositionLocalProvider(LocalConfiguration provides turned) {
                MaterialTheme {
                    MainScreen(
                        viewModel = vm,
                        prompts = remember { prompts() },
                        context = compose.activity,
                        renderer = MarkwonRenderer(compose.activity),
                        mermaidRenderer = NullMermaidRenderer,
                        notesFoldersViewModel = remember { NotesFoldersViewModel(folderRepo, folderStore, marksStore) },
                        filePanelEnabled = filePanel,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun openNote(vm: MarkdownViewModel) {
        vm.loadFile(note)
        awaitTrue("plan.md never finished loading") {
            vm.currentDocument.value?.uri == note && vm.fileLoadState.value == FileLoadState.Success
        }
        compose.waitForIdle()
    }

    private fun makeDirty(vm: MarkdownViewModel) {
        vm.updateContent(vm.currentDocument.value!!.id, "$PLAN_TEXT\nunsaved\n")
        awaitTrue("the edit never made the note dirty") { vm.currentDocument.value?.dirty == true }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun countDescribed(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    // S8-A154: the reading pane of two panes says how to start while no file is open, and the block
    // goes as soon as one opens (its text is waited on, not read the line after the load).
    @Test
    fun theReadingPaneShowsHowToStartUntilAFileOpens() {
        val vm = viewModel()
        showMainScreen(vm)
        assertEquals(1, count("A calm, private Markdown reader."))
        assertEquals(1, count("Open a file on the left to start reading."))
        assertEquals(1, count("Set up your reading and editing preferences here."))
        // The pilcrow is decoration: TalkBack does not read it.
        assertEquals(0, count("\u00B6"))
        openNote(vm)
        awaitTrue("the empty-pane block stayed over the open file") {
            count("A calm, private Markdown reader.") == 0
        }
    }

    @Test
    fun newFileOverUnsavedEditsAsksToCloseAndLeavesTheDocumentAlone() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)
        makeDirty(vm)

        compose.onNodeWithText("New file").performClick() // the panel's button (S8-A157)
        awaitTrue("the close prompt never appeared") { count("Unsaved changes") > 0 }

        assertEquals(note, vm.currentDocument.value?.uri)
        assertTrue("the unsaved text is still there", vm.currentDocument.value?.content?.contains("unsaved") == true)

        // Discard closes the document; no new file starts by itself afterwards.
        compose.onNodeWithText("Discard").performClick()
        awaitTrue("plan.md never closed") { vm.currentDocument.value == null }
        compose.waitForIdle()
        assertNull(vm.currentDocument.value)
        assertEquals("the panel shows again", 1, count("Favorites"))
    }

    @Test
    fun theDocumentAndThePanelShowSideBySideWithNoFilesEntry() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)

        assertEquals("the document's bar", 1, countDescribed("Close file"))
        assertEquals("the panel", 1, count("Favorites"))
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.waitForIdle()
        // The panel's tab is the only "My folders": the reader's menu has no Files entry beside it.
        assertEquals(1, count("My folders"))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun onAPhoneTheReaderMenuKeepsItsFilesEntryAndThereIsNoPanel() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)

        assertEquals(0, count("Favorites"))
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.waitForIdle()
        assertEquals("the menu's own entry", 1, count("My folders"))
    }

    @Test
    fun withNoDocumentThePanelShowsAndWelcomeDoesNot() {
        val vm = viewModel()
        showMainScreen(vm)

        assertEquals(1, count("Favorites"))
        // S8-A157: the panel has its own Open file button now, so Welcome is told by its tagline.
        assertEquals(0, count("Beautiful Markdown Reading"))
        assertEquals(0, countDescribed("Close file"))
    }

    @Test
    fun withTheFlagOffATabletShowsNoPanel() {
        val vm = viewModel()
        showMainScreen(vm, filePanel = false)

        assertEquals(0, count("Favorites"))
        assertEquals("Welcome", 1, count("Open file"))
    }

    @Test
    fun settingsFromThePanelIsFullScreenOverAnOpenDocumentAndClosesBackToIt() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        assertEquals("Settings shows", 1, countDescribed("Close Settings"))
        assertEquals("no document bar over it", 0, countDescribed("Close file"))
        assertEquals("no panel beside it", 0, count("Favorites"))

        compose.onNodeWithContentDescription("Close Settings").performClick()
        compose.waitForIdle()
        assertEquals("the document is back", 1, countDescribed("Close file"))
        assertEquals("and the panel", 1, count("Favorites"))
        assertEquals(note, vm.currentDocument.value?.uri)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun theFilesScreenClosesWhenTheWindowTurnsToTwoPanes() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("My folders").performClick()
        awaitTrue("the Files screen never showed") { countDescribed("Add folder") > 0 }

        // A tablet turned to landscape (the activity is not recreated here: the window is told).
        compose.runOnUiThread {
            window = Configuration(compose.activity.resources.configuration).apply {
                screenWidthDp = 1280
                screenHeightDp = 800
                smallestScreenWidthDp = 800
            }
        }
        awaitTrue("the Files screen never closed") { countDescribed("Add folder") == 0 }
        compose.waitForIdle()

        assertEquals("the panel stands beside the document", 1, count("Favorites"))
        assertEquals("with the document's own bar", 1, countDescribed("Close file"))
    }

    // Back must close what is on screen: Settings, not the search bar that is open but hidden under it.
    // The search bar is still open (and shown again) once Settings is gone.
    @Test
    fun backOnSettingsOverADocumentWithSearchOpenClosesSettingsFirst() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)
        compose.onNodeWithContentDescription("Search").performClick()
        awaitTrue("the search bar never showed") { countDescribed("Close search") > 0 }

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        assertEquals("Settings shows", 1, countDescribed("Close Settings"))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        awaitTrue("Back never closed Settings") { countDescribed("Close Settings") == 0 }
        compose.waitForIdle()

        assertEquals("the document bar is back", 1, countDescribed("Close file"))
        assertEquals("the panel is back", 1, count("Favorites"))
        assertEquals("the search bar was not what Back closed", 1, countDescribed("Close search"))
    }

    /**
     * S8-A144 T11: a tablet upright (800 x 1280 dp). With a document open the panel is hidden; the toolbar's
     * Show files puts it beside the document, Hide files takes it away. Clicks are synchronous Compose input,
     * so `waitForIdle` is a real barrier, and the document was awaited by [openNote].
     */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun onATabletInPortraitTheToolbarButtonShowsAndHidesThePanel() {
        val vm = viewModel()
        showMainScreen(vm)
        assertEquals("no document: the panel alone, full screen", 1, count("Favorites"))
        openNote(vm)

        assertEquals("the document is open", 1, countDescribed("Close file"))
        assertEquals("the panel is hidden by default", 0, count("Favorites"))
        assertEquals(0, countDescribed("Hide files"))

        compose.onNodeWithContentDescription("Show files").performClick()
        compose.waitForIdle()
        assertEquals("the panel stands beside the document", 1, count("Favorites"))
        assertEquals("with the document's own bar", 1, countDescribed("Close file"))
        assertEquals(0, countDescribed("Show files"))

        compose.onNodeWithContentDescription("Hide files").performClick()
        compose.waitForIdle()
        assertEquals("hidden again", 0, count("Favorites"))
        assertEquals(1, countDescribed("Show files"))
        assertEquals("the document stays open", note, vm.currentDocument.value?.uri)
    }

    /** S8-A144 T11: Back hides the panel the button showed, before it closes the document. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun backHidesTheShownPanelAndKeepsTheDocument() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)
        compose.onNodeWithContentDescription("Show files").performClick()
        compose.waitForIdle()
        assertEquals("the panel is beside the document", 1, count("Favorites"))

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals("the panel is hidden", 0, count("Favorites"))
        assertEquals("the toolbar offers it again", 1, countDescribed("Show files"))
        assertEquals("the document stays open", note, vm.currentDocument.value?.uri)
    }

    /** S8-A144 T11: closing the document ends the button's state: the next file starts with the panel hidden. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun closingTheDocumentResetsTheShownPanel() {
        val vm = viewModel()
        showMainScreen(vm)
        openNote(vm)
        compose.onNodeWithContentDescription("Show files").performClick()
        compose.waitForIdle()
        assertEquals(1, count("Favorites"))

        compose.onNodeWithContentDescription("Close file").performClick()
        awaitTrue("plan.md never closed") { vm.currentDocument.value == null }
        compose.waitForIdle()
        assertEquals("no document: the panel alone, full screen", 1, count("Favorites"))

        openNote(vm)
        assertEquals("the document is open again", 1, countDescribed("Close file"))
        assertEquals("with the panel hidden", 0, count("Favorites"))
        assertEquals(1, countDescribed("Show files"))
    }

    private companion object {
        const val PLAN_TEXT = "# Plan\n\nbody\n"
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
