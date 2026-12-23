// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import com.pilcrowmd.domain.markdown.LongLineCut.MAX_BLOCK_CHARS
import com.pilcrowmd.domain.markdown.ParagraphSplitter.MAX_BLOCK_SPANS
import org.commonmark.node.BulletList
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph

/**
 * The rest of a list item that [ListSplitter] cut across blocks (S8-A106): an item inside a list
 * piece whose bullet or number belongs to the item before the cut, so the reader draws the indent
 * and no marker. A [ListItem] to every walker (search, footnotes, the headings drawer); only the
 * renderer looks at the subclass.
 */
class ListContinuationItem : ListItem()

/**
 * Cuts a top-level bullet or ordered list that is over the block budget ([MAX_BLOCK_CHARS]
 * characters, [MAX_BLOCK_SPANS] spans) into several lists, so the reader binds a bounded block per
 * frame instead of one TextView for the whole list (S8-A105b: 20 items of 17,000 characters were
 * one block and bound for 50 s on the main thread). Display only: the pieces are ordinary
 * [BulletList] and [OrderedList] nodes, the text in memory and the saved bytes are untouched, and
 * the PDF export keeps the list whole.
 *
 * The cut falls between items. An ordered piece starts at the number of its first item, so the
 * pieces read 1..N as one list. An item that is over the budget on its own is cut between its
 * children: a long paragraph of it by [ParagraphSplitter.cutParagraph], a long nested list by this
 * splitter again, and the rest goes into [ListContinuationItem]s in lists of their own, indented
 * under the item with no second marker. A block that cannot be cut (a long code block in an item)
 * stays whole in a piece of its own. The caller marks the returned pieces as seams. An item is any
 * node under the list: with the task-list plugin it is a `TaskListItem`, not a [ListItem].
 */
internal object ListSplitter {
    /** The pieces of [list] in order, or [list] alone when it is within the budget or no list. */
    fun split(list: Node, inline: InlineCut): List<Node> = if (list is ListBlock) cut(list, inline) else listOf(list)

    internal fun fits(chars: Int, spans: Int) = chars <= MAX_BLOCK_CHARS && spans <= MAX_BLOCK_SPANS

    /** Cuts [list] in place: the pieces take its place in its parent, the list itself is dropped. */
    private fun cut(list: ListBlock, inline: InlineCut): List<ListBlock> {
        if (fits(inline.chars(list), inline.weight(list))) return listOf(list)
        val pieces = ArrayList<ListBlock>()
        var open: ListBlock? = null
        var openChars = 0
        var openSpans = 0
        var number = startOf(list)
        for (item in generateSequence(list.firstChild) { it.next }.toList()) {
            val chars = inline.chars(item)
            val spans = inline.weight(item)
            if (fits(chars, spans)) {
                if (open != null && !fits(openChars + chars, openSpans + spans)) open = null
                val piece = open ?: emptyLike(list, number).also {
                    pieces += it
                    open = it
                    openChars = 0
                    openSpans = 0
                }
                piece.appendChild(item)
                openChars += chars
                openSpans += spans
            } else {
                open = null
                pieces += cutItem(item, list, number, inline)
            }
            number++
        }
        var anchor: Node = list
        pieces.forEach {
            anchor.insertAfter(it)
            anchor = it
        }
        list.unlink()
        return pieces
    }

    /** The pieces for one [item] over the budget: the item with its first chunk, then its continuations. */
    private fun cutItem(item: Node, list: ListBlock, number: Int, inline: InlineCut): List<ListBlock> {
        val chunks = chunksOf(item, inline)
        val pieces = ArrayList<ListBlock>()
        // Later chunks first: they leave the item, and what stays is the first chunk in its order.
        val continuations = chunks.drop(1).map { chunk ->
            val piece = emptyLike(list, number)
            val rest = ListContinuationItem()
            chunk.forEach { rest.appendChild(it) }
            piece.appendChild(rest)
            piece
        }
        pieces += emptyLike(list, number).also { it.appendChild(item) }
        return pieces + continuations
    }

    /**
     * The children of [item] in groups that each fit the budget, in order. Small children share a
     * group; each piece of a cut paragraph or nested list has a group of its own, so the cut shows
     * as a seam. A child that cannot be cut and is over the budget is a group of its own, whole.
     */
    internal fun chunksOf(
        item: Node,
        inline: InlineCut,
        cutOther: (Node) -> List<Node>? = { null },
        midCut: MutableCollection<Node>? = null,
    ): List<List<Node>> {
        val chunks = ArrayList<List<Node>>()
        var run = ArrayList<Node>()
        var runChars = 0
        var runSpans = 0
        fun flush() {
            if (run.isNotEmpty()) chunks += run
            run = ArrayList()
            runChars = 0
            runSpans = 0
        }
        for (child in generateSequence(item.firstChild) { it.next }.toList()) {
            val chars = inline.chars(child)
            val spans = inline.weight(child)
            if (fits(chars, spans)) {
                if (!fits(runChars + chars, runSpans + spans)) flush()
                run += child
                runChars += chars
                runSpans += spans
                continue
            }
            flush()
            val cut: List<Node> = when (child) {
                is Paragraph -> ParagraphSplitter.cutParagraph(child, inline)
                is ListBlock -> cut(child, inline)
                else -> cutOther(child) ?: listOf(child)
            }
            cut.forEach { chunks += listOf(it) }
            midCut?.addAll(cut.drop(1))
        }
        flush()
        return chunks
    }

    /** The number of [list]'s first item: its start number if it is ordered, else 0 (unused). */
    internal fun startOf(list: ListBlock): Int = (list as? OrderedList)?.startNumber ?: 0

    /** An empty list of [list]'s kind and look; an ordered one starts at [number]. */
    internal fun emptyLike(list: ListBlock, number: Int): ListBlock = when (list) {
        is OrderedList -> OrderedList().also {
            it.startNumber = number
            it.delimiter = list.delimiter
            it.isTight = list.isTight
        }
        is BulletList -> BulletList().also {
            it.bulletMarker = list.bulletMarker
            it.isTight = list.isTight
        }
        else -> error("unreachable: ListBlock is a bullet or an ordered list")
    }
}
