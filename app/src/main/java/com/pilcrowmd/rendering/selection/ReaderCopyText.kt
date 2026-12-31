// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.text.Spanned
import android.util.Log
import com.pilcrowmd.domain.markdown.CalloutBlock
import com.pilcrowmd.domain.markdown.CodeBlockPiece
import com.pilcrowmd.domain.markdown.Details
import com.pilcrowmd.domain.markdown.FootnoteDefinitionBlock
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.PlainTextChunks
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.markdown.drawnRows
import com.pilcrowmd.rendering.CeMacroShimPlugin
import com.pilcrowmd.rendering.DetailsState
import com.pilcrowmd.rendering.FootnoteJumpSpan
import com.pilcrowmd.rendering.MarkerLineSpan
import com.pilcrowmd.rendering.MathSourceSpan
import com.pilcrowmd.rendering.readerFormulaSource
import io.noties.markwon.Markwon
import io.noties.markwon.core.spans.CodeBlockSpan
import io.noties.markwon.core.spans.CodeSpan
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import io.noties.markwon.ext.latex.JLatexMathBlock
import io.noties.markwon.ext.tables.TableRowSpan
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.node.BlockQuote
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HtmlBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.ext.gfm.tables.TableRow as MdTableRow

/**
 * M-163: the text of a selection, as the reader shows it. Built from [model], not from views, so blocks that are
 * off screen are in it. Each block is rendered as the reader renders it, which is what makes an offset on
 * screen the same offset here; what is drawn and not written (list markers, formulas) is put in from the tree.
 *
 * Main thread only: a render writes list numbers into the tree for a moment, and the reader renders there too.
 */
