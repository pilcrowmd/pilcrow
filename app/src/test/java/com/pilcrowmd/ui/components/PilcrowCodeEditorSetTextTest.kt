// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.EditorSupport.Companion.MAX_EDITOR_LINE_CHARS
import com.pilcrowmd.testing.withRealSize
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.subscribeAlways
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/**
 * S8-A179, Safeguard 2: an accessibility service that edits by reading the whole text and setting it
 * back (ACTION_SET_TEXT) never changes more of the file than it changed itself. Each test plays the
 * service: it reads the node the editor hands out, and sets a text made from that one. Expected file
 * texts are built here from the original by plain string operations.
 */
@RunWith(RobolectricTestRunner::class)
class PilcrowCodeEditorSetTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun editorShowing(file: String): AccessibleCodeEditor = AccessibleCodeEditor(context).withRealSize().also {
        it.setFileText(file)
        awaitEditable(it)
    }

    // Sora measures the text on its own thread pool and is not editable until it is done.
    private fun awaitEditable(editor: PilcrowCodeEditor) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!editor.isEditable && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(2)
        }
        assertTrue("precondition: the editor must accept input", editor.isEditable)
    }

    private fun PilcrowCodeEditor.nodeText(): String = createAccessibilityNodeInfo().text.toString()

    private fun PilcrowCodeEditor.offersSetText(): Boolean =
        createAccessibilityNodeInfo().actionList.contains(AccessibilityAction.ACTION_SET_TEXT)

    private fun PilcrowCodeEditor.serviceSets(text: String): Boolean {
        awaitEditable(this)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    /** One paragraph on one line, longer than the editor shows uncut, between two short lines. */
    private fun longLineNote(): String {
        val paragraph = buildString { while (length < MAX_EDITOR_LINE_CHARS * 3 + 500) append("word ") } + "END"
        return "# Title\n$paragraph\nlast line\n"
    }

    @Test
    fun aServiceIsGivenTheFilesTextNotTheDisplayLines() {
        val file = longLineNote()
        val editor = editorShowing(file)
        assertNotEquals("precondition: the long line is shown cut", file, editor.text.toString())

        assertEquals(file, editor.nodeText())
    }

    @Test
    fun settingBackWhatWasReadLeavesALongLineWhole() {
        val file = longLineNote()
        val editor = editorShowing(file)

        assertTrue(editor.serviceSets(editor.nodeText()))

        assertEquals(file, editor.fileText())
    }

    @Test
    fun aWordReplacedInALongLineChangesOnlyThatWord() {
        val file = longLineNote()
        val editor = editorShowing(file)
        val displayText = editor.text.toString()

        assertTrue(editor.serviceSets(editor.nodeText().replace("END", "FINISH")))

        assertEquals(file.replace("END", "FINISH"), editor.fileText())
        // The line is still shown cut where it was: the edit was after the last cut.
        assertEquals(displayText.replace("END", "FINISH"), editor.text.toString())
    }

    @Test
    fun undoTakesASetTextBackOnALongLineNote() {
        val file = longLineNote()
        val editor = editorShowing(file)
        assertTrue(editor.serviceSets(editor.nodeText().replaceFirst("word word", "word CHANGED word")))
        assertNotEquals(file, editor.fileText())

        assertTrue("the set-text is an edit Undo knows", editor.canUndo())
        editor.undo()

        assertEquals(file, editor.fileText())
    }

    @Test
    fun aShortNoteTakesTheNewTextAndUndoBringsTheOldBack() {
        val file = "first\nsecond\nthird\n"
        val editor = editorShowing(file)
        assertEquals(file, editor.nodeText())

        assertTrue(editor.serviceSets("first\n2nd\nthird\n"))
        assertEquals("first\n2nd\nthird\n", editor.fileText())

        editor.undo()
        assertEquals(file, editor.fileText())
    }

    @Test
    fun crlfSetIntoALongLineNoteIsFoldedAndTheLineStaysWhole() {
        val file = longLineNote()
        val editor = editorShowing(file)

        assertTrue(editor.serviceSets(editor.nodeText().replace("\n", "\r\n") + "added\r\n"))

        assertEquals(file + "added\n", editor.fileText())
    }

    @Test
    fun aNewLongLineIsTakenWholeAndShownCut() {
        val editor = editorShowing("short\n")
        val longLine = "x".repeat(MAX_EDITOR_LINE_CHARS * 2 + 10)

        assertTrue(editor.serviceSets("short\n$longLine\n"))

        assertEquals("short\n$longLine\n", editor.fileText())
        assertNotEquals("the new long line is shown cut", editor.fileText(), editor.text.toString())
    }

    @Test
    fun aNoteLongerThanTheServiceWasGivenRefusesSetTextAndKeepsItsText() {
        val limit = 100_000
        val file = buildString { while (length <= limit + 5_000) append("a line of the note\n") } + "THE END"
        val editor = editorShowing(file)
        assertEquals("precondition: Sora's limit", limit, editor.props.maxAccessibilityTextLength)
        val seen = editor.nodeText()
        assertEquals("precondition: the service sees only the start", limit, seen.length)

        assertFalse("not offered", editor.offersSetText())
        assertFalse("and refused", editor.serviceSets(seen.replaceFirst("a line", "one line")))

        assertEquals(file, editor.fileText())
    }

    @Test
    fun aNoteAtTheLimitStillTakesSetText() {
        val file = "b".repeat(100_000)
        val editor = editorShowing(file)
        assertTrue(editor.offersSetText())

        assertTrue(editor.serviceSets("B" + editor.nodeText().drop(1)))

        assertEquals("B" + file.drop(1), editor.fileText())
    }

    @Test
    fun setTextIsRefusedWhileTheEditorTakesNoEdits() {
        val editor = editorShowing("kept\n")
        editor.isEditable = false
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "replaced")
        }

        assertFalse(editor.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))

        assertEquals("kept\n", editor.fileText())
    }

    @Test
    fun setTextIsRefusedWhenNoTextIsGivenToServices() {
        // An empty note: with no limit at all, only the limit itself can refuse (0 is not over 0).
        val editor = editorShowing("")
        editor.props.maxAccessibilityTextLength = 0 // the service is given no text to send back

        assertFalse(editor.serviceSets("other\n"))

        assertEquals("", editor.fileText())
    }

    @Test
    fun setTextThatCarriesNoTextIsRefusedAndTheNoteKept() {
        val editor = editorShowing("kept\n")

        assertFalse(editor.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, null))
        assertFalse(editor.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle()))

        assertEquals("kept\n", editor.fileText())
    }

    @Test
    fun anEmptyTextThatWasSentClearsTheNoteAndUndoBringsItBack() {
        val editor = editorShowing("kept\n")

        assertTrue(editor.serviceSets(""))
        assertEquals("", editor.fileText())

        editor.undo()
        assertEquals("kept\n", editor.fileText())
    }

    @Test
    fun anEmojiReplacedByItsNeighbourGoesInWholeNotAsHalfAPair() {
        // U+1F600 and U+1F601 share their first UTF-16 unit; only the second differs.
        val editor = editorShowing("a\uD83D\uDE00b\n")
        val inserted = mutableListOf<String>()
        editor.subscribeAlways<ContentChangeEvent> { event ->
            if (event.action == ContentChangeEvent.ACTION_INSERT) inserted += event.changedText.toString()
        }

        assertTrue(editor.serviceSets("a\uD83D\uDE01b\n"))

        assertEquals("a\uD83D\uDE01b\n", editor.fileText())
        assertEquals("the whole character goes in", listOf("\uD83D\uDE01"), inserted)
    }

    @Test
    fun theSelectionAServiceReadsAndSetsIsInFileOffsets() {
        val file = longLineNote()
        val editor = editorShowing(file)
        val end = file.indexOf("END")

        val arguments = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, end)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end + 3)
        }
        assertTrue(editor.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, arguments))

        val left = editor.cursor.left
        val right = editor.cursor.right
        assertEquals("END", editor.text.substring(left, right))
        val node = editor.createAccessibilityNodeInfo()
        assertEquals(end, node.textSelectionStart)
        assertEquals(end + 3, node.textSelectionEnd)
    }
}
