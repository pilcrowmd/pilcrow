// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pilcrowmd.di.Clock
import com.pilcrowmd.di.InstallSource
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.repository.KeptFiles
import com.pilcrowmd.storage.LocalFavoritesStore
import com.pilcrowmd.viewmodel.FileLoadState
import com.pilcrowmd.viewmodel.FilePanelViewModel
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.SavedCopyRig
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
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

/**
 * S8-A210 on the real [MainScreen]: a note another app lent once is no grey row afterwards, and the copy a tap
 * opens says what it is. The row and its copy live and go together, Undo included.
 */
@RunWith(RobolectricTestRunner::class)
class MainScreenSavedCopyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val plan = Uri.parse("content://chat/1/plan.md")
    private lateinit var rig: SavedCopyRig
    private lateinit var vm: MarkdownViewModel

    @Before
    fun setUp() {
        rig = SavedCopyRig(tempFolder.root)
        vm = rig.newVm()
        compose.setContent {
            MaterialTheme {
                MainScreen(
                    viewModel = vm,
                    prompts = remember { prompts() },
                    context = compose.activity,
                    renderer = MarkwonRenderer(compose.activity),
                    mermaidRenderer = NullMermaidRenderer,
                    filePanelViewModel = remember { panel() },
                )
            }
        }
        rig.lenders.lend(plan, "# Plan\n")
        vm.openFromIntent(plan)
        awaitTrue("the note never opened") { vm.currentDocument.value?.uri == plan }
        awaitTrue("no copy was kept") { vm.recentFiles.value.any { it.hasCopy } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Favorite").assertExists() // the control for the copy's missing star
        vm.closeFile()
        rig.lenders.texts.clear() // the loan is over
        compose.waitForIdle()
    }

    @After
    fun tearDown() = rig.close()

    private fun panel(): FilePanelViewModel {
        val favorites = LocalFavoritesStore(compose.activity, rig.newStore("favorites"))
        return FilePanelViewModel(
            favorites,
            rig.repository,
            KeptFiles(favorites, rig.storage, rig.repository, rig.drafts),
        )
    }

    private fun prompts() = WelcomePromptsViewModel(
        rig.storage,
        object : InstallSource {
            override fun isPlayInstall() = false
            override fun firstInstallTimeMillis(): Long? = null
        },
        rig.appInfo,
        Clock { 0L },
    )

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10L)
        }
        assertTrue(message, condition())
    }

    @Test
    fun aTapOnTheRowOpensTheMarkedCopy() {
        compose.onNodeWithText("needs reopening", substring = true).assertDoesNotExist()
        compose.onNodeWithText("plan.md").performClick()
        awaitTrue("the copy never opened") {
            vm.currentDocument.value?.savedCopy != null && vm.fileLoadState.value == FileLoadState.Success
        }
        compose.waitForIdle()
        compose.onNodeWithText("Saved copy, ", substring = true).assertExists().assertIsEnabled()
        compose.onNodeWithText("The original may be newer.", substring = true).assertExists()
        // It is no file that could be edited in place, starred or have its notice closed.
        compose.onNodeWithText("Tap to allow editing", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Close notice").assertDoesNotExist()
        compose.onNodeWithContentDescription("Favorite").assertDoesNotExist()
    }

    /** S8-A211, the whole way: Settings, the question, the grey row and its sheet. */
    @Test
    fun switchedOffInSettingsTheRowSaysWhyItNoLongerOpens() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Keep copies of notes from other apps").performScrollTo().performClick()
        compose.onNodeWithText("Delete saved copies?").assertExists()
        assertEquals("nothing goes before the answer", 1, rig.files.keys().size)
        compose.onNodeWithText("Delete").performClick()
        awaitTrue("the copy stayed") { rig.files.keys().isEmpty() }
        awaitTrue("the row still opens") { vm.recentFiles.value.none { it.opens } }
        compose.onNodeWithContentDescription("Close Settings").performScrollTo().performClick()
        compose.onNodeWithText("plan.md").performClick()
        compose.onNodeWithText("PilcrowMD no longer has access to this file", substring = true).assertExists()
        compose.onNodeWithText("Remove from Recent").performClick()
        awaitTrue("the row stayed") { vm.recentFiles.value.isEmpty() }
    }

    @Test
    fun undoKeepsTheCopyAndARemovalThatStandsTakesIt() {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("plan.md").performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals("the copy waits for Undo", 1, rig.files.keys().size)
        compose.onNodeWithText("Undo").performClick()
        compose.mainClock.advanceTimeBy(SNACKBAR_MS)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Undo keeps the copy", 1, rig.files.keys().size)
        assertTrue("and the row", vm.recentFiles.value.single().opens)

        compose.onNodeWithText("plan.md").performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals(1, rig.files.keys().size)
        compose.mainClock.advanceTimeBy(SNACKBAR_MS)
        awaitTrue("the copy stayed without its row") { rig.files.keys().isEmpty() }
    }

    private companion object {
        const val SETTLE_MS = 1_000L
        const val SNACKBAR_MS = 12_000L
    }
}
