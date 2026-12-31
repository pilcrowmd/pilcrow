// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppContainer
import com.pilcrowmd.di.DefaultAppContainer
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.MainActivityRule
import com.pilcrowmd.testing.cancelAndWait
import com.pilcrowmd.viewmodel.MarkdownViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.io.FileNotFoundException
import java.time.Duration

/**
 * S8-A206: how long the splash of the real Activity stays. While it is held, its listener refuses every
 * draw of the content view, so that is what [held] asks. Time is Robolectric's clock, which only
 * [untilReleased] and [frames] move.
 */
@RunWith(RobolectricTestRunner::class)
class SplashHoldTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainActivity = MainActivityRule()

    private val file = Uri.parse("content://a206/note.md")
    private val themeGate = CompletableDeferred<Unit>()
    private lateinit var files: Files
    private lateinit var storage: StorageManager
    private lateinit var storageScope: CoroutineScope
    private var lastHeldMs = 0L

    /** Answers a read with [answer] once [gate] opens; null: the read never ends. Any other file is there at once. */
    private inner class Files : FileRepository {
        var gate = CompletableDeferred(Unit)
        var answer: Result<FileText>? = Result.success(FileText("# note\n", isUtf8 = true))
        override suspend fun readFile(uri: Uri): Result<FileText> {
            if (uri != file) return Result.success(FileText("# last\n", isUtf8 = true))
            gate.await()
            return answer ?: CompletableDeferred<Result<FileText>>().await()
        }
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
        files = Files()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val stored: StorageManager = LocalStorageManager(
            app,
            PreferenceDataStoreFactory.create(scope = storageScope) { tempFolder.newFile("a206.preferences_pb") },
        )
        runBlocking { stored.setThemeMode(ThemeMode.LIGHT) } // not the default the screen starts with
        storage = object : StorageManager by stored {
            override val themeMode = stored.themeMode.onStart { themeGate.await() }
        }
        val real = DefaultAppContainer(app)
        app.container = object : AppContainer by real {
            override val fileRepository: FileRepository = files
            override val storageManager: StorageManager = storage
        }
    }

    @After
    fun tearDown() = storageScope.cancelAndWait()

    private fun rememberLast(uri: Uri) = runBlocking { storage.saveLastFileUri(uri) }

    private val view = Intent(Intent.ACTION_VIEW).setDataAndType(file, "text/markdown")
    private val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "shared")

    private fun ActivityController<MainActivity>.viewModel(): MarkdownViewModel {
        val container = ApplicationProvider.getApplicationContext<PilcrowApplication>().container
        return ViewModelProvider(get(), MarkdownViewModel.provideFactory(container))[MarkdownViewModel::class.java]
    }

    private fun ActivityController<MainActivity>.held(): Boolean =
        get().findViewById<View>(android.R.id.content).viewTreeObserver.dispatchOnPreDraw()

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        Thread.sleep(REAL_MS) // work on other threads, which the test's clock does not wait for
    }

    /** Milliseconds from just before the start until the splash lets go; [lastHeldMs] is one frame earlier. */
    private fun untilReleased(controller: ActivityController<MainActivity>, startedAt: Long): Long {
        lastHeldMs = 0
        while (controller.held()) {
            lastHeldMs = SystemClock.uptimeMillis() - startedAt
            frame()
            assertTrue("the splash hangs", SystemClock.uptimeMillis() - startedAt < 3 * LIMIT_MS)
        }
        return SystemClock.uptimeMillis() - startedAt
    }

    /**
     * The splash stayed its full time and then ended. The end is judged by the last frame that was still held:
     * the frame after it can lay out a note and take far longer on a slow machine (1037 ms in all, seen on CI).
     */
    private fun assertWholeSplash(released: Long) {
        assertTrue("released after $released ms", released >= LIMIT_MS)
        assertTrue("still held after $lastHeldMs ms", lastHeldMs < LIMIT_MS + SLACK_MS)
    }

    @Test
    fun `a note from another app ends the splash as soon as it is laid out`() {
        themeGate.complete(Unit)
        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build(view).setup()

        val released = untilReleased(controller, startedAt)

        assertTrue("released after $released ms", released < LIMIT_MS)
        val vm = controller.viewModel()
        assertEquals("the note is open", file, vm.currentDocument.value?.uri)
        assertNotNull("and prepared for the reader", vm.readerModel.value)
        assertEquals("in the user's theme", ThemeMode.LIGHT, vm.themeMode.value)
    }

    @Test
    fun `the last note, there at once, does not end the splash of another one`() {
        themeGate.complete(Unit)
        files.gate = CompletableDeferred()
        rememberLast(Uri.parse("content://a206/last.md"))
        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build(view).setup()
        repeat(FRAMES_WITHOUT) { frame() }
        assertTrue("the splash stays: the note is not read yet", controller.held())

        files.gate.complete(Unit)
        untilReleased(controller, startedAt)

        assertEquals("the note is open", file, controller.viewModel().currentDocument.value?.uri)
    }

    @Test
    fun `a rotation shows the note again as soon as it is laid out`() {
        themeGate.complete(Unit)
        val controller = mainActivity.build(view).setup()
        untilReleased(controller, SystemClock.uptimeMillis())

        val rotatedAt = SystemClock.uptimeMillis()
        controller.recreate()
        val released = untilReleased(controller, rotatedAt)

        assertTrue("released after $released ms", released < LIMIT_MS)
        assertNotNull("with the note", controller.viewModel().readerModel.value)
    }

    @Test
    fun `a return after the system ended the app opens no file and keeps the whole splash`() {
        themeGate.complete(Unit)
        rememberLast(file)
        val saved = Bundle()
        val first = mainActivity.build(view).setup()
        untilReleased(first, SystemClock.uptimeMillis())
        first.saveInstanceState(saved)

        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build(view).setup(saved)
        val released = untilReleased(controller, startedAt)

        assertWholeSplash(released)
        assertNotNull("although the last note was ready", controller.viewModel().readerModel.value)
    }

    @Test
    fun `a note that cannot be opened ends the splash with its message`() {
        themeGate.complete(Unit)
        files.answer = Result.failure(FileNotFoundException("gone"))
        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build(view).setup()

        val released = untilReleased(controller, startedAt)

        assertTrue("released after $released ms", released < LIMIT_MS)
        assertTrue("the message is up", controller.viewModel().loadFailedWithNoDocument.value)
    }

    @Test
    fun `shared text waits for the user's theme and then ends the splash`() {
        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build(share).setup()
        repeat(FRAMES_WITHOUT) { frame() }
        assertEquals("the text is open", "shared", controller.viewModel().currentDocument.value?.content)
        assertTrue("but the splash stays: the theme is not known yet", controller.held())

        themeGate.complete(Unit)
        val released = untilReleased(controller, startedAt)

        assertTrue("released after $released ms", released < LIMIT_MS)
        assertEquals(ThemeMode.LIGHT, controller.viewModel().themeMode.value)
    }

    @Test
    fun `a file that does not come ends the splash at the limit`() {
        themeGate.complete(Unit)
        files.answer = null
        val startedAt = SystemClock.uptimeMillis()

        val released = untilReleased(mainActivity.build(view).setup(), startedAt)

        assertWholeSplash(released)
    }

    @Test
    fun `a start from the icon keeps the whole splash although the last note is ready`() {
        themeGate.complete(Unit)
        rememberLast(file)
        val startedAt = SystemClock.uptimeMillis()
        val controller = mainActivity.build().setup()

        val released = untilReleased(controller, startedAt)

        assertWholeSplash(released)
        assertNotNull("the last note was ready", controller.viewModel().readerModel.value)
    }

    private companion object {
        const val LIMIT_MS = 900L
        const val SLACK_MS = 100L
        const val FRAME_MS = 17L
        const val REAL_MS = 30L
        const val FRAMES_WITHOUT = 15
    }
}
