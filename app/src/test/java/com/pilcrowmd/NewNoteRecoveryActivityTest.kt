// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppContainer
import com.pilcrowmd.di.DefaultAppContainer
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.NewNoteDraft
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.viewmodel.MarkdownViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/**
 * S8-A178: the real Activity asks about a note an earlier run left; a rotation keeps the question, and a
 * file another app hands over opens first. No Compose rule here, and the Activity is not closed at the end:
 * either one leaves Compose busy for the tests that run after it in the same process. The dialog's buttons
 * are pressed in `NewNoteQuestionTest`.
 */
@RunWith(RobolectricTestRunner::class)
class NewNoteRecoveryActivityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val theirs = Uri.parse("content://a178/theirs.md")
    private val note = NewNoteDraft.newAddress()
    private lateinit var drafts: DraftRepository
    private lateinit var storageScope: CoroutineScope

    private object Files : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText("# file\n", isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String) = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri) = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri) = true
        override fun hasPersistedWritePermission(uri: Uri) = true
        override suspend fun strandedSlots() = Result.success(emptyList<StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<PilcrowApplication>()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val storage: StorageManager = LocalStorageManager(
            app,
            PreferenceDataStoreFactory.create(scope = storageScope) { tempFolder.newFile("a178.preferences_pb") },
        )
        val store = LocalDraftRepository(tempFolder.newFolder("nobackup"))
        drafts = store
        runBlocking { store.write(Draft(note, "typed\n", "LF", "0:base", savedAt = 1L)) }
        val real = DefaultAppContainer(app)
        app.container = object : AppContainer by real {
            override val fileRepository: FileRepository = Files
            override val storageManager: StorageManager = storage
            override val draftRepository: DraftRepository = store
        }
    }

    private fun launch(intent: Intent) = Robolectric.buildActivity(MainActivity::class.java, intent).setup()

    @After
    fun tearDown() = storageScope.cancel()

    private fun ActivityController<MainActivity>.viewModel(): MarkdownViewModel {
        val container = ApplicationProvider.getApplicationContext<PilcrowApplication>().container
        return ViewModelProvider(get(), MarkdownViewModel.provideFactory(container))[MarkdownViewModel::class.java]
    }

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(17L))
            if (actual() == expected) return
            Thread.sleep(5L)
        }
        assertEquals(message, expected, actual())
    }

    @Test
    fun `the start asks in a dialog, and a rotation keeps the question`() {
        val controller = launch(Intent(Intent.ACTION_MAIN))
        awaitValue(note, "the kept note is asked about") { controller.viewModel().newNoteOffer.value?.uri }
        awaitValue(true, "in a dialog") { ShadowDialog.getLatestDialog()?.isShowing == true }

        val before = ShadowDialog.getLatestDialog()
        controller.recreate()
        awaitValue(true, "the dialog is up again after a rotation") {
            ShadowDialog.getLatestDialog().let { it !== before && it.isShowing }
        }
        assertEquals(note, controller.viewModel().newNoteOffer.value?.uri)
        assertNotNull("and nothing was answered", runBlocking { drafts.read(note) })
    }

    @Test
    fun `a file another app hands over opens first and the question follows`() {
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(theirs, "text/markdown")
        val controller = launch(open)
        awaitValue(theirs, "the file opens") { controller.viewModel().currentDocument.value?.uri }
        assertNull("before any question", controller.viewModel().newNoteOffer.value)
        awaitValue(note, "then the note is asked about") { controller.viewModel().newNoteOffer.value?.uri }
        assertEquals(theirs, controller.viewModel().currentDocument.value?.uri)
    }
}
