// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.collection.MutableIntList
import com.pilcrowmd.domain.editor.VirtualLineBreaks
import com.pilcrowmd.domain.model.EditorSupport
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.TextUtils
import io.github.rosemoe.sora.util.LongArrayList
import io.github.rosemoe.sora.util.MutableInt
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorRenderer

/**
 * The app's [CodeEditor]: Sora's editor, plus two rules on the way text enters it.
 *
 * A CRLF file is held in memory with LF only and written back with "\r\n" by the ViewModel
 * (Safeguard 2), but Sora keeps a separator per line, so a pasted "\r\n" would stay in the text and
 * be saved as "\r\r\n". Every user insertion reaches the document through [commitText] with
 * three arguments: the editor's own Paste (`pasteText` goes through the input connection) and an
 * input method's commit alike. Folding there is one insert, so one undo still takes the whole paste
 * back. A lone "\r" is user content (M-353) and is left alone.
 *
 * A file line longer than the editor takes is shown cut into display lines (S8-A64,
 * [VirtualLineBreaks]): the file goes in through [setFileText] and comes out through [fileText], and
 * offsets cross with [toFileOffset] and [toEditorOffset]. The breaks follow every edit, undo and
 * redo, are left out of a copy, and get no line number: the gutter shows the file's own line number
 * on a line's first display piece only. All of it through Sora's public and protected API, so Sora
 * stays an unmodified library (LGPL-2.1 section 6).
 *
 * An accessibility service is given the file's text too, and the text it sets comes back as file text
 * (S8-A179): see [createAccessibilityNodeInfo] and [performAccessibilityAction].
 */
@Suppress("TooManyFunctions") // Sora's overrides plus the file/editor maps; one class keeps the invariant in one place
open class PilcrowCodeEditor(context: Context) : CodeEditor(context) {

    init {
        // GitHub #40: Sora's default input type has no caps flag, so the keyboard never
        // capitalised a new sentence. Sora already answers getCursorCapsMode from the text.
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }

    // Sora's constructor already calls setText and onCreateRenderer, before this class's own fields
    // are initialised; lateinit has no initialiser to overwrite what was created by then.
    private lateinit var breaksField: VirtualLineBreaks
    private val breaks: VirtualLineBreaks
        get() {
            if (!::breaksField.isInitialized) breaksField = VirtualLineBreaks()
            return breaksField
        }
    private val placeKeeper = EditorPlaceKeeper(this)
    private var settingFileText = false
    private var replay: VirtualLineBreaks.Replay? = null

