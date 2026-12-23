// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Layout
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.View
import android.widget.TextView
import org.commonmark.ext.gfm.tables.TableBlock
import java.text.BreakIterator
import kotlin.math.ceil

/** One drawn row of a table: a view per cell. [repeatedHeader]: see `DrawnTableRow.repeated`. */
internal class TableRowCells(val cells: List<TextView>, val repeatedHeader: Boolean)

/** The width a cell takes when nothing holds it in, up to its own `maxWidth`. */
private fun TextView.naturalWidth(): Int {
    val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    measure(unspecified, unspecified)
    return measuredWidth
}

/** Pass 2 of [TableBlockEntry]: measures each cell and takes each column's widest. */
internal fun naturalColumns(rows: List<TableRowCells>): IntArray = columnsOf(rows) { cell, _ -> cell.naturalWidth() }

/** Each column's widest cell by [width], which is told the widest so far so it can skip a narrower cell. */
private fun columnsOf(rows: List<TableRowCells>, width: (cell: TextView, soFar: Int) -> Int): IntArray {
    val widths = IntArray(rows.maxOfOrNull { it.cells.size } ?: 0)
    for (row in rows) {
        row.cells.forEachIndexed { c, cell -> widths[c] = maxOf(widths[c], width(cell, widths[c])) }
    }
    return widths
}

/** How a table is printed: its text (with the cells' padding) times [textScale], and each column's width. */
internal class TableFit(val textScale: Float, val columnWidths: IntArray)

/**
 * S8-A175, PDF export only: makes a table no wider than the page, which cannot scroll. Each step is taken
 * only when the one before was not enough:
 *  1. a table that fits keeps its size;
 *  2. the wide columns get narrower and their text wraps, none below its longest word (as wide as a cell may
 *     be) or formula;
 *  3. the whole table's text gets smaller, down to [minTextSizePx];
 *  4. at that size, long words break.
 * A table that is still too wide then (some 35 columns and more, or very wide formulas) keeps the
 * narrowest columns of step 4 and is cut at the margin.
 *
 * [fits] remembers the answer for each table of one export, so a table is measured once and then drawn at
 * the same size on every page it runs over.
 */
internal class TablePrintFit(
    private val pageWidthPx: Int,
    private val minTextSizePx: Float,
    private val fits: MutableMap<TableBlock, TableFit>,
) {
    /** Builds [node]'s rows at the text scale that fits, and returns them with their column widths. */
    fun fit(
        node: TableBlock,
        paddingPx: Int,
        build: (textScale: Float) -> List<TableRowCells>,
    ): Pair<List<TableRowCells>, IntArray> {
        fits[node]?.let { return build(it.textScale) to it.columnWidths }
        val available = pageWidthPx - paddingPx
        var scale = 1f
        var rows = build(scale)
        var natural = widestCells(rows)
        var words = if (natural.sum() <= available) natural else columnsOf(rows, ::longestWord)
        val textSize = rows.firstNotNullOfOrNull { it.cells.firstOrNull() }?.textSize ?: minTextSizePx
        val smallest = minTextSizePx / textSize
        while (words.sum() > available && scale > smallest) {
            // Everything in a cell shrinks with its text, so the first try is about right; rounding may
            // ask for a little more.
            scale = minOf(scale * available / words.sum(), scale * STEP).coerceAtLeast(smallest)
            rows = emptyList() // a large table's cells are not held twice
            rows = build(scale)
            natural = widestCells(rows)
            words = columnsOf(rows, ::longestWord)
        }
        val columns = if (words.sum() <= available) {
            shareWidth(natural, words, available)
        } else {
            shareWidth(words, columnsOf(rows, ::widestCharacter), available)
        }
        fits[node] = TableFit(scale, columns)
        return rows to columns
    }

    /** Each column as wide as it wants to be. A formula can be wider than a cell's text may get. */
    private fun widestCells(rows: List<TableRowCells>): IntArray =
        columnsOf(rows) { cell, _ -> maxOf(cell.naturalWidth(), widestFormula(cell)) }

    /**
     * The width [cell], measured by [widestCells], needs to break only between words. A word wider than any
     * cell may be (a long URL) breaks as it does on screen.
     */
    private fun longestWord(cell: TextView, soFar: Int): Int {
        val formula = widestFormula(cell)
        if (cell.measuredWidth <= soFar) return formula
        return maxOf(minOf(widestPart(cell, wordBreaks), cell.maxWidth), formula)
    }

    /** The width [cell] needs when its words may break anywhere. */
    private fun widestCharacter(cell: TextView, soFar: Int): Int =
        if (cell.measuredWidth <= soFar) widestFormula(cell) else widestPart(cell, characterBreaks)

    private val wordBreaks = BreakIterator.getLineInstance()
    private val characterBreaks = BreakIterator.getCharacterInstance()

    /** The widest formula of [cell] with the cell's padding, or 0: a formula is one piece and never breaks. */
    private fun widestFormula(cell: TextView): Int {
        val text = cell.text as? Spanned ?: return 0
        return text.getSpans(0, text.length, ReplacementSpan::class.java)
            .maxOfOrNull { widthOf(cell, text.getSpanStart(it), text.getSpanEnd(it)) } ?: 0
    }

    /** The widest piece of [cell]'s text between two [breaks], with the cell's padding. */
    private fun widestPart(cell: TextView, breaks: BreakIterator): Int {
        val text = cell.text
        val plain = text.toString()
        // What a formula is drawn over is its source: a space in there is no place to break.
        val inFormula = BooleanArray(plain.length + 1)
        if (text is Spanned) {
            for (span in text.getSpans(0, text.length, ReplacementSpan::class.java)) {
                for (i in text.getSpanStart(span) + 1 until text.getSpanEnd(span)) inFormula[i] = true
            }
        }
        breaks.setText(plain)
        var widest = cell.paddingLeft + cell.paddingRight // an empty cell keeps its padding
        var start = 0
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            if (!inFormula[end]) {
                var last = end
                while (last > start && plain[last - 1].endsALine()) last--
                widest = maxOf(widest, widthOf(cell, start, last))
                start = end
            }
            end = breaks.next()
        }
        return widest
    }

    private fun widthOf(cell: TextView, start: Int, end: Int): Int =
        ceil(Layout.getDesiredWidth(cell.text, start, end, cell.paint)).toInt() +
            cell.paddingLeft + cell.paddingRight

    /** Whitespace a line may end with; a no-break space is not. */
    private fun Char.endsALine() = Character.isWhitespace(this)

    private companion object {
        /** The least a further try shrinks the text by. */
        const val STEP = 0.99f
    }
}

/**
 * [available] px shared among columns that want [widest]: the widest ones come down to one common width,
 * none below its [least], and the narrower ones keep theirs. [least] itself when even that is too wide.
 */
internal fun shareWidth(widest: IntArray, least: IntArray, available: Int): IntArray {
    fun cappedAt(cap: Int) = IntArray(widest.size) { minOf(widest[it], maxOf(least[it], cap)) }
    var low = 0
    var high = widest.maxOrNull() ?: 0
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (cappedAt(middle).sum() <= available) low = middle else high = middle - 1
    }
    val shared = cappedAt(low)
    // The few px the common width leaves over go to the columns it narrowed.
    var left = available - shared.sum()
    for (c in shared.indices) {
        if (left > 0 && shared[c] == low && shared[c] < widest[c]) {
            shared[c]++
            left--
        }
    }
    return shared
}
