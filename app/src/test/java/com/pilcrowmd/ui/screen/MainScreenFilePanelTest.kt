// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * S8-A139 T1: with no document open, [MainScreen] shows the file panel when the flag is on and the
 * Welcome screen when it is off. Composed with the real [MainScreen]; the panel is told apart from
 * Welcome by its tabs, Welcome by its "Open file" button.
 *
 * Nothing is loaded, so there is no asynchronous result to wait on: what is asserted is the first
 * composition's branch.
 */
@RunWith(RobolectricTestRunner::class)
class MainScreenFilePanelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var storageScope: CoroutineScope
    private lateinit var storage: LocalStorageManager

    // Wait for the scope, not just cancel it: the TemporaryFolder rule deletes the folder after @After.
    @After
    fun tearDown() {
        val storageJob = storageScope.coroutineContext.job
        storageJob.cancel()
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (!storageJob.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
        assertTrue("the storage scope never settled", storageJob.isCompleted)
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

    private fun viewModel(seed: suspend (LocalStorageManager) -> Unit = {}): MarkdownViewModel {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val ds = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("file_panel.preferences_pb")
        }
        val parse = ParseMarkdownHeadingsUseCase()
        storage = LocalStorageManager(context, ds)
        runBlocking { seed(storage) }
        return MarkdownViewModel(
            repository = mockk(relaxed = true),
            storage = storage,
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = object : AppInfo {
                override val versionName = "test"
            },
        )
    }

    private fun composeMainScreen(filePanelEnabled: Boolean, vm: MarkdownViewModel = viewModel()) {
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    viewModel = vm,
                    prompts = remember { prompts() },
                    context = compose.activity,
                    renderer = MarkwonRenderer(compose.activity),
                    mermaidRenderer = NullMermaidRenderer,
                    filePanelEnabled = filePanelEnabled,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun flagOnShowsThePanelAndNotWelcome() {
        composeMainScreen(filePanelEnabled = true)
        compose.onAllNodesWithText("Favorites").assertCountEquals(1)
        compose.onAllNodesWithText("My folders").assertCountEquals(1)
        // S8-A157: the panel has its own Open file button now, so Welcome is told by its tagline.
        compose.onAllNodesWithText("Beautiful Markdown Reading").assertCountEquals(0)
    }

    @Test
    fun flagOffShowsWelcomeAndNotThePanel() {
        composeMainScreen(filePanelEnabled = false)
        compose.onAllNodesWithText("Open file").assertCountEquals(1)
        compose.onAllNodesWithText("Beautiful Markdown Reading").assertCountEquals(1)
        compose.onAllNodesWithText("Favorites").assertCountEquals(0)
    }

    // Settings replaces the panel in MainScreen's chain, so the panel leaves composition; the tab
    // chosen before must still be the one shown on return. Clicks are synchronous Compose input and
    // waitForIdle is a real barrier; the opposite tab (Recent) is what a reset would show.
    @Test
    fun theSelectedTabSurvivesAVisitToSettings() {
        composeMainScreen(filePanelEnabled = true)
        compose.onNodeWithText("Favorites").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Favorites").assertIsSelected()

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Favorites").assertCountEquals(0)

        compose.onNodeWithContentDescription("Close Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Favorites").assertIsSelected()
        compose.onNodeWithText("Recent").assertIsNotSelected()
    }

    @Test
    fun thePanelSaysTheLastFileWasNotReopened() {
        // S8-A148 T13 (deferred to the flip by T4): a start whose last restore never finished reopens
        // nothing and says so. Welcome said it; the panel replaces Welcome, so the panel must.
        val vm = viewModel { storage ->
            storage.saveLastFileUri(Uri.parse("content://test/crashed.md"))
            storage.setRestoreInProgress(true)
        }
        composeMainScreen(filePanelEnabled = true, vm = vm)
        // THE BARRIER: the restore guard runs in the ViewModel's init coroutine; wait for its result,
        // or a missing line would only mean the guard had not run yet.
        val deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (!vm.lastFileNotReopened.value && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
        assertTrue("control: the restore guard never reported the skipped file", vm.lastFileNotReopened.value)
        compose.waitForIdle()
        compose.onAllNodesWithText(NOT_REOPENED).assertCountEquals(1)
    }

    private companion object {
        const val NOT_REOPENED = "Your last file was not reopened because it did not open cleanly."
        const val AWAIT_TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
