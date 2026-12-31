// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.graphics.Rect
import android.view.View
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * S8-A214: keeps the line at the top of the reader where it is when the reader gets another width (the file
 * panel beside it is hidden or shown). The list by itself keeps the top block and how many pixels of it are
 * scrolled off, and in a long paragraph or a plain text file those pixels are other lines once the text is
 * wrapped again.
 *
 * The place is a character, not a line, and is kept for as long as its line stays where it was put: a line
 * taken anew at every change starts a little earlier each time, so the text would creep down with every tap.
 */
internal class ReaderPlaceKeeper(private val list: RecyclerView) {

    /** Character [offset] of text view [text] in block [block], its line [y] px below the top of the list. */
    private class Place(val block: Int, val text: Int, val offset: Int, val y: Int)

    private var place: Place? = null

    // Where the line of [place] was left; anywhere else, the text was scrolled, zoomed or replaced since.
    private var leftAt = 0

    /** Call before the list is measured at its new width; the place is put back before the next frame is drawn. */
    fun keepThroughNewWidth() {
        if (list.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        val kept = place?.takeIf { lineTop(it) == leftAt } ?: firstLine()?.also { leftAt = it.y }
        place = kept ?: return
        layOutFrom(kept.block)
        list.doOnPreDraw {
            lineTop(kept)?.let { list.scrollBy(0, it - kept.y) }
            leftAt = lineTop(kept) ?: kept.y // the end of the text can stop the scroll short of it
        }
    }

    /** Has the list lay out from [block], so that a block above it that grows cannot push it off the screen. */
    private fun layOutFrom(block: Int) {
        val layout = list.layoutManager as? LinearLayoutManager ?: return
        val view = layout.findViewByPosition(block) ?: return
        val top = view.top - layout.getTopDecorationHeight(view)
        layout.scrollToPositionWithOffset(block, top - list.paddingTop)
    }

    /** The first line of text in sight: a picture, or the space under a block, can be above it. */
    private fun firstLine(): Place? {
        val layout = list.layoutManager as? LinearLayoutManager ?: return null
        val first = layout.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return null
        return (first..layout.findLastVisibleItemPosition()).firstNotNullOfOrNull(::firstLineOf)
    }

    private fun firstLineOf(block: Int): Place? {
        val top = list.paddingTop
        textsOf(block).forEachIndexed { index, view ->
            val layout = view.layout ?: return@forEachIndexed
            val textTop = textTop(view)
            if (!view.isShown || textTop + layout.height <= top) return@forEachIndexed
            val line = layout.getLineForVertical((top - textTop).coerceAtLeast(0))
            return Place(block, index, layout.getLineStart(line), textTop + layout.getLineTop(line))
        }
        return null
    }

    /** Where the line of [place] is now; null when its block is not on screen. */
    private fun lineTop(place: Place): Int? {
        val view = textsOf(place.block).getOrNull(place.text) ?: return null
        val layout = view.layout ?: return null
        return textTop(view) + layout.getLineTop(layout.getLineForOffset(place.offset))
    }

    private fun textsOf(block: Int): List<TextView> =
        list.layoutManager?.findViewByPosition(block)?.let(::collectTextViews).orEmpty()

    private fun textTop(view: TextView): Int = topInList(view) + view.totalPaddingTop

    private fun topInList(view: View): Int = Rect(0, 0, 0, 0).also { list.offsetDescendantRectToMyCoords(view, it) }.top
}
