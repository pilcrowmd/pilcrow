// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.EditorSupport.Companion.MAX_EDITOR_LINE_CHARS
import com.pilcrowmd.testing.withRealSize
import com.pilcrowmd.viewmodel.DocumentId
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Issue #15 / M-340: a trip to the reader and back must not cost the editor its undo history. The
 * hoisted editor outlives the trip; what used to lose the history was the factory calling `setText`,
 * which gives Sora a new `Content`. With the same [DocumentId] and the same text the factory keeps the
 * `Content` (its history, caret and scroll); for another document, even one with the same text, it
 * must not (two documents never share an undo history).
 *
 * The edit is typed through the editor's own text, as `MarkdownEditorSyntaxHighlightingTest` does,
 * and the editor is given a real size first (see [withRealSize]).
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownEditorKeepsTextTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Counts the copies of the whole file text taken out of the editor. */
    private class CountingEditor(context: Context) : PilcrowCodeEditor(context) {
        var copies = 0

        /** Runs once, before the first post that runs from now on. */
        var beforeNextPost: () -> Unit = {}

        override fun post(action: Runnable): Boolean = super.post {
            beforeNextPost.also { beforeNextPost = {} }()
            action.run()
        }

        override fun fileText(): String {
            copies++
            return super.fileText()
        }
    }

    private val hoisted = CountingEditor(ApplicationProvider.getApplicationContext()).withRealSize()
    private var mode by mutableStateOf(ViewMode.EDITOR)
    private var documentId by mutableStateOf(DocumentId.mint())
    private var text by mutableStateOf("# Title\n\nText\n")

    private var caret by mutableStateOf(0)

    /** The editor in the Edit mode, as MainScreen holds it: text, caret and document come from state. */
    private fun showEditorInEditMode() {
        compose.setContent {
            if (mode == ViewMode.EDITOR) {
                MarkdownEditor(
                    content = text,
                    onContentChange = { text = it },
                    codeEditorInstance = hoisted,
                    documentId = documentId,
                    initialCursor = caret,
                    onCursorChange = { caret = it },
                )
            }
        }
        compose.waitForIdle()
    }

    /** The editor on screen with a typed edit in its undo history. */
    private fun editorWithAnEdit() {
        showEditorInEditMode()
        assertFalse("precondition: nothing to undo yet", hoisted.canUndo())

        compose.runOnUiThread { hoisted.text.insert(0, 0, "x") }
        compose.waitForIdle()

        assertEquals("precondition: the edit reached the text", "x# Title\n\nText\n", text)
        assertTrue("precondition: the edit is in the undo history", hoisted.canUndo())
    }

    private fun toReaderAndBack(whileAway: () -> Unit = {}) {
        mode = ViewMode.READER
        compose.waitForIdle()
        whileAway()
        mode = ViewMode.EDITOR
        compose.waitForIdle()
    }

    @Test
    fun theSameDocumentComesBackWithItsUndoHistory() {
        editorWithAnEdit()
        val contentBefore = hoisted.text

        toReaderAndBack()

        assertSame("the editor kept its Content", contentBefore, hoisted.text)
        assertTrue("and so its undo history", hoisted.canUndo())
    }

    @Test
    fun anotherDocumentWithTheSameTextDoesNotInheritTheUndoHistory() {
        editorWithAnEdit()

        toReaderAndBack { documentId = DocumentId.mint() }

        assertEquals("the text is the same", "x# Title\n\nText\n", hoisted.text.toString())
        assertFalse("but the history is another document's", hoisted.canUndo())
    }

    @Test
    fun theCaretAndTheScrollComeBackWhereTheyWereLeft() {
        text = (0 until 300).joinToString("\n", postfix = "\n") { "line $it" }
        showEditorInEditMode()
        compose.runOnUiThread {
            hoisted.setSelection(150, 2)
            // Sora reads its scroll position from the scroller; finish the move now.
            hoisted.scroller.startScroll(0, 0, 0, SCROLLED_TO, 0)
            hoisted.scroller.computeScrollOffset()
            hoisted.scroller.forceFinished(true)
        }
        compose.waitForIdle()
        val caretBefore = hoisted.cursor.left
        val scrollBefore = hoisted.offsetY
        assertEquals("precondition: the caret is where it was put", text.indexOf("line 150") + 2, caretBefore)
        assertTrue("precondition: the editor is scrolled ($scrollBefore)", scrollBefore > 0)

        toReaderAndBack()

        assertEquals("the caret", caretBefore, hoisted.cursor.left)
        assertEquals("the scroll", scrollBefore, hoisted.offsetY)
    }

    /**
     * S8-A209: Edit after a search in Read. The ViewModel puts the caret at the match, and MainScreen selects the
     * match as soon as the editor is there, which can be before the editor puts its caret back.
     */
    @Test
    fun aSearchMatchSelectedOnTheWayBackStaysSelectedInTheMiddleOfTheScreen() {
        text = (0 until 300).joinToString("\n", postfix = "\n") { "line $it" }
        showEditorInEditMode()

        toReaderAndBack {
            caret = text.indexOf("line 250")
            hoisted.beforeNextPost = { hoisted.setSelectionRegion(250, 0, 250, 4) }
        }

        assertEquals("the match stays selected", "line 250", text.substring(hoisted.cursor.left).lineSequence().first())
        assertEquals(4, hoisted.cursor.right - hoisted.cursor.left)
        val top = hoisted.getRowTop(250) - hoisted.offsetY
        assertTrue("in the middle ($top of ${hoisted.height})", top in hoisted.height / 4..hoisted.height * 3 / 4)
    }

    // S8-A64: a line over the limit reaches the editor cut into display lines; the app sees file text.

    @Test
    fun aLineOfTheLimitReachesTheEditorAsItIsAndOneCharMoreIsCut() {
        text = "x".repeat(MAX_EDITOR_LINE_CHARS)
        showEditorInEditMode()
        assertEquals("2,000 chars: no cut", text, hoisted.text.toString())

        documentId = DocumentId.mint()
        text = "y".repeat(MAX_EDITOR_LINE_CHARS + 1)
        compose.waitForIdle()
        assertEquals("2,001 chars: one display break", text.length + 1, hoisted.text.length)
        assertEquals(2, hoisted.text.lineCount)
    }

    @Test
    fun aDocumentWithACutLineComesBackWithItsUndoHistoryAndOnlyFileTextLeaves() {
        val file = "# Title\n" + "word ".repeat(MAX_EDITOR_LINE_CHARS / 4) + "\n" // a 2,500-char line
        text = file
        showEditorInEditMode()
        assertEquals("precondition: the long line is cut once", file.length + 1, hoisted.text.length)

        compose.runOnUiThread { hoisted.text.insert(0, 0, "x") }
        compose.waitForIdle()
        assertEquals("the edit reached the app as file text, no display break in it", "x$file", text)
        val contentBefore = hoisted.text

        toReaderAndBack()

        assertSame("the editor kept its Content", contentBefore, hoisted.text)
        assertTrue("and so its undo history", hoisted.canUndo())
    }

    @Test
    fun theCaretCrossesTheBoundaryAsAFileOffset() {
        val file = "z".repeat(MAX_EDITOR_LINE_CHARS + 500)
        text = file
        caret = MAX_EDITOR_LINE_CHARS + 100 // past the cut
        showEditorInEditMode()
        compose.waitForIdle()
        assertEquals("the caret lands on the second display line", 1, hoisted.cursor.leftLine)
        assertEquals(100, hoisted.cursor.leftColumn)

        compose.runOnUiThread { hoisted.setSelection(1, 7) }
        compose.waitForIdle()
        assertEquals("the app hears a file offset", MAX_EDITOR_LINE_CHARS + 7, caret)
    }

    /** S8-A180 item 2: one copy per key, to report the text; none to find that the editor still holds it. */
    @Test
    fun aKeyPressCopiesTheNoteOnce() {
        showEditorInEditMode()
        val typed = "abc"
        typed.forEachIndexed { i, key ->
            val before = hoisted.copies
            compose.runOnUiThread { hoisted.text.insert(0, i, key.toString()) }
            compose.waitForIdle()
            assertEquals("key ${i + 1} reached the document", typed.take(i + 1) + "# Title\n\nText\n", text)
            assertEquals("copies for key ${i + 1}", 1, hoisted.copies - before)
        }
    }

    /** The text coming back is known by identity, so a text of the same length put in from outside still shows. */
    @Test
    fun aTextFromOutsideReplacesTheEditorsAfterAnEdit() {
        editorWithAnEdit()
        val outside = "y# Title\n\nText\n"

        text = outside
        compose.waitForIdle()
        assertEquals(outside, hoisted.text.toString())

        text = "x# Title\n\nText\n" // and the edited text again, as another String
        compose.waitForIdle()
        assertEquals("x# Title\n\nText\n", hoisted.text.toString())
    }

    private companion object {
        const val SCROLLED_TO = 900
    }
}
