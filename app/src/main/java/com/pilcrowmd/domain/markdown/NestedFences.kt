// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.BlockQuote
import org.commonmark.node.CustomNode
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListBlock
import org.commonmark.node.Node

/**
 * One block a lifted table sat in: a list item, or a quote or callout ([isQuote]). [above] and [below]: that
 * block has something before and after the table, so a quote's bar runs on there.
 */
class TableLevel(val isQuote: Boolean, val above: Boolean, val below: Boolean)

/** Where a lifted table sat, outermost level first (S8-A173, S8-A208). */
class TablePlace(val levels: List<TableLevel>) {
    /** Set by [Callouts.transform] when the outermost quote turns out to be a callout. */
    var callout: CalloutKind? = null
        internal set

    companion object {
        /** A top-level table. */
        val TOP = TablePlace(emptyList())
    }
}

/**
 * A table [NestedFences] lifted out of a list (S8-A173), a quote or a callout (S8-A208), at any depth. It is
 * drawn by the reader's and the PDF's table block, indented by a level per item and quote it sat in, with the
 * quotes' bars or the callout's box.
 */
class NestedTable internal constructor() : TableBlock() {
    var place: TablePlace = TablePlace.TOP
        private set

    /** This table also sat in [level], outside all others so far: the cut goes from the inside out. */
    internal fun addOuter(level: TableLevel) {
        place = TablePlace(listOf(level) + place.levels)
    }
}

/** Where this table sat before it was lifted ([NestedTable], [TablePiece]); [TablePlace.TOP] for any other. */
fun TableBlock.place(): TablePlace = when (this) {
    is NestedTable -> place
    is TablePiece -> place
    else -> TablePlace.TOP
}

/**
 * What the marker of a list item stands beside when the item starts with a lifted table: a line with nothing
 * on it, above the table. Markwon draws no marker for an item with no text at all.
 */
class MarkerLine : CustomNode()

/**
 * Lifts the fenced code blocks out of a top-level list's items (S8-A167), so each one is a top-level
 * block that the reader draws as a code block (panel, Copy, side-scroll, TextMate colours) instead of
 * a flat span inside the list's one TextView. The list is cut around each fence: the list up to the
 * fence, the fence, then the rest of the list. Display only, like [ListSplitter]: the text in memory
 * and the saved bytes are untouched. The PDF, which does not run [ParagraphSplitter.split], lifts them
 * with [liftAll] (S8-A184).
 *
 * Pieces are made like [ListSplitter]'s: an ordered piece starts at the number of its first item, and
 * what follows a fence in its item goes into a [ListContinuationItem] (the item's indent, no second
 * marker), followed by the list's next items in the same piece. A fence in a nested list is lifted by
 * the same cut done on that list, whose pieces go back under the outer item. Only fences reached
 * through list items are lifted: one inside a quote inside an item stays where it is. A fence that is
 * the first child of its item stays too: lifted, it would leave the item's marker on an empty line.
 *
 * S8-A173: tables are lifted the same way, each as a [NestedTable], so a table in a list item gets the
 * table block (cells, borders, side-scroll) instead of Markwon's flat row span, which drew no right
 * border and put the text on the row lines.
 *
 * S8-A208: a table is lifted out of quotes and callouts too, and when it is the first thing in its item
 * ([MarkerLine]). Markwon makes its row as wide as the whole text and draws it from the quote's or item's
 * indent on, so the end of the last column stuck out past the right edge and was cut off.
 */
internal object NestedFences {
    /**
     * Cuts [block], a list, quote or callout, around its nested fences and tables in place and returns the new
     * top-level nodes in order (pieces and lifted blocks), or [block] alone when it has none. Each lifted
     * fence goes into [depths] with the number of list items it sat in.
     */
    fun lift(block: Node, depths: MutableMap<Node, Int>, tablesOnly: Boolean = false): List<Node> {
        val rule = if (tablesOnly) TABLES else FENCES_AND_TABLES
        if (!rule.isCut(block)) return listOf(block)
        val parts = rule.cut(block, 1, depths)
        var anchor = block
        // A quote may be its own first piece, which is in its place already.
        parts.filterNot { it === block }.forEach {
            anchor.insertAfter(it)
            anchor = it
        }
        if (parts.first() !== block) block.unlink()
        return parts
    }

    /**
     * S8-A173: lifts only the tables of every top-level block of [document], for the parse sites that keep
     * the fences in their lists. A table already lifted is not in a list any more, so running this after
     * [ParagraphSplitter.split] or [liftAll] changes nothing.
     */
    fun liftTables(document: Node) = liftAll(document, HashMap(), tablesOnly = true)

    /**
     * S8-A184: lifts the fences and the tables of every top-level block of [document], for the PDF, which
     * never runs [ParagraphSplitter.split]. Each fence goes into [depths] as in [lift].
     */
    fun liftAll(document: Node, depths: MutableMap<Node, Int>, tablesOnly: Boolean = false) {
        var block = document.firstChild
        while (block != null) {
            val next = block.next
            lift(block, depths, tablesOnly)
            block = next
        }
    }

