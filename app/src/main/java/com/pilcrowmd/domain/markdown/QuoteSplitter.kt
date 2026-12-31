// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.node.BlockQuote
import org.commonmark.node.Node

/**
 * The rest of a block quote that [QuoteSplitter] cut (S8-A107). A [BlockQuote] to every walker; the
 * reader draws it with no gap to the piece before, so the quote bar runs on. [Callouts.transform]
 * turns one that follows a callout into a [CalloutContinuation].
 */
class BlockQuoteContinuation : BlockQuote()

/**
 * Cuts a top-level block quote or callout over the block budget into several, so the reader binds a
 * bounded block per frame (S8-A105: a quote of 75 KB was one TextView and bound for 0.8 s, a callout
 * for 1.1 s). Display only: the pieces are ordinary quotes, the text in memory and the saved bytes
 * are untouched, and the PDF export keeps the quote whole.
 *
 * The cut falls between the quote's children first, then inside a long paragraph
 * ([ParagraphSplitter.cutParagraph]) or a long list ([ListSplitter]), as for a list item. The first
 * piece is the original node, so a callout keeps its title and box; the others are
 * [BlockQuoteContinuation] or [CalloutContinuation]. Run before [Callouts.transform]. The caller marks
 * the pieces as seams.
 */
internal object QuoteSplitter {
    /** The pieces of [block] in order, or [block] alone when it fits or is not a quote or callout. */
    fun split(block: Node, inline: InlineCut, separated: MutableCollection<Node> = ArrayList()): List<Node> =
        if (block is BlockQuote || block is CalloutBlock) cut(block, inline, separated) else listOf(block)

    /**
     * [separated] takes each piece whose seam is a break between two of the quote's own blocks (a
     * paragraph break, which keeps its blank line), not a cut through one block.
     */
    private fun cut(quote: Node, inline: InlineCut, separated: MutableCollection<Node>): List<Node> {
        if (ListSplitter.fits(inline.chars(quote), inline.weight(quote))) return listOf(quote)
        val midCut = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Node, Boolean>())
        val nestedSeparated = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Node, Boolean>())
        val chunks = ListSplitter.chunksOf(quote, inline, { child ->
            if (child is BlockQuote) cut(child, inline, nestedSeparated) else null
        }, midCut)
        if (chunks.size < 2) return listOf(quote)
        // Later chunks first: they leave the quote, and what stays is the first chunk in its order.
        val rest = chunks.drop(1).map { chunk ->
            continuationOf(quote).also { piece ->
                if (chunk.first() !in midCut || chunk.first() in nestedSeparated) separated += piece
                chunk.forEach { piece.appendChild(it) }
            }
        }
        var anchor: Node = quote
        rest.forEach {
            anchor.insertAfter(it)
            anchor = it
        }
        return listOf(quote) + rest
    }

    /** An empty piece for what follows in [quote]. */
    internal fun continuationOf(quote: Node): Node =
        if (quote is CalloutBlock) CalloutContinuation(quote.kind) else BlockQuoteContinuation()
}
