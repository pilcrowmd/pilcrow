// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.noties.markwon.core.spans.CodeBlockSpan

/**
 * One top-level block as pagination sees it (issue #43).
 *
 * @property top Y of the block's top in the measured layout, px
 * @property bottom Y of the block's bottom, px
 * @property breaks Y positions inside the block where a page may end cleanly, between two lines of text,
 *   in ascending order. Empty for a block that cannot be cut (a picture), or when they are not known.
 *   An [IntArray]: a long plain-text block holds one per line, so a page break is a binary search.
 * @property keepWithNext A heading: it must not end a page, so it moves when the next block's first
 *   lines move. Only the first lines: a block that can be cut still starts on the heading's page. A
 *   heading has no [breaks], so a heading that wraps onto two lines is never split between pages.
 */
internal class PrintBlock(
    val top: Int,
    val bottom: Int,
    val breaks: IntArray = IntArray(0),
    val keepWithNext: Boolean = false,
)

/**
 * Page starts for blocks that may be cut between their lines (issue #43; PURE). A block that
 * overflows the page is cut at its last [PrintBlock.breaks] that still fits, so the page is filled
 * to its last whole line and the rest flows on: a long list under a heading no longer leaves the
 * heading's page mostly blank. A block whose first lines do not fit moves whole, and takes with it
 * the headings ([PrintBlock.keepWithNext]) right above it, so a heading never ends a page, as long
 * as those headings and that first chunk fit on one page together; when they do not, the headings
 * stay where they are rather than take a page of their own. A block with no break that fits (a
 * picture, or one line taller than the page) behaves as before: moved whole, or sliced at the page
 * height when it is taller than a page. Always returns at least [0].
 */
internal fun pageStartsFor(blocks: List<PrintBlock>, contentHeightPx: Int): List<Int> {
    require(contentHeightPx > 0) { "page content height must be positive: $contentHeightPx" }
    val pageStarts = mutableListOf(0)
    var pageStartY = 0
    for ((index, block) in blocks.withIndex()) {
        // Each pass moves pageStartY strictly down, so the loop ends.
        while (block.bottom - pageStartY > contentHeightPx) {
            val pageEndY = pageStartY + contentHeightPx
            val cut = lastBreakAtOrAbove(block.breaks, pageEndY)?.takeIf { it > pageStartY && it > block.top }
            pageStartY = when {
                cut != null -> cut
                block.top > pageStartY -> keptWithHeadings(blocks, index, pageStartY, contentHeightPx)
                else -> pageEndY
            }
            pageStarts.add(pageStartY)
        }
    }
    return pageStarts
}

/** The largest of the ascending [breaks] that is at most [limit], or null. */
private fun lastBreakAtOrAbove(breaks: IntArray, limit: Int): Int? {
    val found = breaks.binarySearch(limit)
    val index = if (found >= 0) found else -found - 2 // -(insertion point) - 1, then one before it
    return breaks.getOrNull(index)
}

/**
 * Where the page that block [index] moves to starts: the top of the headings right above it that are
 * below [pageStartY], when they fit on that page with the block's first chunk (up to its first break,
 * or all of it); otherwise the block's own top, so no page holds only headings.
 */
private fun keptWithHeadings(blocks: List<PrintBlock>, index: Int, pageStartY: Int, contentHeightPx: Int): Int {
    val block = blocks[index]
    var start = block.top
    var i = index - 1
    while (i >= 0 && blocks[i].keepWithNext && blocks[i].top > pageStartY) {
        start = blocks[i].top
        i--
    }
    val firstChunkEnd = block.breaks.firstOrNull { it > block.top } ?: block.bottom
    return if (firstChunkEnd - start <= contentHeightPx) start else block.top
}

/**
 * Where a measured block view may be cut between pages, as Y offsets from its own top (issue #43).
 *
 * Every line bottom of every [TextView] in the tree is a candidate. A candidate is kept only when it
 * falls inside no line of text and no other drawn leaf (a picture, a rule): so a table row whose cells
 * have lines of different heights is not cut through its taller cell, and a picture is never cut. A
 * candidate with nothing drawn below it is dropped too: it would start the next page with only the
 * block's bottom padding (a strip of code background, or a page of its own at the document's end).
 * A full-height leaf beside the text, such as a footnote's leading rule, leaves no candidate, so that
 * block keeps the old rule and moves whole: safe for a short block.
 *
 * S8-A184: a code block, alone or inside a list, quote or note, counts as one drawn thing when it fits on a
 * page of [pageHeightPx], so it is not cut. A taller one is cut between its lines ([codeAtoms]), except in a
 * footnote, which has no place to cut at all (above).
 *
 * S8-A192: a table is cut between its rows, see [uncut].
 */
