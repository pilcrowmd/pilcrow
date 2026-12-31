// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.LocalFileRepository
import com.pilcrowmd.repository.SaveFaultRig
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.testing.cancelAndWait
import com.pilcrowmd.testing.withRealSize
import com.pilcrowmd.ui.components.AccessibleCodeEditor
import com.pilcrowmd.ui.components.PilcrowCodeEditor
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * S8-A179, Safeguard 2: an accessibility service that reads the editor's whole text and sets it back
 * (ACTION_SET_TEXT) never changes more of the FILE ON DISK than it changed itself. Real ViewModel,
 * real [AccessibleCodeEditor] and Sora undo manager, and the real [LocalFileRepository] writing a real
 * temp file; the bytes compared are `File.readBytes()` of that file. Every expected byte array is
 * built here from the original by plain string operations, not by the code under test.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelAccessibilitySetTextSaveTest {

    // Every ViewModel is registered here so teardown cancels its `viewModelScope`.
    private val vmStore = ViewModelStore()
    private var vmSeq = 0

    private fun track(vm: MarkdownViewModel): MarkdownViewModel {
        vmStore.put("vm-${vmSeq++}", vm)
        return vm
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var storage: LocalStorageManager
    private lateinit var storageScope: CoroutineScope
    private lateinit var resolver: ContentResolver
    private lateinit var walBaseDir: File
    private lateinit var rig: SaveFaultRig

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()

        // Test isolation: fresh DataStore per test (temp file)
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("accessibility_set_text_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)

        // Relaxed, so a resolver call the load/save path makes that this file does not care about
        // (a permission grant, say) cannot fail the test; the two opens that move bytes are stubbed
        // per test in [openNote], and `query` answers "no row", as in [MarkdownViewModelSaveFaultTest].
        resolver = mockk(relaxed = true)
        every { resolver.query(any<Uri>(), any(), any<String>(), any(), any<String>()) } returns null
        walBaseDir = tempFolder.newFolder("nobackup")
        rig = SaveFaultRig(resolver, walBaseDir, tempFolder.newFolder("provider"))
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    /** A ViewModel over the REAL repository; the resolver underneath serves [SaveFaultRig]'s real files. */
    private fun createViewModel(): MarkdownViewModel {
        val parseHeadingsUseCase = ParseMarkdownHeadingsUseCase()
        return track(
            MarkdownViewModel(
                repository = LocalFileRepository(resolver, walBaseDir),
                storage = storage,
                parseHeadingsUseCase = parseHeadingsUseCase,
                searchUseCase = SearchMarkdownUseCase(parseHeadingsUseCase),
                pdfExporter = mockk(relaxed = true),
                appInfo = object : AppInfo {
                    override val versionName: String = "test"
                },
            ),
        )
    }

    // No setMain here: the real repository needs the default test task's JVM. Poll and idle the main
    // looper until the state the call publishes is there, as [MarkdownViewModelSaveFaultTest] does.
    private fun MarkdownViewModel.awaitState(what: String, reached: (FileLoadState) -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!reached(fileLoadState.value) && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("$what, was ${fileLoadState.value}", reached(fileLoadState.value))
    }

    private fun MarkdownViewModel.awaitLoaded() = awaitState("the note must load") { it is FileLoadState.Success }

    private fun MarkdownViewModel.awaitSaveSettled() =
        awaitState("the save must end") { it is FileLoadState.SaveSuccess || it is FileLoadState.SaveError }

    // Sora measures the text on its own thread pool and is not editable until it is done.
    private fun awaitEditable(editor: PilcrowCodeEditor) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!editor.isEditable && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        assertTrue("precondition: the editor must accept input", editor.isEditable)
    }

    /** The loaded document in the editor, as Edit shows it. */
    private fun editorFor(vm: MarkdownViewModel): AccessibleCodeEditor {
        val editor = AccessibleCodeEditor(context).withRealSize()
        editor.setFileText(vm.currentDocument.value!!.content)
        awaitEditable(editor)
        return editor
    }

    /** What the service reads: the node's text. */
    private fun PilcrowCodeEditor.nodeText(): String = createAccessibilityNodeInfo().text.toString()

    /** What the service does: ACTION_SET_TEXT with [text]; the action's own answer comes back. */
    private fun PilcrowCodeEditor.serviceSets(text: String): Boolean {
        awaitEditable(this)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    /** The save the Save button runs: the editor's text into the ViewModel, then the write. */
    private fun MarkdownViewModel.saveFrom(editor: PilcrowCodeEditor) {
        updateContent(currentDocument.value!!.id, editor.fileText())
        saveFile()
        awaitSaveSettled()
    }

    /** A note opened from a real temp file: the ViewModel, the editor showing it, and the file. */
    private class OpenNote(val vm: MarkdownViewModel, val editor: AccessibleCodeEditor, val target: File)

    /** Save as the Save button does, require a clean save, and return the bytes now on disk. */
    private fun OpenNote.saveAndReadDisk(): ByteArray {
        vm.saveFrom(editor)
        assertTrue(
            "the save must end in SaveSuccess, was ${vm.fileLoadState.value}",
            vm.fileLoadState.value is FileLoadState.SaveSuccess,
        )
        return target.readBytes()
    }

    private fun openNote(original: String, name: String, body: OpenNote.() -> Unit) {
        val target = tempFolder.newFile(name).apply { writeBytes(original.toByteArray(Charsets.UTF_8)) }
        val uri = Uri.parse("content://test/document/$name")
        every { resolver.openFileDescriptor(uri, "r") } answers { SaveFaultRig.openR(target) }
        rig.openWriteWorks(uri, target) // "wt" truncates, then production writes: the real save
        rig.grantReadWrite(uri)

        val vm = createViewModel()
        vm.loadFile(uri)
        vm.awaitLoaded()
        val editor = editorFor(vm)
        try {
            OpenNote(vm, editor, target).body()
        } finally {
            editor.release()
        }
    }

    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    private val longAscii = "lorem ipsum dolor ".repeat(400) // 7,200 chars, one line
    private val longNote = "# Title\n" + longAscii + "\nend\n"

    @Test
    fun aServiceSettingBackWhatItReadSavesTheSameBytesOnALongLineNote() {
        openNote(longNote, "same.md") {
            val content = vm.currentDocument.value!!.content
            assertNotEquals("precondition: the editor shows the long line cut", content, editor.text.toString())

            assertTrue(editor.serviceSets(editor.nodeText()))

            assertArrayEquals(bytes(longNote), saveAndReadDisk())
        }
    }

    @Test
    fun aServiceReplacingOneWordInALongLineChangesOnlyThatWordOnDisk() {
        openNote(longNote, "word.md") {
            val read = editor.nodeText()
            // 2,502 = 139 * 18: the start of a "lorem", well past the first cut of the long line.
            val at = read.indexOf(longAscii) + 2_502
            assertEquals("precondition: the word to replace", "lorem", read.substring(at, at + 5))

            assertTrue(editor.serviceSets(read.substring(0, at) + "LOREM-CHANGED" + read.substring(at + 5)))

            val expected = longNote.substring(0, at) + "LOREM-CHANGED" + longNote.substring(at + 5)
            assertArrayEquals(bytes(expected), saveAndReadDisk())
        }
    }

    @Test
    fun aServiceAppendingToACrlfLongLineNoteKeepsCrlfEverywhereOnDisk() {
        val original = "A\r\n" + longAscii + "\r\nB\r\n"
        openNote(original, "crlf.md") {
            val read = editor.nodeText()
            assertEquals("precondition: the service reads the note with LF", original.replace("\r\n", "\n"), read)

            assertTrue(editor.serviceSets(read + "added\n"))

            assertArrayEquals(bytes(original + "added\r\n"), saveAndReadDisk())
        }
    }

    @Test
    fun aServiceChangingOneWordOfAShortNoteSavesThatChangeOnly() {
        openNote("first\nsecond\nthird\n", "short.md") {
            assertTrue(editor.serviceSets(editor.nodeText().replace("second", "2nd")))

            assertArrayEquals(bytes("first\n2nd\nthird\n"), saveAndReadDisk())
        }
    }

    @Test
    fun aNoteLongerThanTheServiceWasGivenRefusesSetTextAndSavesWholeOnDisk() {
        val original = "a line of the note\n".repeat(5_530) + "THE END" // 105,077 chars
        openNote(original, "huge.md") {
            val read = editor.nodeText()
            assertEquals("precondition: the service sees only the start", 100_000, read.length)

            assertFalse("set-text is refused", editor.serviceSets(read.replaceFirst("a line", "one line")))

            assertEquals("the editor kept the whole text", original, editor.fileText())
            assertArrayEquals(bytes(original), saveAndReadDisk())
        }
    }

    @Test
    fun undoingAServiceSetTextOnALongLineNoteSavesTheOriginalBytes() {
        openNote(longNote, "undo.md") {
            assertTrue(editor.serviceSets(editor.nodeText().replaceFirst("lorem ipsum", "lorem CHANGED ipsum")))
            assertNotEquals("precondition: the set-text changed the text", longNote, editor.fileText())
            assertTrue("the set-text is an edit Undo knows", editor.canUndo())

            editor.undo()

            assertArrayEquals(bytes(longNote), saveAndReadDisk())
        }
    }
}