@Suppress("TooManyFunctions") // one short function per kind of block, and what they share
internal class ReaderCopyText(
    private val markwon: Markwon,
    private val model: ReaderModel,
    private val details: DetailsState,
    private val words: ReaderWords,
    /** What stands for a picture that has no description. */
    private val pictureWord: String,
) {
    private val blocks = model.blocks
    private val seams = (model as? ReaderModel.Markdown)?.seams ?: ParagraphSeams.NONE

    /** The text of [selected]. [pause] is called before each block, so a long note can let the screen draw. */
    suspend fun of(selected: SelectedText, pause: suspend () -> Unit = {}): String {
        if (model is ReaderModel.Plain) return plain(selected)
        val out = StringBuilder()
        var block = selected.start.block
        while (block <= minOf(selected.end.block, blocks.lastIndex)) {
            pause()
            val pieces = blocks.piecesOf(block)
            val offsets = selected.offsetsIn(block)?.takeUnless { details.isHidden(block) }
            val text = offsets?.let { textOf(block, pieces, it, alone = selected.isInsideOneBlock()) }
            if (!text.isNullOrBlank()) {
                if (out.isNotEmpty()) out.append(between(out, blocks.getOrNull(block - 1), blocks[block]))
                out.append(text)
            }
            block = pieces.last + 1
        }
        return out.toString()
    }

    /** A plain text is on screen as it is in the file, so the file's own characters are the copy. */
    private fun plain(selected: SelectedText): String {
        val starts = PlainTextChunks.chunkStarts(model.content)
        fun at(place: TextPlace): Int {
            val start = starts.getOrNull(place.block) ?: return model.content.length
            val chunkEnd = starts.getOrNull(place.block + 1) ?: model.content.length
            return if (place.offset >= chunkEnd - start) chunkEnd else start + place.offset
        }
        return model.content.substring(at(selected.start), at(selected.end))
    }

    /** One blank line between two blocks; where the reader cut one block in two, only what the cut took out. */
    private fun between(before: CharSequence, previous: Node?, next: Node): String = when {
        !seams.continuesPrevious(next) || seams.separated(next) -> "\n\n"
        previous is CalloutBlock && previous.firstChild == null -> "\n" // the title of a callout, cut from its text
        // A paragraph, also one in a quote or an item, is cut after a space, or at a line break, drawn as a space.
        before.last().isWhitespace() -> ""
        startsWithList(next) -> "\n" // cut between its items, or their lines
        else -> " "
    }

    /** Whether this piece is a list, or a quote that starts with one, at any depth. */
    private fun startsWithList(piece: Node?): Boolean = when (piece) {
        is BlockQuote, is CalloutBlock -> startsWithList(piece.firstChild)
        else -> piece is ListBlock
    }

    @Suppress("TooGenericExceptionCaught") // Safeguard 3: a block that cannot be read is left out, never a crash
    private fun textOf(block: Int, pieces: IntRange, offsets: IntRange, alone: Boolean): String = try {
        when (val node = blocks[block]) {
            is FencedCodeBlock -> ((node as? CodeBlockPiece)?.group?.literal ?: node.literal).orEmpty().trimEnd('\n')
            is TableBlock -> pieces.flatMap { rowsOf(blocks[it] as TableBlock) }.joinToString("\n")
            is FootnoteDefinitionBlock -> {
                val marker = if (offsets.first == 0 && !alone) "[${node.ordinal ?: node.label}] " else ""
                marker + written(node, offsets, alone)
            }
            else -> detailsHeader(block)?.let { it.substring(offsets.within(it.length)) }
                ?: written(node, offsets, alone)
        }
    } catch (e: Exception) {
        Log.e("ReaderCopyText", "block left out of the copy: ${e.javaClass.simpleName}")
        ""
    }

    /** What a `<details>` header shows: its title and, while the section is open, the text in the same block. */
    private fun detailsHeader(block: Int): String? {
        val literal = (blocks[block] as? HtmlBlock)?.literal ?: return null
        val header = Details.parseHeader(literal, words.detailsSummary) ?: return null
        val showsBody = details.isExpanded(block) && header.inlineBody.isNotEmpty()
        return if (showsBody) header.summary + "\n" + header.inlineBody else header.summary
    }

    private fun rowsOf(table: TableBlock): List<String> =
        table.drawnRows().filterNot { it.repeated }.map { cellsOf(it.row) }.toList()

    private fun cellsOf(row: MdTableRow): String =
        row.children().filterIsInstance<TableCell>().joinToString("\t") { cell ->
            written(cell, 0 until BLOCK_END, alone = false).replace(LINE_OR_TAB, " ").trim()
        }

    /** The text [node] renders to, from the first of [offsets] to the last, with what is only drawn written out. */
    private fun written(node: Node, offsets: IntRange, alone: Boolean): String {
        val text = markwon.render(node)
        val selected = offsets.within(text.length)
        val edits = edits(node, text, selected, alone)
        // A formula, a footnote number and a table row are one thing: a selection that touches one has all of it.
        val touched = edits.filter { it.isWhole && it.start <= selected.last && it.end > selected.first }
        val from = minOf(selected.first, touched.minOfOrNull { it.start } ?: selected.first)
        val to = maxOf(selected.last + 1, touched.maxOfOrNull { it.end } ?: 0)
        val out = StringBuilder()
        var at = from
        for (edit in edits) {
            if (edit.start < at || edit.start >= to || edit.end > to) continue
            out.append(text, at, edit.start).append(edit.with)
            at = edit.end
        }
        return out.append(text, at, maxOf(at, to)).toString().replace(NO_DESCRIPTION, pictureWord)
    }

    /** Write [with] in place of the text from [start] to [end]. */
    private class Edit(val start: Int, val end: Int, val with: String, val isWhole: Boolean = false)

    private fun edits(node: Node, text: Spanned, selected: IntRange, alone: Boolean): List<Edit> {
        val edits = ArrayList<Edit>()
        listMarkers(text, selected, alone, edits)
        drawnFromTree(node, text, edits)
        for (span in text.spans<MarkerLineSpan>()) {
            text.rangeOf(span).let { (start, end) ->
                edits +=
                    Edit(start, end, "")
            }
        }
        for (span in text.spans<FootnoteJumpSpan>()) {
            val (start, end) = text.rangeOf(span)
            edits += Edit(start, end, "[${text.substring(start, end)}]", isWhole = true)
        }
        // Markwon pads inline code with a no-break space on both sides, and a code block with a line of one.
        for (span in text.spans<CodeSpan>()) trimPadding(text, text.rangeOf(span), "\u00a0", "\u00a0", edits)
        for (span in text.spans<CodeBlockSpan>()) trimPadding(text, text.rangeOf(span), "\u00a0\n", "\n\u00a0", edits)
        return edits.sortedWith(compareBy({ it.start }, { it.end }))
    }

    /**
     * An item's marker, indented by the items around it. Not for a selection inside that one item: holding a
     * word of a list and copying it gives the word.
     */
    private fun listMarkers(text: Spanned, selected: IntRange, alone: Boolean, edits: MutableList<Edit>) {
        val items = text.spans<ListMarkerSpan>().map { it to text.rangeOf(it) }
        for ((item, range) in items) {
            val (start, end) = range
            val insideItem = alone && start <= selected.first && end > selected.last
            if (insideItem) continue
            val depth = items.count { (other, around) ->
                other !== item &&
                    around.first <= start &&
                    around.second >= end &&
                    around.second - around.first > end - start
            }
            edits += Edit(start, start, INDENT.repeat(depth) + item.marker)
        }
    }

    /**
     * Formulas and the rows of a table inside another block. Their spans do not say what they draw, so each is
     * paired with its node: both come in reading order. If the counts differ, the text stays as rendered.
     */
    private fun drawnFromTree(node: Node, text: Spanned, edits: MutableList<Edit>) {
        val inTree = listOf(node) + node.descendants()
        val formulas = inTree.filter { readerFormulaSource(it) != null }
        val drawn = (text.spans<JLatexAsyncDrawableSpan>() + text.spans<MathSourceSpan>()).map(text::rangeOf)
        pair(drawn, formulas) { (start, end), formula -> edits += Edit(start, end, sourceOf(formula), isWhole = true) }
        val rows = inTree.filterIsInstance<MdTableRow>()
        val drawnRows = text.spans<TableRowSpan>().map(text::rangeOf)
        pair(drawnRows, rows) { (start, end), row -> edits += Edit(start, end, cellsOf(row), isWhole = true) }
    }

    private fun <T> pair(ranges: List<Pair<Int, Int>>, nodes: List<T>, use: (Pair<Int, Int>, T) -> Unit) {
        if (ranges.size == nodes.size) ranges.sortedBy { it.first }.zip(nodes, use)
    }

    private fun sourceOf(formula: Node): String {
        val latex = CeMacroShimPlugin.sourceOf(formula) ?: readerFormulaSource(formula).orEmpty()
        return if (formula is JLatexMathBlock) "$$\n${latex.trim()}\n$$" else "$${latex.trim()}$"
    }

    private fun trimPadding(
        text: Spanned,
        at: Pair<Int, Int>,
        before: String,
        after: String,
        edits: MutableList<Edit>,
    ) {
        val (start, end) = at
        if (end - start < before.length + after.length) return
        if (text.startsWith(before, start)) edits += Edit(start, start + before.length, "")
        if (text.startsWith(after, end - after.length)) edits += Edit(end - after.length, end, "")
    }

    private companion object {
        /** What a picture without a description is drawn over; with one, that is the text under it. */
        const val NO_DESCRIPTION = "\uFFFC"
        const val INDENT = "  "
        val LINE_OR_TAB = Regex("[\\n\\t]+")
    }
}

/** Whether the selection starts and ends at a character of one block; Select all and "copy the block" do not. */
private fun SelectedText.isInsideOneBlock() = start.block == end.block && end.offset != BLOCK_END

private fun IntRange.within(length: Int) = first.coerceAtMost(length)..minOf(last, length - 1)

private inline fun <reified T : Any> Spanned.spans(): List<T> = getSpans(0, length, T::class.java).toList()

private fun Spanned.rangeOf(span: Any) = getSpanStart(span) to getSpanEnd(span)

private fun Node.children(): List<Node> = generateSequence(firstChild) { it.next }.toList()

/** In reading order. A table row is one drawing, so what is inside it is not listed. */
private fun Node.descendants(): List<Node> =
    children().flatMap { if (it is MdTableRow) listOf(it) else listOf(it) + it.descendants() }
