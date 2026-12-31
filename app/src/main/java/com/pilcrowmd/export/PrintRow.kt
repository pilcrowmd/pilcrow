// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.LineHeightSpan
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.pilcrowmd.R
import com.pilcrowmd.rendering.HtmlTableRowSpan
import io.noties.markwon.ext.tables.TableRowSpan

/*
 * S8-A192, PDF only: where the rows of a table are, so that a page ends between two of them. A table is drawn as
 * a view per cell (a Markdown table, also one lifted out of a list or quote) or as plain lines (an HTML table). One in
 * a footnote is a line of text per row, but no page ends inside a footnote ([lineBreaksOf]).
 */

/**
 * One row of a table with its borders and padding, [top] to [bottom] from the block's top. [header]: it stays with
 * the row under it. [isFirst]: it starts a table, so it has nothing to do with the row before it. [lines]: the top
 * and bottom of every line in every cell, asked only for a row that must be cut.
 */
internal class PrintRow(
    val top: Int,
    val bottom: Int,
    val header: Boolean,
    val isFirst: Boolean,
    lines: () -> List<Pair<Int, Int>>,
) {
    val lines by lazy(LazyThreadSafetyMode.NONE, lines)

    fun fits(pageHeightPx: Int) = bottom - top <= pageHeightPx

    /**
     * Where the least of this row that may end a page ends: the whole row, or, when it must be cut, the first line
     * that ends beside no other line.
     */
    fun firstPieceEnd(pageHeightPx: Int): Int {
        if (fits(pageHeightPx)) return bottom
        return lines.map { it.second }.sorted().firstOrNull { end -> lines.none { it.first < end && end < it.second } }
            ?: bottom
    }
}

/**
 * The spans of these rows no page may end in: a row that fits on a page, whole; each line of a taller row, the
 * last one with the space and border below it; and the headers with the row under them ([headerSpan]).
 */
internal fun List<PrintRow>.uncut(pageHeightPx: Int, roomPx: Int): List<Pair<Int, Int>> = flatMapIndexed { i, row ->
    val spans = if (row.fits(pageHeightPx)) {
        listOf(row.top to row.bottom)
    } else {
        val lastLine = row.lines.maxOfOrNull { it.first } ?: row.top
        row.lines + (lastLine to row.bottom)
    }
    spans + listOfNotNull(headerSpan(i, pageHeightPx, roomPx))
}

/**
 * S8-A208: the span that keeps the header rows from row [i] on (a caption, one or more headers) with the first piece
 * of the row under them, when all of it fits in [roomPx], a page less what the block has above them or, in a text,
 * round it. When it does not, only the last header stays with that row, if those two fit. One span for the run: a
 * span for every two rows would tie them all together, past the end of a page. A table of headers only has nothing
 * to stand above, so just its first row stays with the second.
 */
private fun List<PrintRow>.headerSpan(i: Int, pageHeightPx: Int, roomPx: Int): Pair<Int, Int>? {
    fun isHeader(row: Int) = getOrNull(row)?.header == true
    fun isInTable(row: Int) = getOrNull(row)?.isFirst == false
    val startsRun = isHeader(i) && !(isInTable(i) && isHeader(i - 1))
    if (!startsRun) return null
    var last = i
    while (isInTable(last + 1) && isHeader(last + 1)) last++
    if (!isInTable(last + 1)) last = i
    if (!isInTable(last + 1)) return null
    val end = this[last + 1].firstPieceEnd(pageHeightPx)
    return listOf(i, last).map { this[it].top to end }.firstOrNull { (top, _) -> end - top <= roomPx }
}

/** Each line's top and bottom, for a text that starts at [y]. */
internal fun Layout.linesFrom(y: Int): List<Pair<Int, Int>> =
    (0 until lineCount).map { y + getLineTop(it) to y + getLineBottom(it) }

/** The rows of a table drawn as a view per cell, or null when this view is not one. [y]: its top in the block. */
internal fun View.tableRows(y: Int): List<PrintRow>? = cellRows()?.mapIndexed { i, (row, cells) ->
    PrintRow(y + row.top, y + row.bottom, header = i == 0, isFirst = i == 0) {
        cells.flatMap { it.layout.linesFrom(y + row.top + it.top + it.totalPaddingTop) }
    }
}

/** Each row view with its cells. Null too for a table that could not be drawn and is shown as text. */
private fun View.cellRows(): List<Pair<View, List<TextView>>>? {
    if (id != R.id.table_layout || this !is ViewGroup) return null
    return (0 until childCount).map { r ->
        val row = getChildAt(r) as? ViewGroup ?: return null
        row to (0 until row.childCount).map { row.getChildAt(it) as TextView }
    }
}