    // S8-A214. Not the first size, and not a height alone (the keyboard): neither wraps shown text again.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val change = { super.onSizeChanged(w, h, oldw, oldh) }
        if (oldw in 1..<w || w in 1..<oldw) placeKeeper.keepThroughNewWidth(change) else change()
    }

    /** Shows [fileText], with each line too long for the editor cut into display lines. */
    fun setFileText(fileText: String) {
        val cut = VirtualLineBreaks.cut(fileText)
        // The breaks before the text: setText reports the new text, and its listeners read fileText.
        breaks.reset(cut.breaks)
        settingFileText = true
        try {
            setText(cut.text)
        } finally {
            settingFileText = false
        }
    }

    /**
     * The file's text: the editor's text without its display breaks. From one `toString` of Sora's text:
     * reading it char by char takes Sora's lock and allocates for every char.
     */
    open fun fileText(): String = breaks.strip(text.toString())

    /** Whether the editor's file text equals [fileText], without building it when the lengths differ. */
    fun holdsFileText(fileText: String): Boolean =
        text.length - breaks.count == fileText.length && fileText() == fileText

    /** The length of [fileText], without building it. */
    val fileLength: Int get() = text.length - breaks.count

    /** The file text of what the last delete took out: Sora reports it with its display breaks. */
    protected var deletedFileText: CharSequence = ""
        private set

    fun toFileOffset(editorOffset: Int): Int = breaks.toFile(editorOffset)

    fun toEditorOffset(fileOffset: Int): Int = breaks.toEditor(fileOffset)

    /**
     * The 0-based file line of display line [line], or null when that display line continues a file
     * line cut for the editor.
     */
    fun fileLineOf(line: Int): Int? {
        if (breaks.count == 0) return line
        val start = text.getCharIndex(line, 0)
        if (start > 0 && breaks.isBreak(start - 1)) return null
        return line - breaks.countBefore(start)
    }

    /** Whether display line [line] is one piece of a file line cut for the editor. */
    fun isPieceOfCutLine(line: Int): Boolean {
        if (breaks.count == 0) return false
        val start = text.getCharIndex(line, 0)
        val end = start + text.getColumnCount(line)
        return (start > 0 && breaks.isBreak(start - 1)) || breaks.isBreak(end)
    }

    // Any other replace of the whole text brings plain file text: no breaks.
    override fun setText(text: CharSequence?, reuseContentObject: Boolean, extraArguments: Bundle?) {
        if (!settingFileText) breaks.reset(NO_BREAKS)
        super.setText(text, reuseContentObject, extraArguments)
    }

    // The breaks move before Sora reports the change, so its listeners already see them in place.
    override fun afterInsert(
        content: Content,
        startLine: Int,
        startColumn: Int,
        endLine: Int,
        endColumn: Int,
        insertedContent: CharSequence,
    ) {
        if (breaks.isActive) {
            breaks.onInsert(content.getCharIndex(startLine, startColumn), insertedContent, replayOf(content))
        }
        super.afterInsert(content, startLine, startColumn, endLine, endColumn, insertedContent)
    }

    override fun afterDelete(
        content: Content,
        startLine: Int,
        startColumn: Int,
        endLine: Int,
        endColumn: Int,
        deletedContent: CharSequence,
    ) {
        val start = content.getCharIndex(startLine, startColumn)
        deletedFileText = if (breaks.count == 0) deletedContent else breaks.stripFrom(deletedContent, start)
        if (breaks.isActive) breaks.onDelete(start, deletedContent, replayOf(content))
        super.afterDelete(content, startLine, startColumn, endLine, endColumn, deletedContent)
    }

    private fun replayOf(content: Content): VirtualLineBreaks.Replay? =
        if (content.isUndoManagerWorking) replay ?: VirtualLineBreaks.Replay.UNKNOWN else null

    override fun undo() {
        replay = VirtualLineBreaks.Replay.UNDO
        try {
            super.undo()
        } finally {
            replay = null
        }
    }

    override fun redo() {
        replay = VirtualLineBreaks.Replay.REDO
        try {
            super.redo()
        } finally {
            replay = null
        }
    }

    // Copy, cut and the copy of a whole line all come here with the editor's range.
    override fun copyTextToClipboard(text: CharSequence, start: Int, end: Int) {
        // Sora also copies a bare line separator through here; only a range of the editor's text has breaks.
        if (breaks.count == 0 || text !== this.text) return super.copyTextToClipboard(text, start, end)
        val fileText = breaks.strip(text.toString(), start, end)
        super.copyTextToClipboard(fileText, 0, fileText.length)
    }

    override fun onCreateRenderer(): EditorRenderer = FileLineNumberRenderer(this)

    override fun commitText(text: CharSequence, applyAutoIndent: Boolean, applySymbolCompletion: Boolean) {
        super.commitText(foldCrlf(text), applyAutoIndent, applySymbolCompletion)
    }

    /**
     * What an accessibility service reads (S8-A179). Sora gives it the editor's text and offsets; with
     * display breaks those are not the file's, and a service that changes a word and sets the text
     * back would turn every break into a real newline. So the node holds the file's text and the
     * selection as file offsets. Sora cuts the text at its `maxAccessibilityTextLength`: a note longer
     * than that is not offered ACTION_SET_TEXT, because the service never saw its end.
     */
    override fun createAccessibilityNodeInfo(): AccessibilityNodeInfo {
        val info = super.createAccessibilityNodeInfo()
        val limit = props.maxAccessibilityTextLength
        if (!isEnabled || limit <= 0) return info
        if (breaks.count > 0) {
            // Only as much of the editor text as can hold the first [limit] characters of the file.
            val head = text.subSequence(0, minOf(text.length.toLong(), limit.toLong() + breaks.count).toInt())
            info.text = TextUtils.trimToSize(breaks.stripFrom(head, 0), limit).toString()
            info.setTextSelection(toFileOffset(cursor.left), toFileOffset(cursor.right))
        }
        if (fileLength > limit) info.removeAction(AccessibilityAction.ACTION_SET_TEXT)
        return info
    }

    /**
     * An accessibility service's ACTION_SET_TEXT: its text is file text, as the node's is, and goes in
     * as one edit of the part that differs, so the display breaks elsewhere stay and Undo takes it
     * back. It never reaches [commitText], so "\r\n" is folded here (M-353). Refused, with the text
     * kept, on a note longer than the service was given and while the editor takes no edits.
     */
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfo.ACTION_SET_TEXT) return super.performAccessibilityAction(action, arguments)
        if (!takesSetText()) return false
        // An action without its text is refused: only a text that was sent, empty or not, replaces the note.
        val given = arguments?.getCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE)
            ?: return false
        replaceFileText(foldCrlf(given).toString())
        return true
    }

    /** Whether a set-text may go in: the editor takes edits and the service was given the whole note. */
    private fun takesSetText(): Boolean {
        val limit = props.maxAccessibilityTextLength // none: the service was given no text at all
        val givenWhole = limit > 0 && fileLength <= limit
        return isEnabled && isEditable && givenWhole
    }

    private fun replaceFileText(new: String) {
        val old = fileText()
        val shared = minOf(old.length, new.length)
        var prefix = 0
        while (prefix < shared && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < shared - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
        // The edit never begins or ends inside a surrogate pair, so the text is whole at every step.
        if (prefix > 0 && old[prefix - 1].isHighSurrogate()) prefix--
        if (suffix > 0 && old[old.length - suffix].isLowSurrogate()) suffix--
        val inserted = new.substring(prefix, new.length - suffix)
        val end = old.length - suffix
        when {
            prefix == end && inserted.isEmpty() -> Unit
            // A new line too long for the editor has to be cut: the whole text is set again, without Undo.
            EditorSupport.needsLineBreaks(inserted) -> setFileText(new)
            else -> text.replace(toEditorOffset(prefix), toEditorOffset(end), inserted)
        }
    }
}