    private val FENCES_AND_TABLES = Rule(fences = true)
    private val TABLES = Rule(fences = false)

    /** Which blocks a cut lifts: tables always, fences unless [fences] is false. */
    private class Rule(val fences: Boolean) {
        /** The pieces of [block], whose items sit [depth] items deep, with its lifted blocks between them. */
        fun cut(block: Node, depth: Int, depths: MutableMap<Node, Int>): List<Node> {
            val parts = if (block is ListBlock) {
                Cutter(this, block, depth, depths).also { cutter -> children(block).forEach(cutter::add) }.parts
            } else {
                cutQuote(block, depth, depths)
            }
            parts.forEachIndexed { i, part ->
                (part as? NestedTable)?.addOuter(TableLevel(block !is ListBlock, i > 0, i < parts.lastIndex))
            }
            return parts
        }

        /** Whether [block] is a list, quote or callout that holds a block this cut lifts, at any depth. */
        fun isCut(block: Node): Boolean = when (block) {
            is ListBlock -> children(block).any(::hasLiftable)
            is BlockQuote, is CalloutBlock -> TABLES.hasLiftable(block)
            else -> false
        }

        fun hasLiftable(item: Node): Boolean = children(item).withIndex().any { (index, child) ->
            isLiftable(child, index) || isCut(child)
        }

        fun isLiftable(child: Node, index: Int) =
            child is TableBlock || (fences && index > 0 && child is FencedCodeBlock)
    }

    /**
     * S8-A208: the pieces of [quote], a quote or callout, with its tables between them. What stands before the
     * first table stays in [quote], so a callout keeps its title; what follows one goes on in a
     * [BlockQuoteContinuation] or [CalloutContinuation]. A quote that starts with a table has no piece above it.
     */
    private fun cutQuote(quote: Node, depth: Int, depths: MutableMap<Node, Int>): List<Node> {
        val content = children(quote).onEach { it.unlink() }
        val parts = ArrayList<Node>()
        if (quote is CalloutBlock) parts += quote
        var open = quote
        val cut = content.flatMap { child ->
            when {
                child is TableBlock -> listOf(nested(child))
                TABLES.isCut(child) -> TABLES.cut(child, depth, depths)
                else -> listOf(child)
            }
        }
        for (part in cut) {
            if (part is NestedTable) {
                parts += part
                open = QuoteSplitter.continuationOf(quote)
            } else if (part !is LinkReferenceDefinition || open.firstChild != null) {
                // A link definition draws nothing, so it gets no piece of its own.
                if (parts.lastOrNull() !== open) parts += open
                open.appendChild(part)
            }
        }
        return parts
    }

    /** One list's cut, item by item: the parts so far, the piece still open and the next item's number. */
    private class Cutter(val rule: Rule, val list: ListBlock, val depth: Int, val depths: MutableMap<Node, Int>) {
        val parts = ArrayList<Node>()
        private var open: ListBlock? = null
        private var number = ListSplitter.startOf(list)

        // Where the current item's children go: the item itself, then a continuation after each lifted fence.
        private var holder: Node = list

        // Whether something of the current item is in place, so its marker has a line to stand on.
        private var itemStarted = false

        private fun piece(): ListBlock = open ?: ListSplitter.emptyLike(list, number).also {
            parts += it
            open = it
        }

        /** [holder], put in a piece the first time it receives a child, so an empty one is never shown. */
        private fun attached(): Node {
            itemStarted = true
            return holder.also { if (it.parent == null) piece().appendChild(it) }
        }

        private fun lifted(fence: Node) {
            if (!itemStarted) attached().prependChild(MarkerLine())
            open = null
            parts += fence
            holder = ListContinuationItem()
        }

        fun add(item: Node) {
            val itemChildren = children(item)
            piece().appendChild(item)
            if (rule.hasLiftable(item)) {
                // The item keeps its marker and what comes before its first lifted fence.
                holder = item
                itemStarted = false
                itemChildren.forEachIndexed(::place)
            }
            number++
        }

        // Every child of the item passes through here in order and is moved: re-appended to the item itself
        // until the first lifted fence, then to a continuation. Moving all of them is what keeps the order.
        private fun place(index: Int, child: Node) {
            when {
                rule.isLiftable(child, index) -> {
                    child.unlink()
                    if (child is TableBlock) {
                        lifted(nested(child))
                    } else {
                        depths[child] = depth
                        lifted(child)
                    }
                }
                rule.isCut(child) -> {
                    child.unlink()
                    rule.cut(child, depth + 1, depths).forEach {
                        if (it is NestedTable || it is FencedCodeBlock) lifted(it) else attached().appendChild(it)
                    }
                }
                // A link definition draws nothing, so it gives the marker no line.
                child is LinkReferenceDefinition -> holder.takeIf { it.parent != null }?.appendChild(child)
                else -> attached().appendChild(child)
            }
        }
    }

    /** [table]'s head and body moved into a [NestedTable]. */
    private fun nested(table: TableBlock): NestedTable = NestedTable().also { lifted ->
        children(table).forEach { lifted.appendChild(it) }
    }

    private fun children(node: Node): List<Node> = generateSequence(node.firstChild) { it.next }.toList()
}