/** The rows of the HTML tables in this view's text, whose top is [textTop] in the block, from the top down. */
internal fun TextView.htmlTableRows(textTop: Int): List<PrintRow> {
    val text = text as? Spanned ?: return emptyList()
    val spans = text.getSpans(0, text.length, HtmlTableRowSpan::class.java).sortedBy(text::getSpanStart)
    val tops = spans.map { textTop + layout.getLineTop(layout.getLineForOffset(text.getSpanStart(it))) }
    val bottoms = spans.map { textTop + layout.getLineBottom(layout.getLineForOffset(text.getSpanEnd(it) - 1)) }
    // A table HtmlTablePlugin did not lay out runs on in one paragraph: its rows share lines, so none is a piece.
    // Nor is a row with a table inside it, or a row of that table.
    val isPiece = spans.indices.map { i ->
        (i == 0 || bottoms[i - 1] <= tops[i]) && (i == spans.lastIndex || bottoms[i] <= tops[i + 1])
    }
    return spans.indices.filter { isPiece[it] }.map { i ->
        val table = spans[i].table
        val follows = i > 0 && isPiece[i - 1] && table != null && spans[i - 1].table === table
        PrintRow(tops[i], bottoms[i], spans[i].header, isFirst = !follows) {
            layout.linesFrom(textTop).filter { it.first >= tops[i] && it.second <= bottoms[i] }
        }
    }
}

/**
 * Finishes the tables of [root], which is laid out, for pages with [pageHeightPx] of text. True when it has to be
 * laid out again.
 *  - A table drawn as lines of text, in a footnote, learns how tall its wrapped cells are only when it is drawn.
 *    On screen it is then laid out again; the export draws once, so wrapped cells were printed over the rows below.
 *  - The lines of a row taller than a page are put level across its cells ([levelLines]).
 */
internal fun fitTablesForPrint(root: View, pageHeightPx: Int): Boolean {
    root.cellRows()?.let { rows ->
        val tall = rows.filter { (row, _) -> row.height > pageHeightPx }
        tall.forEach { (_, cells) -> levelLines(cells) }
        return tall.isNotEmpty()
    }
    if (root is ViewGroup) {
        return (0 until root.childCount).count { fitTablesForPrint(root.getChildAt(it), pageHeightPx) } > 0
    }
    return root is TextView && drawRowsOnce(root)
}

/** Lets the rows Markwon drew in [view]'s text learn their height. True when it has any. */
private fun drawRowsOnce(view: TextView): Boolean {
    val text = view.text as? Spanned ?: return false
    val rows = text.getSpans(0, text.length, TableRowSpan::class.java)
    if (rows.isEmpty()) return false
    val nowhere = Canvas()
    // The row keeps this paint for its cells, and a view's own paint gets the text's colour only when it draws.
    val paint = TextPaint(view.paint).apply { color = view.currentTextColor }
    for (row in rows) {
        row.invalidator(null) // it would post a new layout to this view, which is in no window
        row.draw(nowhere, text, text.getSpanStart(row), text.getSpanEnd(row), 0f, 0, 0, 0, paint)
    }
    view.text = text
    return true
}

/**
 * Puts the lines of a row's [cells] side by side, so that a cut below a line of one cell goes through no line of
 * another: every cell starts at the top (a centred one stood in the middle of the row), and a line is as high as
 * the row's highest line of plain text, or, for a formula that is higher, a whole number of times that.
 */
private fun levelLines(cells: List<TextView>) {
    val plainLine = cells.maxOf { cell ->
        val layout = cell.layout
        val text = layout.text as? Spanned
        // Not the first and last line, which also hold the font's own padding.
        (1 until layout.lineCount - 1).filter { line ->
            val (start, end) = layout.getLineStart(line) to layout.getLineEnd(line)
            text?.getSpans(start, end, ReplacementSpan::class.java).isNullOrEmpty()
        }.maxOfOrNull { layout.getLineBottom(it) - layout.getLineTop(it) } ?: 0
    }
    for (cell in cells) {
        cell.gravity = cell.gravity and Gravity.HORIZONTAL_GRAVITY_MASK or Gravity.TOP
        if (plainLine == 0) continue
        cell.includeFontPadding = false
        cell.text = SpannableStringBuilder(cell.text).apply {
            setSpan(WholeLines(plainLine), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        }
    }
}

/** Makes every line a whole number of times [unitPx] high; what is added goes above the text. */
private class WholeLines(private val unitPx: Int) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence?,
        start: Int,
        end: Int,
        spanstartv: Int,
        lineHeight: Int,
        fm: Paint.FontMetricsInt,
    ) {
        val height = fm.descent - fm.ascent
        val added = (height + unitPx - 1) / unitPx * unitPx - height
        fm.ascent -= added
        fm.top -= added
    }
}
