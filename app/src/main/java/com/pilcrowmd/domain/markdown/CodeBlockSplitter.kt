// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node

/**
 * One long code block, cut by [CodeBlockSplitter]: its whole [literal] (what Copy copies and what is
 * coloured, in one pass, so a string or comment that runs over a cut is coloured as one) and where
 * each piece starts in it. Compared by identity.
 */
class CodeBlockGroup internal constructor(val info: String?, val literal: String, private val starts: IntArray) {
    val pieceCount: Int get() = starts.size

    /** Where piece [index] starts in [literal]. */
    fun start(index: Int): Int = starts[index]

    /** Where piece [index] ends in [literal] (exclusive). */
    fun end(index: Int): Int = if (index + 1 < starts.size) starts[index + 1] else literal.length

    /** The piece holding the character at [offset] of [literal]. */
    fun pieceAt(offset: Int): Int {
        val found = starts.binarySearch(offset.coerceIn(0, literal.length))
        return if (found >= 0) found else -found - 2
    }
}

/**
 * A piece of a long code block: an ordinary [FencedCodeBlock] whose literal is lines
 * [CodeBlockGroup.start] to [CodeBlockGroup.end] of the [group]'s, so search, the headings drawer and
 * every other walker see a code block and count it as one. Only the reader needs [group] and [index].
 */
class CodeBlockPiece internal constructor(val group: CodeBlockGroup, val index: Int, original: FencedCodeBlock) :
    FencedCodeBlock() {
    init {
        fenceChar = original.fenceChar
        fenceLength = original.fenceLength
        fenceIndent = original.fenceIndent
        info = original.info
        literal = group.literal.substring(group.start(index), group.end(index))
    }

    val isFirst: Boolean get() = index == 0
    val isLast: Boolean get() = index == group.pieceCount - 1
}

/**
 * Cuts a long top-level code block into [CodeBlockPiece]s of about [PIECE_LINES] lines, so the reader
 * lays out, colours and records a bounded block per frame instead of one TextView holding the whole
 * block (issue #17: drawing a 100 KB block held the main thread over a second, with or without its
 * colours). Display only: the text in memory and the saved bytes are untouched (Safeguard 2), and the
 * PDF keeps the block whole.
 *
 * Only a block longer than [LONG_BLOCK_CHARS] or [LONG_BLOCK_LINES] is cut; a shorter one stays one
 * reader block, coloured as before. Front matter (drawn as its own card) is never cut. A Mermaid
 * fence (drawn as a picture) is cut only past [MERMAID_MAX_CHARS], when it is shown as source instead.
 * Cuts fall at line ends, and inside a line longer than [LINE_PIECE_CHARS] (S8-A65 to S8-A67), with code wrap
 * on or off. Every cut is decided from the block's start, so a prefix of a block that ends at a line end
 * is cut at the same places as the whole block (the Edit to Read caret mapping relies on this).
 */
object CodeBlockSplitter {
    /** A block longer than this is cut. Prism4j's colour-at-bind limit ([LONG_BLOCK_CHARS] chars, NEW-99a). */
    const val LONG_BLOCK_CHARS = 10_000

    /** A block with more lines than this is cut, whatever its length (the old TextMate line limit). */
    const val LONG_BLOCK_LINES = 2_000

    /**
     * A Mermaid fence longer than this is not drawn but shown as source, cut like any long block. It is
     * Mermaid's own default `maxTextSize`, so anything above it fails to render anyway; gating it here
     * keeps the renderer from hashing, quoting and failing on a source that cannot be drawn.
     */
    const val MERMAID_MAX_CHARS = 50_000

    /** Lines per piece: about two screens of code on a phone. */
    const val PIECE_LINES = 100

    /** A piece also ends at the first line end past this many chars, so long lines keep pieces small. */
    const val PIECE_CHARS = 8_000

    /**
     * In a block that is cut at all (past [LONG_BLOCK_CHARS] or [LONG_BLOCK_LINES]), a line longer than
     * this is cut inside, into pieces of at most this many chars (S8-A67). With code wrap off a row is
     * drawn whole, every glyph of it, and a row of 8,000 distinct CJK chars overflowed the GPU glyph
     * atlas, re-uploaded every frame (S8-A66 e5: 6 s to first text on the S24+, an ANR on the
     * emulator). Measured on the S24plus_API36 emulator, e5 with wrap off (S8-A67 report): 2,000
     * and 1,500 still took 4-5 s, 1,000 was on the limit, 750 drew in 2.5-2.7 s with a worst frame of
     * 1.8 s. A line no longer than this is never cut.
     */
    const val LINE_PIECE_CHARS = 750

