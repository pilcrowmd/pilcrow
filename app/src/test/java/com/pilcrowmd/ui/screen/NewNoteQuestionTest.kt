// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.di.Clock
import com.pilcrowmd.di.InstallSource
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.NewNoteDraft
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * S8-A178: the question about a kept note that never had a file, on the real screen: the existing dialog,
 * the app's name for a new note, and each button reaching the note it asks about. Restore is pressed in
 * the ViewModel's own test: real text in the editor never settles under Robolectric (M-399).
 */
@RunWith(RobolectricTestRunner::class)
class NewNoteQuestionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val note = NewNoteDraft.newAddress()
    private lateinit var drafts: LocalDraftRepository
    private lateinit var storageScope: CoroutineScope
    private lateinit var storage: LocalStorageManager

    @Before
    fun setup() {
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        storage = LocalStorageManager(
            ApplicationProvider.getApplicationContext<android.content.Context>(),
            PreferenceDataStoreFactory.create(scope = storageScope) { tempFolder.newFile("q.preferences_pb") },
        )
        drafts = LocalDraftRepository(tempFolder.newFolder("nobackup"))
        runBlocking { drafts.write(Draft(note, "typed\n", "LF", "0:base", savedAt = 1L)) }
    }

    @After
    fun tearDown() {
        val storageJob = storageScope.coroutineContext.job
        storageJob.cancel()
        awaitTrue("the storage scope never settled") { storageJob.isCompleted }
    }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20L))
            if (condition()) return
            Thread.sleep(5L)
        }
        assertTrue(message, condition())
    }

    private fun asked(): Boolean {
        compose.waitForIdle()
        return compose.onAllNodesWithText("Unsaved changes in Untitled.md").fetchSemanticsNodes().isNotEmpty()
    }

    private fun start(): MarkdownViewModel {
        val parse = ParseMarkdownHeadingsUseCase()
        val appInfo = object : AppInfo {
            override val versionName = "test"
        }
        val vm = MarkdownViewModel(
            repository = mockk(relaxed = true) {
                coEvery { strandedSlots() } returns Result.success(emptyList())
            },
            storage = storage,
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = appInfo,
            drafts = drafts,
        )
        val installSource = object : InstallSource {
            override fun isPlayInstall() = false
            override fun firstInstallTimeMillis(): Long? = null
        }
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    viewModel = vm,
                    prompts = remember { WelcomePromptsViewModel(storage, installSource, appInfo, Clock { 0L }) },
                    context = compose.activity,
                    renderer = MarkwonRenderer(compose.activity),
                    mermaidRenderer = NullMermaidRenderer,
                )
            }
        }
        vm.evaluateStrandedSlotsOnStart(openingFileFromIntent = false)
        awaitTrue("the note is not asked about") { asked() }
        return vm
    }

    @Test
    fun `Discard in the dialog removes the note and closes the question`() {
        start()
        compose.onNodeWithText("Discard").performClick()
        awaitTrue("the note is still kept") { runBlocking { drafts.read(note) } == null }
        awaitTrue("the question is still up") { !asked() }
    }

    @Test
    fun `Save a copy in the dialog opens the picker and keeps the note until it is answered`() {
        start()
        compose.onNodeWithText("Save a copy").performClick()
        compose.waitForIdle()
        val picker = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker?.action)
        assertTrue("nothing is removed yet", runBlocking { drafts.read(note) } != null)
    }
}
