// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import android.os.Looper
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
import com.pilcrowmd.storage.ScrollAnchor
import com.pilcrowmd.testing.cancelAndWait
import com.pilcrowmd.viewmodel.FileLoadState
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * S8-A180 item 4: the reader reports its place on every frame of a scroll, and that must not compose the
 * screen and run the reader's update again. Every update sets the note its pictures are relative to
 * (`imageBase`), so reads of that count the updates; the last test is the control that they do.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderScrollCompositionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val docUri = Uri.parse("content://t/doc.md")
    private val docText = "# One\n\nText.\n\n# Two\n\nMore.\n"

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
            tempFolder.newFile("reader_scroll.preferences_pb")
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

    private fun readerUpdates() = verifyCount { renderer.imageBase }

    private lateinit var renderer: MarkwonRenderer

    /** How often [call] was made on the spied renderer so far. */
    private fun verifyCount(call: io.mockk.MockKVerificationScope.() -> Unit): Int {
        var n = 0
        while (runCatching { io.mockk.verify(atLeast = n + 1, verifyBlock = call) }.isSuccess) n++
        return n
    }

    private fun showReader(): MarkdownViewModel {
        val vm = viewModel()
        renderer = spyk(MarkwonRenderer(compose.activity))
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    viewModel = vm,
                    prompts = remember { prompts() },
                    context = compose.activity,
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                )
            }
        }
        vm.loadFile(docUri)
        awaitTrue("the reader shows the document") {
            vm.fileLoadState.value is FileLoadState.Success && vm.readerModel.value != null
        }
        repeat(SETTLE_PASSES) {
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
        return vm
    }

    @Test
    fun aScrollStepDoesNotUpdateTheReader() {
        val vm = showReader()
        val before = readerUpdates()
        assertTrue("precondition: the reader was updated when it came on screen", before > 0)

        for (i in 1..STEPS) {
            compose.runOnUiThread { vm.updatePreviewScroll(ScrollAnchor(1, -i)) }
            compose.waitForIdle()
        }

        assertEquals("the place is live", ScrollAnchor(1, -STEPS), vm.previewScroll.value)
        assertEquals("no update for $STEPS scroll steps", before, readerUpdates())
    }

    @Test
    fun aSettingTheReaderShowsStillUpdatesIt() {
        val vm = showReader()
        val before = readerUpdates()

        vm.setPreviewFontScale(1.3f)

        awaitTrue("the update ran") { readerUpdates() > before }
    }

    private companion object {
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
        const val SETTLE_PASSES = 5
        const val STEPS = 10
    }
}