    /**
     * Cut every long top-level code block of [document] in place. A line longer than [LINE_PIECE_CHARS] is cut
     * inside as well. A TextView runs minikin's line breaker over its whole text on the main thread,
     * wrapped (S8-A62 e3) or not (S8-A65 e5: a CJK line has a break chance at every char), and for one
     * line of 1 MB that froze the reader. With wrap off the pieces show as stacked rows that pan together.
     * [onCut] hears of each block that was cut, with its pieces (S8-A167: a block lifted out of a list hands
     * its indent on to them).
     */
    fun split(document: Node, onCut: (whole: Node, pieces: List<Node>) -> Unit = { _, _ -> }) {
        var block = document.firstChild
        while (block != null) {
            val next = block.next
            if (block is FencedCodeBlock && block !is CodeBlockPiece && isCut(block)) onCut(block, splitBlock(block))
            block = next
        }
    }

    private fun isCut(block: FencedCodeBlock): Boolean {
        if (block.isFrontmatter()) return false
        val literal = block.literal ?: return false
        if (fenceLanguage(block.info) == MERMAID_LANGUAGE) return literal.length > MERMAID_MAX_CHARS
        return literal.length > LONG_BLOCK_CHARS || lineCount(literal) > LONG_BLOCK_LINES
    }

    private fun splitBlock(block: FencedCodeBlock): List<Node> {
        val literal = block.literal
        val group = CodeBlockGroup(block.info, literal, pieceStarts(literal))
        val pieces = ArrayList<Node>(group.pieceCount)
        var anchor: Node = block
        for (index in 0 until group.pieceCount) {
            val piece = CodeBlockPiece(group, index, block)
            anchor.insertAfter(piece)
            anchor = piece
            pieces += piece
        }
        block.unlink()
        return pieces
    }

    /**
     * Piece starts: 0, then the start of the line after every [PIECE_LINES] lines or [PIECE_CHARS] chars.
     * A line longer than [LINE_PIECE_CHARS] starts a piece of its own and is cut inside where
     * [LongLineCut.pieceEnd] says (after its last space in the window, else at a character boundary);
     * what is left of it counts as one line of the next piece.
     */
    internal fun pieceStarts(literal: String): IntArray {
        val starts = ArrayList<Int>()
        starts += 0
        var pieceStart = 0
        var lines = 0
        var lineStart = 0
        var lineEnd = literal.indexOf('\n')
        while (lineEnd >= 0 && lineEnd + 1 < literal.length) {
            if (lineEnd - lineStart > LINE_PIECE_CHARS) {
                if (lineStart > pieceStart) starts += lineStart
                pieceStart = cutInside(literal, lineStart, lineEnd, starts)
                lines = 0
            }
            lines++
            val next = lineEnd + 1
            if (lines >= PIECE_LINES || next - pieceStart >= PIECE_CHARS) {
                starts += next
                pieceStart = next
                lines = 0
            }
            lineStart = next
            lineEnd = literal.indexOf('\n', next)
        }
        // The last line, which nothing follows (or only its line end).
        val lastEnd = if (lineEnd >= 0) lineEnd else literal.length
        if (lastEnd - lineStart > LINE_PIECE_CHARS) {
            if (lineStart > pieceStart) starts += lineStart
            cutInside(literal, lineStart, lastEnd, starts)
        }
        return starts.toIntArray()
    }

    /** Add the cuts inside the line [from] to [end] (its line end); returns where its last piece starts. */
    private fun cutInside(literal: String, from: Int, end: Int, starts: MutableList<Int>): Int {
        var pieceStart = from
        while (end - pieceStart > LINE_PIECE_CHARS) {
            val cut = LongLineCut.pieceEnd(literal, pieceStart, end, LINE_PIECE_CHARS)
            // One unbreakable cluster running to the line end: no piece of nothing after it.
            if (cut >= end) break
            starts += cut
            pieceStart = cut
        }
        return pieceStart
    }

    private fun lineCount(literal: String): Int {
        var count = 0
        var at = literal.indexOf('\n')
        while (at >= 0) {
            count++
            at = literal.indexOf('\n', at + 1)
        }
        return count
    }
}
