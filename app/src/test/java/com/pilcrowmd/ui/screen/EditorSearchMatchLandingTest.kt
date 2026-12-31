// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.di.Clock
import com.pilcrowmd.di.InstallSource
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import com.pilcrowmd.viewmodel.FileLoadState
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.ViewMode
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.github.rosemoe.sora.widget.CodeEditor
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * S8-A209: a search done in Read, then Edit: the current match is selected and on the screen. The editor
 * puts its caret back after it attached, and that used to end the selection. Setup mirrors
 * [EditorHeadingJumpAckTest].
 */
@RunWith(RobolectricTestRunner::class)
class EditorSearchMatchLandingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val docUri = Uri.parse("content://t/doc.md")
    private val docText = (0 until 300).joinToString("\n\n") { if (it % 100 == 90) "A needle, $it" else "Line $it" }

    private lateinit var storageScope: CoroutineScope
    private lateinit var storage: LocalStorageManager

    @After
    fun tearDown() = storageScope.cancelAndWait()

    private val repo = object : FileRepository {
        override suspend fun readFile(uri: Uri): Result<FileText> = Result.success(FileText(docText, isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String) = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment!!
        override fun hasPersistedPermission(uri: Uri) = true
        override fun hasPersistedWritePermission(uri: Uri) = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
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

    private fun viewModel(): MarkdownViewModel {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val ds = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("editor_search_match.preferences_pb")
        }
        val parse = ParseMarkdownHeadingsUseCase()
        storage = LocalStorageManager(context, ds)
        return MarkdownViewModel(
            repository = repo,
            storage = storage,
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        assertTrue(message, condition())
    }

    private fun findEditor(view: View): CodeEditor? = when (view) {
        is CodeEditor -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findEditor(view.getChildAt(it)) }
        else -> null
    }

    /** The note in Read mode with "needle" searched for: three matches, the first one current. */
    private fun shownInRead(): MarkdownViewModel {
        val vm = viewModel()
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    viewModel = vm,
                    prompts = remember { prompts() },
                    context = compose.activity,
                    renderer = MarkwonRenderer(compose.activity),
                    mermaidRenderer = NullMermaidRenderer,
                )
            }
        }
        vm.loadFile(docUri)
        awaitTrue("the document never finished loading") {
            vm.currentDocument.value?.uri == docUri && vm.fileLoadState.value == FileLoadState.Success
        }
        vm.setSearchVisible(true)
        vm.updateSearchQuery("needle")
        awaitTrue("the search found nothing") { vm.searchMatches.value.size == 3 }
        return vm
    }

    @Test
    fun aMatchFoundInReadIsSelectedAndOnTheScreenInEdit() {
        val vm = shownInRead()
        // The first switch gives the editor the text; for the others it still holds it.
        for (match in 0..2) {
            if (match > 0) vm.nextMatch()
            awaitTrue("match $match never became the current one") { vm.currentMatchIndex.value == match }
            vm.setMode(ViewMode.EDITOR)
            awaitTrue("the mode never switched to the editor") { vm.mode.value == ViewMode.EDITOR }
            val editor = checkNotNull(findEditor(compose.activity.window.decorView)) { "the editor is not on screen" }

            val start = vm.searchMatches.value[match].startIndex
            awaitTrue("match $match is not selected: ${editor.cursor.left} to ${editor.cursor.right}, not $start") {
                editor.cursor.left == start && editor.cursor.right == start + "needle".length
            }
            awaitTrue("match $match is not in the middle of the screen") {
                val shown = editor.firstVisibleLine..editor.lastVisibleLine
                val quarter = shown.count() / 4
                editor.cursor.leftLine in shown.first + quarter..shown.last - quarter
            }

            vm.setMode(ViewMode.READER)
            awaitTrue("the mode never switched back") { vm.mode.value == ViewMode.READER }
        }
    }

    /** Read goes to the match again by itself, so Edit opens at the reading place, as after any scroll. */
    @Test
    fun aSearchLeftOpenAndNotUsedInReadSelectsNothing() {
        val vm = shownInRead()
        vm.setMode(ViewMode.EDITOR)
        awaitTrue("the mode never switched to the editor") { vm.mode.value == ViewMode.EDITOR }
        compose.waitForIdle()
        val editor = checkNotNull(findEditor(compose.activity.window.decorView)) { "the editor is not on screen" }
        compose.runOnUiThread { editor.setSelection(CARET_LINE, 2) }
        awaitTrue("the app never heard of the caret") { vm.editorCursor.value == editor.cursor.left }

        vm.setMode(ViewMode.READER)
        awaitTrue("the mode never switched back") { vm.mode.value == ViewMode.READER }
        vm.setMode(ViewMode.EDITOR)
        awaitTrue("the mode never switched to the editor again") { vm.mode.value == ViewMode.EDITOR }
        // Whatever the screen and the editor post on the way in has run.
        repeat(SETTLE_ROUNDS) {
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }

        assertFalse("nothing is selected", editor.cursor.isSelected)
        assertEquals("the caret is where the app put it", vm.editorCursor.value, editor.cursor.left)
    }

    private companion object {
        const val CARET_LINE = 300
        const val SETTLE_ROUNDS = 20
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
