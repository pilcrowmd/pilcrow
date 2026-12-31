// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A214: the editor gets another width when the file panel beside it is hidden or shown, and Sora wraps the
 * whole note again. The text on the screen stays, by the caret while it is in sight, else by the first row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real letter widths, or no line is long enough to wrap
class EditorNewWidthTest {

    private val editor = AccessibleCodeEditor(ApplicationProvider.getApplicationContext())

    @After
    fun tearDown() = editor.release()

    private fun open() {
        resizeTo(WITH_PANEL)
        editor.setWordwrap(true, true, true)
        editor.setText((1..LINES).joinToString("\n") { line -> (1..WORDS).joinToString(" ") { "l${line}w$it" } })
        settle()
    }

    private fun resizeTo(width: Int) {
        resizeOnly(width)
        settle()
    }

    private fun resizeOnly(width: Int) {
        editor.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(HEIGHT, MeasureSpec.EXACTLY),
        )
        editor.layout(0, 0, width, HEIGHT)
    }

    /** Sora wraps on its own threads; it takes input again once that is done. */
    private fun settle() {
        val deadline = System.currentTimeMillis() + WAIT_MS
        do {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        } while (!editor.isEditable && System.currentTimeMillis() < deadline)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("the editor never finished wrapping", editor.isEditable)
    }

    private fun yOf(index: Int) = editor.getRowTop(editor.layout.getRowIndexForPosition(index)) - editor.offsetY

    private fun firstIndexOnScreen(): Int {
        val row = editor.layout.getRowAt(editor.offsetY / editor.rowHeight)
        return editor.text.getCharIndex(row.lineIndex, row.startColumn)
    }

    @Test
    fun `the first row stays when the caret is out of sight, there and back`() {
        open()
        val middle = editor.scrollMaxY / 2
        // Each row of one wrapped line in turn: only a line's first row starts a row at the other width too.
        for (row in 0 until ROWS_TRIED) {
            editor.scrollNowTo(middle + row * editor.rowHeight)
            val first = firstIndexOnScreen()
            val y = yOf(first)
            val scroll = editor.offsetY
            resizeTo(WITHOUT_PANEL)
            assertNotEquals("precondition: the note is wrapped anew", scroll, editor.offsetY)
            assertEquals("the row stands where it stood", y, yOf(first))
            resizeTo(WITH_PANEL)
            assertEquals("and back", scroll, editor.offsetY)
        }
    }

    @Test
    fun `the caret's row stays when it is in sight`() {
        open()
        editor.setSelection(LINES / 2, 0)
        val caret = editor.cursor.left
        editor.scrollNowTo(editor.getRowTop(editor.layout.getRowIndexForPosition(caret)) - CARET_Y)
        assertEquals("precondition: the caret is on the screen", CARET_Y, yOf(caret))

        resizeTo(WITHOUT_PANEL)
        assertEquals(CARET_Y, yOf(caret))
        assertEquals("the caret itself", caret, editor.cursor.left)
        resizeTo(WITH_PANEL)
        assertEquals(CARET_Y, yOf(caret))
    }

    @Test
    fun `after a scroll the new place is the one that stays`() {
        open()
        editor.scrollNowTo(editor.scrollMaxY / 2)
        resizeTo(WITHOUT_PANEL)
        editor.scrollNowTo(editor.scrollMaxY / 4)
        val first = firstIndexOnScreen()
        val y = yOf(first)

        resizeTo(WITH_PANEL)

        assertEquals(y, yOf(first))
    }

    /** The editor outlives the note, and a fresh text starts with the same caret, scroll and version. */
    @Test
    fun `another note does not take over the place of the one before`() {
        open()
        editor.setSelection(0, 0)
        editor.scrollNowTo(editor.scrollMaxY / 2)
        resizeTo(WITHOUT_PANEL)
        resizeTo(WITH_PANEL)
        val scroll = editor.offsetY
        val version = editor.text.documentVersion

        editor.setText("short line\n".repeat(LINES * 4))
        settle()
        editor.scrollNowTo(scroll)
        assertEquals("precondition: the same version of its text", version, editor.text.documentVersion)
        assertEquals(0, editor.cursor.left)
        val first = firstIndexOnScreen()

        resizeTo(WITHOUT_PANEL)
        assertEquals(first, firstIndexOnScreen())
    }

    /** The row table is empty while Sora wraps: taking the place from it would throw. */
    @Test
    fun `a second change before the first is wrapped keeps the place`() {
        open()
        editor.scrollNowTo(editor.scrollMaxY / 2)
        val first = firstIndexOnScreen()
        val y = yOf(first)
        val scroll = editor.offsetY

        resizeOnly(WITHOUT_PANEL)
        assertFalse("precondition: still wrapping", editor.isEditable)
        assertEquals("no scroll before the rows are known", scroll, editor.offsetY)
        resizeOnly(BETWEEN)
        settle()
        assertEquals("the row stands where it stood", y, yOf(first))
        resizeTo(WITH_PANEL)
        assertEquals("and back", scroll, editor.offsetY)
    }

    @Test
    fun `a change while a note is wrapped for the first time does no harm`() {
        resizeOnly(WITH_PANEL)
        editor.setWordwrap(true, true, true)
        editor.setText("one line of text\n".repeat(LINES))
        editor.setSelection(LINES / 2, 0)
        assertFalse("precondition: still wrapping", editor.isEditable)
        resizeOnly(WITHOUT_PANEL)
        settle()
        assertEquals(LINES / 2, editor.cursor.leftLine)
    }

    private companion object {
        const val WITH_PANEL = 900
        const val WITHOUT_PANEL = 1600
        const val BETWEEN = 1300
        const val HEIGHT = 800
        const val LINES = 60
        const val WORDS = 60
        const val CARET_Y = 300
        const val ROWS_TRIED = 6
        const val WAIT_MS = 30_000L
    }
}
