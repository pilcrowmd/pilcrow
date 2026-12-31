// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * S8-A214: keeps the text of the editor where it is when the editor gets another width (the file panel beside
 * it is hidden or shown). Sora wraps the whole note again and keeps the scroll in pixels, so in a long note
 * other lines were on the screen. The row held is the caret's while it is in sight, since that is where the
 * user types, and otherwise the first row on the screen.
 *
 * The place is a character and is kept until the editor is scrolled, edited or its caret moved, so that
 * hiding and showing the panel again and again ends where it began.
 */
internal class EditorPlaceKeeper(private val editor: CodeEditor) {

    /** The character at [index] of [text], its row [y] px below the top of the editor. */
    private class Place(val text: Content, val version: Long, val caret: Int, val index: Int, val y: Int)

    private var place: Place? = null

    // Where the row of [place] was left; anywhere else, and the editor was scrolled or zoomed since.
    private var leftAt = 0

    // Sora wraps on threads of its own, and until it is done its row table is empty: asking it for a row then
    // can throw. The app never makes the editor read-only, so this is all isEditable says here.
    private val wrapped get() = editor.isEditable

    /** Runs [change], which gives the editor its new width, and puts the text back where it was. */
    fun keepThroughNewWidth(change: () -> Unit) {
        // Still wrapping after the change before this one: that one's reveal goes on until this one is done too.
        if (!wrapped || !editor.isWordwrap || editor.isReleased) return change()
        val kept = place?.takeIf(::holds) ?: rowInSight()
        place = kept
        change()
        editor.revealWhenSettled(line = 0) {
            if (!wrapped || editor.text !== kept.text) return@revealWhenSettled // asked again once it is wrapped
            editor.scrollNowTo(editor.offsetY + yOf(kept.index) - kept.y)
            leftAt = yOf(kept.index)
        }
    }

    // The editor outlives the note: another note's text is another Content.
    private fun holds(place: Place) = editor.text === place.text &&
        editor.text.documentVersion == place.version &&
        editor.cursor.left == place.caret &&
        yOf(place.index) == leftAt

    private fun rowInSight(): Place {
        val caret = editor.cursor.left
        val caretInSight = yOf(caret) in 0..editor.height - editor.rowHeight
        val index = if (caretInSight) caret else firstIndexInSight()
        return Place(editor.text, editor.text.documentVersion, caret, index, yOf(index))
    }

    private fun firstIndexInSight(): Int {
        val row = editor.layout.getRowAt(editor.offsetY / editor.rowHeight)
        return editor.text.getCharIndex(row.lineIndex, row.startColumn)
    }

    private fun yOf(index: Int): Int = editor.getRowTop(editor.layout.getRowIndexForPosition(index)) - editor.offsetY
}
