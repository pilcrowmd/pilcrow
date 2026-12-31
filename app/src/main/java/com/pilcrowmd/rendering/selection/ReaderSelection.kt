// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import androidx.annotation.VisibleForTesting
import com.pilcrowmd.domain.markdown.CodeBlockPiece
import com.pilcrowmd.domain.markdown.TablePiece
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node

/**
 * M-163: the ONE switch between the two ways to select text in Read mode. True: a selection runs over the whole
 * note ([ReaderSelectionController]); accepted for 1.1.9 on 25 Dec 2026, after a trial. False: M-157, Android's
 * own selection inside one block, exactly as 1.1.8 has it. The switch stays, on, until 1.1.9 is out, as the way
 * back; then it goes, with the code only its other side uses.
 */
internal object ReaderSelectionSwitch {
    @Volatile
    @VisibleForTesting
    var acrossBlocks = true
}

/** A place in the note: the reader's [block], and an [offset] into the text that block shows. */
internal data class TextPlace(val block: Int, val offset: Int) : Comparable<TextPlace> {
    override fun compareTo(other: TextPlace) = compareValuesBy(this, other, { it.block }, { it.offset })
}

/** The offset "after the last character of the block", whatever its length: nobody has to lay it out to say it. */
internal const val BLOCK_END = Int.MAX_VALUE

/** The text from [start] up to [end]; [start] never lies after [end]. */
internal data class SelectedText(val start: TextPlace, val end: TextPlace) {
    /** The offsets selected in [block], or null when none of it is. */
    fun offsetsIn(block: Int): IntRange? {
        if (block !in start.block..end.block) return null
        val from = if (block == start.block) start.offset else 0
        val to = if (block == end.block) end.offset else BLOCK_END
        return if (from < to) from until to else null
    }
}

/**
 * What is selected in Read mode. It knows only blocks and offsets, no views, so the list can recycle, bind
 * again or throw away any view without losing the selection or carrying it to another block.
 *
 * A code block and a table are selected whole ([isWhole]), with every piece the reader cut them into.
 */
internal class ReaderSelection {
    /** The blocks of the note on screen; the selection's block numbers count in this list. */
    var blocks: List<Node> = emptyList()
        private set

    var selected: SelectedText? = null
        private set(value) {
            if (field == value) return
            field = value
            onChanged()
        }

    /** Called after every change of [selected]. */
    var onChanged: () -> Unit = {}

    /** Another text is on screen: its blocks are not the ones selected, so the selection ends. */
    fun replaceBlocks(blocks: List<Node>) {
        clear()
        this.blocks = blocks
    }

    /** The same text was built again (its bare links arrived): the same blocks and words, so the selection stays. */
    fun sameTextRebuilt(blocks: List<Node>) {
        this.blocks = blocks
    }

    /**
     * Selects from [anchor], the part that stays (a word, or the end not being dragged), to [to], before or
     * after it, so one handle can be dragged past the other. Nothing between them keeps what was selected.
     */
    fun select(anchor: SelectedText, to: SelectedText = anchor) {
        val start = wholeStart(minOf(anchor.start, to.start))
        val end = wholeEnd(maxOf(anchor.end, to.end))
        if (start < end) selected = SelectedText(start, end)
    }

    fun selectAll() {
        if (blocks.isNotEmpty()) select(everything())
    }

    fun everything() = SelectedText(TextPlace(0, 0), TextPlace(blocks.lastIndex, BLOCK_END))

    fun clear() {
        selected = null
    }

    fun isWhole(block: Int): Boolean = blocks.getOrNull(block)?.isWhole() == true

    private fun wholeStart(place: TextPlace) =
        if (isWhole(place.block)) TextPlace(blocks.piecesOf(place.block).first, 0) else place

    private fun wholeEnd(place: TextPlace) =
        if (isWhole(place.block)) TextPlace(blocks.piecesOf(place.block).last, BLOCK_END) else place
}

/** Whether a selection takes all of this block or nothing: a code block, a diagram, front matter, a table. */
private fun Node.isWhole() = this is FencedCodeBlock || this is TableBlock

/** The blocks that together are the one code block or table that [block] is a piece of; just [block] for any other. */
internal fun List<Node>.piecesOf(block: Int): IntRange {
    val node = this[block]
    val samePiece: (Node) -> Boolean = when (node) {
        is CodeBlockPiece -> { other -> other is CodeBlockPiece && other.group === node.group }
        is TablePiece -> { other -> other is TablePiece && other.head === node.head }
        else -> return block..block
    }
    var first = block
    while (first > 0 && samePiece(this[first - 1])) first--
    var last = block
    while (last < lastIndex && samePiece(this[last + 1])) last++
    return first..last
}
