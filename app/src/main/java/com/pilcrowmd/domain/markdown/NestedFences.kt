// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node

/**
 * S8-A173: a table [NestedFences] lifted out of a list, [listDepth] list items deep. It is drawn by the
 * reader's and the PDF's table block, indented by that many list levels; the depth sits on the node,
 * because the PDF's tree carries no [ParagraphSeams].
 */
class ListTable internal constructor(val listDepth: Int) : TableBlock()

/** How many list items deep this table sat before it was lifted ([ListTable], [TablePiece]); 0 for any other. */
fun TableBlock.listDepth(): Int = when (this) {
    is ListTable -> listDepth
    is TablePiece -> listDepth
    else -> 0
}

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
 * S8-A173: tables are lifted the same way, each as a [ListTable], so a table in a list item gets the
 * table block (cells, borders, side-scroll) instead of Markwon's flat row span, which drew no right
 * border and put the text on the row lines.
 */
internal object NestedFences {
    /**
     * Cuts [list] around its nested fences in place and returns the new top-level nodes in order (list
     * pieces and lifted fences), or [list] alone when it has none. Each lifted fence goes into [depths]
     * with the number of list items it sat in.
     */
    fun lift(list: Node, depths: MutableMap<Node, Int>, tablesOnly: Boolean = false): List<Node> {
        val rule = if (tablesOnly) TABLES else FENCES_AND_TABLES
        if (list !is ListBlock || children(list).none(rule::hasLiftable)) return listOf(list)
        val parts = rule.cut(list, 1, depths)
        var anchor: Node = list
        parts.forEach {
            anchor.insertAfter(it)
            anchor = it
        }
        list.unlink()
        return parts
    }

    /**
     * S8-A173: lifts only the tables of every top-level list of [document], for the parse sites that keep
     * the fences in their lists. A table already lifted is not in a list any more, so running this after
     * [ParagraphSplitter.split] or [liftAll] changes nothing.
     */
    fun liftTables(document: Node) = liftAll(document, HashMap(), tablesOnly = true)

    /**
     * S8-A184: lifts the fences and the tables of every top-level list of [document], for the PDF, which
     * never runs [ParagraphSplitter.split]. Each fence goes into [depths] as in [lift].
     */
    fun liftAll(document: Node, depths: MutableMap<Node, Int>, tablesOnly: Boolean = false) {
        var block = document.firstChild
        while (block != null) {
            val next = block.next
            if (block is ListBlock) lift(block, depths, tablesOnly)
            block = next
        }
    }

    private val FENCES_AND_TABLES = Rule(fences = true)
    private val TABLES = Rule(fences = false)

    /** Which blocks a cut lifts: tables always, fences unless [fences] is false. */
    private class Rule(val fences: Boolean) {
        /** The pieces of [list], whose items sit [depth] items deep, with its lifted blocks between them. */
        fun cut(list: ListBlock, depth: Int, depths: MutableMap<Node, Int>): List<Node> =
            Cutter(this, list, depth, depths).also { cutter -> children(list).forEach(cutter::add) }.parts

        /** Whether [item] holds a block this cut lifts, directly or in a nested list. */
        fun hasLiftable(item: Node): Boolean = children(item).withIndex().any { (index, child) ->
            isLiftable(child, index) || (child is ListBlock && children(child).any(::hasLiftable))
        }

        fun isLiftable(child: Node, index: Int) =
            index > 0 && ((fences && child is FencedCodeBlock) || (child is TableBlock && child !is ListTable))
    }

    /** One list's cut, item by item: the parts so far, the piece still open and the next item's number. */
    private class Cutter(val rule: Rule, val list: ListBlock, val depth: Int, val depths: MutableMap<Node, Int>) {
        val parts = ArrayList<Node>()
        private var open: ListBlock? = null
        private var number = ListSplitter.startOf(list)

        // Where the current item's children go: the item itself, then a continuation after each lifted fence.
        private var holder: Node = list

        private fun piece(): ListBlock = open ?: ListSplitter.emptyLike(list, number).also {
            parts += it
            open = it
        }

        /** [holder], put in a piece the first time it receives a child, so an empty one is never shown. */
        private fun attached(): Node = holder.also { if (it.parent == null) piece().appendChild(it) }

        private fun lifted(fence: Node) {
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
                        lifted(asListTable(child, depth))
                    } else {
                        depths[child] = depth
                        lifted(child)
                    }
                }
                child is ListBlock && children(child).any(rule::hasLiftable) -> {
                    child.unlink()
                    rule.cut(child, depth + 1, depths).forEach {
                        if (it is ListBlock) attached().appendChild(it) else lifted(it)
                    }
                }
                else -> attached().appendChild(child)
            }
        }
    }

    /** [table]'s head and body moved into a [ListTable] that remembers its [depth]. */
    private fun asListTable(table: TableBlock, depth: Int): ListTable = ListTable(depth).also { lifted ->
        children(table).forEach { lifted.appendChild(it) }
    }

    private fun children(node: Node): List<Node> = generateSequence(node.firstChild) { it.next }.toList()
}
