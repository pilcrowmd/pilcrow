// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.di.Clock
import com.pilcrowmd.di.InstallSource
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.repository.DocumentStats
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.StatsAnswer
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.OpenFileChangeCheck
import com.pilcrowmd.viewmodel.ViewMode
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * S8-A168 (F-29): Keep mine, then Undo back to the text that was opened. The document has no unsaved
 * edits, but the file on disk holds another app's version, so Save must still be there to write over
 * it (it asks first). Composed with the real [MainScreen], where the button's state is decided.
 */
@RunWith(RobolectricTestRunner::class)
class SaveAfterKeepMineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val aUri = Uri.parse("content://t/a.md")

    private lateinit var storageScope: CoroutineScope
    private lateinit var storage: LocalStorageManager

    // Wait for the scope, not just cancel it: the TemporaryFolder rule deletes the folder after @After.
    @After
    fun tearDown() {
        val storageJob = storageScope.coroutineContext.job
        storageJob.cancel()
        awaitTrue("the storage scope never settled") { storageJob.isCompleted }
    }

    private val repo = object : FileRepository {
        override suspend fun readFile(uri: Uri): Result<FileText> = when (uri) {
            aUri -> Result.success(FileText("old\n", isUtf8 = true))
            else -> Result.failure(IOException("unreadable: $uri"))
        }
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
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
            tempFolder.newFile("keep_mine.preferences_pb")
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
            changeCheck = OpenFileChangeCheck(
                answer = { StatsAnswer.Known(stats).also { asked.incrementAndGet() } },
                intervalMs = CHECK_MS,
            ),
        )
    }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CHECK_MS))
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        assertTrue(message, condition())
    }

    private fun composeMainScreen(vm: MarkdownViewModel) {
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
    }

    /** The provider's date and size, which the test moves as another app's save would. */
    @Volatile private var stats = DocumentStats(1_000L, 4L)
    private val asked = AtomicInteger()

    @Test
    fun saveStaysAvailableAfterKeepMineAndUndoWhileTheDiskHoldsAnotherVersion() {
        val vm = viewModel()
        composeMainScreen(vm)
        vm.loadFile(aUri)
        awaitTrue("the check has its baseline") { asked.get() > 0 }
        val opened = vm.currentDocument.value!!
        vm.updateContent(opened.id, "mine\n")
        stats = DocumentStats(2_000L, 30L)
        awaitTrue("the banner shows") { vm.changedOutside.value }
        vm.keepMyVersion()
        vm.updateContent(opened.id, opened.content) // Undo, back to what was opened
        vm.setMode(ViewMode.EDITOR)
        compose.waitForIdle()

        assertFalse("precondition: no unsaved edits", vm.currentDocument.value!!.dirty)
        compose.onNodeWithContentDescription("Save").assertIsEnabled()
    }

    /** The other side: with nothing kept and nothing typed, Save stays greyed out (GitHub #19). */
    @Test
    fun saveIsGreyedOutForACleanFileTheDiskAgreesWith() {
        val vm = viewModel()
        composeMainScreen(vm)
        vm.loadFile(aUri)
        awaitTrue("the check has its baseline") { asked.get() > 0 }
        vm.setMode(ViewMode.EDITOR)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
        const val CHECK_MS = 50L
    }
}