/**
 * Draws the file's own line number on a line's first display piece, and none on the others. Sora draws
 * a line's number in two ways: through [drawLineNumber], and, for the top row of the screen, as the
 * number held in `firstLn`, which [drawRows] fills in; both are mapped here.
 */
internal open class FileLineNumberRenderer(private val editor: PilcrowCodeEditor) : EditorRenderer(editor) {
    override fun drawLineNumber(canvas: Canvas, line: Int, row: Int, offsetY: Float, width: Float, color: Int) {
        val fileLine = editor.fileLineOf(line) ?: return
        drawSorasLineNumber(canvas, fileLine, row, offsetY, width, color)
    }

    @Suppress("LongParameterList") // Sora's drawRows signature
    override fun drawRows(
        canvas: Canvas,
        offset: Float,
        postDrawLineNumbers: LongArrayList,
        postDrawCursor: MutableList<DrawCursorTask>,
        postDrawCurrentLines: MutableIntList,
        firstLn: MutableInt?,
        stuckLines: MutableList<CodeBlock>?,
    ) {
        super.drawRows(canvas, offset, postDrawLineNumbers, postDrawCursor, postDrawCurrentLines, firstLn, stuckLines)
        if (firstLn != null) firstLn.value = topRowNumber(firstLn.value)
    }

    /** The top row's line number as Sora will draw it (-1: none), from the display line it holds. */
    fun topRowNumber(displayLine: Int): Int = if (displayLine == -1) -1 else editor.fileLineOf(displayLine) ?: -1

    /** Sora's own drawing: the number [line] + 1 on display row [row]. The gutter test's seam. */
    @Suppress("LongParameterList") // Sora's drawLineNumber signature
    protected open fun drawSorasLineNumber(
        canvas: Canvas,
        line: Int,
        row: Int,
        offsetY: Float,
        width: Float,
        color: Int,
    ) = super.drawLineNumber(canvas, line, row, offsetY, width, color)
}

private val NO_BREAKS = IntArray(0)

// The same calls on any CodeEditor: a plain one (tests, previews) has no display breaks.

/** [PilcrowCodeEditor.setFileText], or Sora's setText. */
internal fun CodeEditor.showFileText(fileText: String) =
    if (this is PilcrowCodeEditor) setFileText(fileText) else setText(fileText)

/** [PilcrowCodeEditor.fileText], or the whole text. */
internal fun CodeEditor.currentFileText(): String = (this as? PilcrowCodeEditor)?.fileText() ?: text.toString()

/** [PilcrowCodeEditor.holdsFileText]. */
internal fun CodeEditor.holdsFile(fileText: String): Boolean = (this as? PilcrowCodeEditor)?.holdsFileText(fileText)
    ?: (text.length == fileText.length && text.toString() == fileText)

/** [PilcrowCodeEditor.toFileOffset]. */
internal fun CodeEditor.fileOffsetOf(editorOffset: Int): Int =
    (this as? PilcrowCodeEditor)?.toFileOffset(editorOffset) ?: editorOffset

/** [PilcrowCodeEditor.toEditorOffset]. */
internal fun CodeEditor.editorOffsetOf(fileOffset: Int): Int =
    (this as? PilcrowCodeEditor)?.toEditorOffset(fileOffset) ?: fileOffset

private fun foldCrlf(text: CharSequence): CharSequence =
    if (text.contains('\r')) text.toString().replace("\r\n", "\n") else text
