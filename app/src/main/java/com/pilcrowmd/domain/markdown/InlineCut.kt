// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import com.pilcrowmd.domain.markdown.LongLineCut.MAX_BLOCK_CHARS
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text

/**
 * S8-A61: cuts one inline node too long for a reader block into several of its own kind, for
 * [ParagraphSplitter], and measures the text inline nodes paint, for it and [TableSplitter].
 *
 * [inlineSource] gives the source of an inline node commonmark does not know (a `$…$` formula, a
 * `:name:` emoji; see [Callouts.transform]). Such a node is measured by that source, not as 0 (S8-A62):
 * search and the Contents walk parse with commonmark alone, where the same source is plain text, and
 * both trees must cut at the same places or every later block is numbered one off between them.
 */
internal class InlineCut(private val inlineSource: (Node) -> String? = { null }) {
    /**
     * [node] as several siblings of its own kind of at most [MAX_BLOCK_CHARS] characters each, or
     * [node] alone when it fits or is not a kind a cut may go inside. A copy takes [node]'s own
     * children, so [node] is only to be dropped from the tree once this has returned copies.
     */
    fun cutToSize(node: Node): List<Node> {
        if (chars(node) <= MAX_BLOCK_CHARS && weight(node) <= ParagraphSplitter.MAX_BLOCK_SPANS) return listOf(node)
        return when (node) {
            is Text -> pieces(node.literal).map { Text(it) }
            is Code -> pieces(node.literal).map { Code(it) }
            else -> {
                if (emptyCopyOf(node) == null) return listOf(node)
                val inner = generateSequence(node.firstChild) { it.next }.toList().flatMap { cutToSize(it) }
                runsOf(inner).mapNotNull { run -> emptyCopyOf(node)?.also { piece -> run.forEach(piece::appendChild) } }
            }
        }
    }

    /**
     * [nodes] in runs of at most [MAX_BLOCK_CHARS] characters and fewer than
     * [ParagraphSplitter.MAX_BLOCK_SPANS] spans (the copy that wraps a run is one of them), each run at
     * least one node.
     */
    private fun runsOf(nodes: List<Node>): List<List<Node>> {
        val runs = ArrayList<List<Node>>()
        var run = ArrayList<Node>()
        var chars = 0
        var spans = 0
        for (node in nodes) {
            val nodeChars = chars(node)
            val nodeSpans = weight(node)
            val over = chars + nodeChars > MAX_BLOCK_CHARS || spans + nodeSpans >= ParagraphSplitter.MAX_BLOCK_SPANS
            if (run.isNotEmpty() && over) {
                runs += run
                run = ArrayList()
                chars = 0
                spans = 0
            }
            run += node
            chars += nodeChars
            spans += nodeSpans
        }
        if (run.isNotEmpty()) runs += run
        return runs
    }

    /** An empty node of [node]'s kind and attributes, for the kinds a cut may go inside; else null. */
    private fun emptyCopyOf(node: Node): Node? = when (node) {
        is StrongEmphasis -> StrongEmphasis(node.openingDelimiter)
        is Emphasis -> Emphasis(node.openingDelimiter)
        is Link -> Link(node.destination, node.title)
        is Strikethrough -> Strikethrough()
        is Highlight -> Highlight()
        else -> null
    }

    /** [literal] cut where [LongLineCut.pieceEnd] says, every character in exactly one piece. */
    private fun pieces(literal: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (from < literal.length) {
            val end = LongLineCut.pieceEnd(literal, from)
            out += literal.substring(from, end)
            from = end
        }
        return out
    }

    /**
     * The characters [node] paints as text, what its TextView has to lay out; a node [inlineSource]
     * knows counts as its source, which is what the parity tree holds in its place.
     */
    fun chars(node: Node): Int = when (node) {
        is Text -> node.literal.length
        is Code -> node.literal.length
        is HtmlInline -> node.literal.length
        else -> sourceLength(node) ?: generateSequence(node.firstChild) { it.next }.sumOf { chars(it) }
    }

    /**
     * How many spans [node] and everything inside it put on a TextView, at every level (S8-A106): an
     * emphasis, a code span, a link, a strikethrough, a highlight, an image or an inline HTML tag
     * is one each. A direct-children count misses one emphasis child that holds a thousand inner
     * spans. Text and line breaks paint no span, and a node [inlineSource] knows (a formula, an
     * emoji) counts none: search's tree sees its source as plain text, and both trees must cut at
     * the same places (S8-A62), so only kinds both trees have are counted.
     */
    fun weight(node: Node): Int {
        if (sourceLength(node) != null) return 0
        var total = if (node.paintsSpan()) 1 else 0
        var child = node.firstChild
        while (child != null) {
            total += weight(child)
            child = child.next
        }
        return total
    }

    /** The spans [node] paints itself, none of those inside it. */
    fun ownWeight(node: Node): Int = if (sourceLength(node) == null && node.paintsSpan()) 1 else 0

    private fun Node.paintsSpan() = this is Emphasis ||
        this is StrongEmphasis ||
        this is Strikethrough ||
        this is Highlight ||
        this is Code ||
        this is Link ||
        this is Image ||
        this is HtmlInline

    /** The length of [node]'s source when [inlineSource] knows it (a formula, an emoji); else null. */
    fun sourceLength(node: Node): Int? = inlineSource(node)?.length
}