internal fun lineBreaksOf(root: View, pageHeightPx: Int): IntArray =
    BreakFinder(root, pageHeightPx).apply { walk(root, 0) }.breaks()

private class BreakFinder(private val root: View, private val pageHeightPx: Int) {
    private val atoms = mutableListOf<Pair<Int, Int>>() // [top, bottom) spans a cut may not go through
    private val candidates = mutableListOf<Int>()

    /** What a page has for a part of the block [heightPx] high: its height less everything round that part. */
    private fun roomFor(heightPx: Int) = pageHeightPx - (root.height - heightPx)

    fun walk(view: View, y: Int) {
        if (view.visibility != View.VISIBLE || view.height <= 0) return
        val rows = view.tableRows(y)
        when {
            rows != null -> addRows(rows, pageHeightPx - y)
            view is TextView && view.layout != null -> addText(view, y)
            view is ViewGroup -> for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                walk(child, y + child.top - view.scrollY)
            }
            else -> atoms += y to y + view.height
        }
    }

    private fun addText(view: TextView, y: Int) {
        val layout = view.layout
        val textTop = y + view.totalPaddingTop // includes the vertical gravity offset
        val roomPx = roomFor(layout.height)
        val rows = view.htmlTableRows(textTop)
        addRows(rows, roomPx)
        val lines = layout.linesFrom(textTop)
        atoms += lines
        lines.mapTo(candidates) { it.second }
        codeAtoms(view, textTop, root.height, pageHeightPx).mapTo(atoms) { (top, bottom) ->
            textTop + top to
                textTop + bottom
        }
    }

    private fun addRows(rows: List<PrintRow>, roomPx: Int) {
        atoms += rows.uncut(pageHeightPx, roomPx)
        rows.mapTo(candidates) { it.bottom }
        rows.filterNot { it.fits(pageHeightPx) }.flatMap { it.lines }.mapTo(candidates) { it.second }
    }

    fun breaks(): IntArray {
        // One sweep, so a block of many thousand lines costs n log n, not n²: a candidate is inside an
        // atom exactly when some atom that starts above it ends below it.
        atoms.sortBy { it.first }
        val lastContent = atoms.maxOfOrNull { it.second } ?: return IntArray(0)
        var next = 0
        var furthestEnd = Int.MIN_VALUE
        return candidates.distinct().sorted().filter { cut ->
            while (next < atoms.size && atoms[next].first < cut) {
                furthestEnd = maxOf(furthestEnd, atoms[next].second)
                next++
            }
            furthestEnd <= cut && cut < lastContent
        }.toIntArray()
    }
}

/**
 * S8-A184: the spans of [view]'s layout, whose top is [textTop] in a block [blockHeight] high, no page may end in
 * because of its code blocks: the whole code block when it fits on a page, with the block's space above or below it
 * when it is the first or last thing in the text. Otherwise only its two ends, each the blank line Markwon pads the
 * code with and the code line next to it, so no page shows a strip of empty frame.
 */
private fun codeAtoms(view: TextView, textTop: Int, blockHeight: Int, pageHeightPx: Int): List<Pair<Int, Int>> {
    val text = view.text as? Spanned ?: return emptyList()
    val layout = view.layout
    return text.getSpans(0, text.length, CodeBlockSpan::class.java).flatMap { span ->
        val first = layout.getLineForOffset(text.getSpanStart(span))
        val last = layout.getLineForOffset(text.getSpanEnd(span))
        val top = layout.getLineTop(first)
        val bottom = layout.getLineBottom(last)
        val above = if (first == 0) textTop else 0
        val below = if (last == layout.lineCount - 1) blockHeight - textTop - layout.height else 0
        if (above + bottom - top + below <= pageHeightPx) {
            listOf(top to bottom)
        } else {
            listOf(top to layout.getLineBottom(first + 1), layout.getLineTop(last - 1) to bottom)
        }
    }
}

/** S8-A184: the width this block has on a page [contentWidthPx] wide: its layout's side margins are kept free. */
internal fun View.printedWidth(contentWidthPx: Int): Int {
    val margins = layoutParams as? ViewGroup.MarginLayoutParams ?: return contentWidthPx
    return contentWidthPx - margins.marginStart - margins.marginEnd
}

/** Measures this block [widthPx] wide and as tall as it needs, and lays it out at its start margin. */
internal fun View.layOutForPrint(widthPx: Int) {
    val start = (layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart ?: 0
    measure(
        View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
    )
    layout(start, 0, start + widthPx, measuredHeight)
}
