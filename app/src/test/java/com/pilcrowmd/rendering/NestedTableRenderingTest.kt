// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.text.style.LeadingMarginSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.BlockQuoteContinuation
import com.pilcrowmd.domain.markdown.CalloutContinuation
import com.pilcrowmd.domain.markdown.CalloutKind
import com.pilcrowmd.domain.markdown.ListContinuationItem
import com.pilcrowmd.domain.markdown.MarkerLine
import com.pilcrowmd.domain.markdown.NestedTable
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.markdown.TablePiece
import com.pilcrowmd.domain.markdown.TableSplitter
import com.pilcrowmd.domain.markdown.place
import io.noties.markwon.Markwon
import io.noties.markwon.recycler.MarkwonAdapter
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A173: a table inside a list item is drawn like a top-level one, in Read mode and in the PDF:
 * every cell its own bordered view, with its padding, and the list going on after it. Before, Markwon's
 * row span drew it flat inside the list's text: no right border, text on the row lines (issue #49's
 * picture). The cut lifts it out of its list as a [NestedTable] that keeps where it sat.
 *
 * S8-A208: the same for a table in a quote or a callout, and for one that is the first thing in its item. Markwon
 * drew its row from the quote's bar on but as wide as the whole text, so the last column was cut at the right edge.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NestedTableRenderingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon: Markwon by lazy { buildPilcrowMarkwon(context) }

    private val table = "| Name | Value |\n|------|-------|\n| alpha | 1 |\n| beta | 22 |"

    private fun indented(text: String, by: Int) = text.lines().joinToString("\n") { " ".repeat(by) + it }

    private val bullet = "- A bullet with a table:\n\n${indented(table, 2)}\n\n  Text after the bullet table.\n- Next"
    private val numbered = "1. A numbered item:\n\n${indented(table, 3)}\n\n   After it.\n2. Two"
    private val deep = "- Outer\n  - Inner:\n\n${indented(table, 4)}\n\n    After the deep table.\n- Last"

    private fun children(node: Node) = generateSequence(node.firstChild) { it.next }.toList()

    /** The reader's cut: the split the reader runs, then the shared passes (as PrepareReaderModelUseCase). */
    private fun readerTransform(document: Node): ParagraphSeams {
        val seams = ParagraphSplitter.split(document)
        ReaderDocument.transform(
            document,
            splitLongParagraphs = false,
            splitLongCodeBlocks = true,
            splitLongTables = true,
            seams = seams,
        )
        return seams
    }

    private fun readerBlocks(source: String): List<Node> = markwon.parse(source).let { document ->
        readerTransform(document)
        children(document)
    }

    /** The PDF's cut. */
    private fun pdfBlocks(source: String): List<Node> =
        children(ReaderTree.build(markwon, source, plain = false, ParagraphSeams()))

    private fun words(node: Node): List<String> {
        val out = ArrayList<String>()
        fun walk(n: Node) {
            if (n is Text) out += n.literal
            children(n).forEach(::walk)
        }
        walk(node)
        return out
    }

    @Test
    fun `a table in a bullet, a numbered item and two lists deep becomes a table block between the list pieces`() {
        listOf(bullet to 1, numbered to 1, deep to 2).forEach { (source, depth) ->
            listOf(readerBlocks(source), pdfBlocks(source)).forEach { blocks ->
                assertEquals(source, listOf("ListBlock", "NestedTable", "ListBlock"), blocks.map(::kind))
                assertEquals(source, depth, (blocks[1] as TableBlock).place().levels.size)
                // The text after the table comes back under its item with no marker of its own.
                assertTrue(source, containsContinuation(blocks[2]))
            }
        }
    }

    private fun kind(node: Node) = when (node) {
        is ListBlock -> "ListBlock"
        else -> node.javaClass.simpleName
    }

    private fun containsContinuation(node: Node): Boolean =
        node is ListContinuationItem || children(node).any(::containsContinuation)

    @Test
    fun `no word is lost or moved by the cut`() {
        val inQuotes = listOf(quoted, "> Above.\n>\n$quoted\n>\n> Below.\n>\n$quoted", "- $quoted\n- Next")
        (listOf(bullet, numbered, deep) + inQuotes).forEach { source ->
            val whole = words(markwon.parse(source))
            assertEquals(source, whole, readerBlocks(source).flatMap(::words))
            assertEquals(source, whole, pdfBlocks(source).flatMap(::words))
        }
    }

    @Test
    fun `a top-level table stays where it is`() {
        val top = readerBlocks("$table\n")
        assertEquals(listOf("TableBlock"), top.map(::kind))
        assertEquals(0, (top.single() as TableBlock).place().levels.size)
    }

    /** What a table sat in, outermost first: `q` a quote, `i` an item, with `^` and `v` where that goes on. */
    private fun levels(node: Node) = (node as TableBlock).place().levels.joinToString(" ") {
        (if (it.isQuote) "q" else "i") + (if (it.above) "^" else "") + (if (it.below) "v" else "")
    }

    private val quoted = table.prependIndent("> ")

    @Test
    fun `a table in a quote or a callout becomes a table block between the pieces of the quote`() {
        val cut = listOf("BlockQuote", "NestedTable", "BlockQuoteContinuation")
        val shapes = mapOf(
            quoted to (listOf("NestedTable") to "q"),
            "> Above.\n>\n$quoted\n>\n> Below." to (cut to "q^v"),
            "> Above.\n>\n$quoted" to (cut.take(2) to "q^"),
            "$quoted\n>\n> Below." to (cut.drop(1) to "qv"),
            "> [!TIP]\n>\n$quoted\n>\n> Below." to
                (listOf("CalloutBlock", "NestedTable", "CalloutContinuation") to "q^v"),
            "!!! tip\n\n${indented(table, 4)}\n" to (listOf("CalloutBlock", "NestedTable") to "q^"),
            "> Above.\n>\n${table.prependIndent("> > ")}\n>\n> Below." to (cut to "q^v q"),
            "- Item\n\n${indented(quoted, 2)}\n  >\n  > Below.\n- Next" to
                (listOf("ListBlock", "NestedTable", "ListBlock") to "i^v qv"),
            "> - Item\n>\n${table.prependIndent(">   ")}\n>\n> Below." to (cut to "q^v i^"),
        )
        for ((source, expected) in shapes) {
            for (blocks in listOf(readerBlocks(source), pdfBlocks(source))) {
                assertEquals(source, expected.first, blocks.map(::kind))
                assertEquals(source, expected.second, levels(blocks.first { it is NestedTable }))
            }
        }
    }

    @Test
    fun `a table lifted out of a callout knows its callout, one in the quote after it has none`() {
        val callout = "> [!TIP]\n>\n$quoted\n>\n$quoted\n>\n> Below."
        val blocks = readerBlocks("$callout\n\n$quoted\n>\n> A plain quote.")
        val tables = blocks.filterIsInstance<NestedTable>()
        assertEquals(listOf(CalloutKind.TIP, CalloutKind.TIP, null), tables.map { it.place().callout })
        assertTrue(blocks[3] is CalloutContinuation)
        assertTrue(blocks.last() is BlockQuoteContinuation)
    }

    @Test
    fun `an item that starts with a table keeps its marker, on a line above the table`() {
        val shapes = listOf(
            "- ${indented(table, 2).trim()}\n\n  After.\n- Next",
            "- ${indented(quoted, 2).trim()}\n\n  After.\n- Next",
            "3. ${indented(table, 3).trim()}\n\n   After.\n4. Next",
            "- [r]: https://example.com\n\n${indented(table, 2)}\n\n  After.\n- Next",
        )
        for (source in shapes) {
            for (blocks in listOf(readerBlocks(source), pdfBlocks(source))) {
                assertEquals(source, listOf("ListBlock", "NestedTable", "ListBlock"), blocks.map(::kind))
                assertTrue(source, children(children(blocks[0]).single()).first() is MarkerLine)
                blocks[0].unlink() // as the adapter does
                val text = markwon.render(blocks[0])
                assertEquals("$source: one line for the marker", 1, text.length)
                assertEquals(source, 1, text.getSpans(0, text.length, LeadingMarginSpan::class.java).size)
            }
        }
        val rest = readerBlocks(shapes[2])[2]
        assertEquals("the item after it is the next number", 3, (rest as OrderedList).startNumber)
        assertTrue(containsContinuation(rest))
    }

    @Test
    fun `TalkBack does not stop on a line that holds only a marker`() {
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
        fun bound(node: Node): Int {
            node.unlink() // as the adapter does
            entry.bindHolder(markwon, holder, node)
            return holder.textView.importantForAccessibility
        }
        val usual = bound(readerBlocks("Text.").single())
        assertNotEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, usual)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, bound(readerBlocks("- ${indented(table, 2).trim()}")[0]))
        assertEquals("a recycled block is read out again", usual, bound(readerBlocks("- Item").single()))
    }

    @Test
    fun `a link definition beside a table in a quote makes no empty block`() {
        val blocks = readerBlocks("$quoted\n>\n> [r]: https://example.com\n\nEnd.")
        assertEquals(listOf("NestedTable", "Paragraph"), blocks.map(::kind))
    }

    /** The first table of [source] as the reader draws it, [WIDTH] px wide. */
    private fun drawnTable(source: String): TableBlockEntry.Holder {
        val document = markwon.parse(source)
        val state = ParagraphSeamState().also { it.seams = readerTransform(document) }
        val adapter = RecyclerAdapterEntries.buildMarkdownAdapter(context, markwon, seams = state)
        adapter.setParsedMarkdown(markwon, document)
        fun MarkwonAdapter.holderAt(at: Int) = onCreateViewHolder(FrameLayout(context), getItemViewType(at))
        val at = (0 until adapter.itemCount).first { adapter.holderAt(it) is TableBlockEntry.Holder }
        val holder = adapter.holderAt(at) as TableBlockEntry.Holder
        adapter.onBindViewHolder(holder, at)
        val view = holder.itemView
        view.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return holder
    }

    @Test
    fun `every column of a nested table can be reached, by scrolling when it is wide`() {
        fun row(cell: (Int) -> String) = (1..12).joinToString(" | ", "| ", " |") { cell(it) }
        val wide = listOf(row { "Column$it" }, row { "---" }, row { "value" }).joinToString("\n")
        for (rows in listOf(table, wide)) {
            val shapes = mapOf(
                "quote" to rows.prependIndent("> "),
                "callout" to "> [!NOTE]\n>\n" + rows.prependIndent("> "),
                "quote in a quote" to rows.prependIndent("> > "),
                "quote in an item" to "- Item\n\n" + rows.prependIndent("  > "),
                "first in its item" to "- " + indented(rows, 2).trim(),
            )
            for ((name, source) in shapes) {
                val holder = drawnTable(source)
                val view = holder.itemView
                assertTrue("$name: the table stands clear of the bar", view.paddingStart > 20)
                assertEquals("$name: starts at its indent", view.paddingStart, holder.table.left)
                view.scrollTo(Int.MAX_VALUE, 0)
                val lastEdge = holder.table.right - view.scrollX
                assertTrue("$name: the last column ends inside: $lastEdge", lastEdge <= WIDTH - view.paddingEnd)
                assertEquals("$name: scrolls only when it is wide", rows === wide, view.scrollX > 0)
            }
        }
    }

    @Test
    fun `the quote's bar and the callout's box run on beside the table, and stop where the quote does`() {
        fun barRows(source: String): Pair<List<Int>, Int> {
            val view = drawnTable(source).itemView
            val drawn = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(drawn))
            // Between the page margin and the first column.
            return (0 until drawn.height).filter { y -> (20..30).any { drawn.getPixel(it, y) != 0 } } to drawn.height
        }
        for (head in listOf("> Above.\n>\n", "> [!NOTE]\n>\n")) {
            val (through, height) = barRows("$head$quoted\n>\n> Below.")
            assertEquals("$head all the way", (0 until height).toList(), through)
            val (last, lastHeight) = barRows("$head$quoted")
            assertEquals("$head from the top edge", 0, last.first())
            assertEquals("$head to the page's gap", lastHeight - 1 - GAP, last.last())
        }
        val (alone, height) = barRows(quoted)
        assertEquals((GAP until height - GAP).toList(), alone)
    }

    @Test
    fun `the text beside the table has its bar up to the table`() {
        val inItem = "- Item\n\n  > In an item.\n  >\n${indented(quoted, 2)}"
        val document = markwon.parse("> Above.\n>\n$quoted\n>\n> Below.\n\nText.\n\n$inItem")
        val seams = readerTransform(document)
        val blocks = children(document)
        assertEquals(listOf(0), seams.quotesBelow(blocks[0]))
        assertEquals(emptyList<Int>(), seams.quotesAbove(blocks[0]))
        assertEquals(listOf(0), seams.quotesAbove(blocks[2]))
        assertEquals(emptyList<Int>(), seams.quotesBelow(blocks[2]))
        assertEquals("a quote one level in", listOf(1), seams.quotesBelow(blocks[4]))
    }

    @Test
    fun `the PDF lifts the table and the fence of a list`() {
        val source = "1. Code:\n   ```bash\n   ls\n   ```\n2. Table:\n\n${indented(table, 3)}\n"
        val blocks = pdfBlocks(source)
        // S8-A184: the fence that starts right under its item's text is lifted, as in the reader.
        assertEquals(listOf("ListBlock", "FencedCodeBlock", "ListBlock", "NestedTable"), blocks.map(::kind))
    }

    @Test
    fun `a long table in a list is cut into pieces that keep its depth`() {
        val rows = (1..TableSplitter.PIECE_ROWS + 5).joinToString("\n") { "| r$it | $it |" }
        val long = "| H | V |\n|---|---|\n$rows"
        val blocks = readerBlocks("- Outer\n  - Inner:\n\n${indented(long, 4)}\n")
        val pieces = blocks.filterIsInstance<TablePiece>()
        assertEquals(2, pieces.size)
        assertEquals(listOf(2, 2), pieces.map { it.place().levels.size })

        val inQuote = readerBlocks("> Above.\n>\n${long.prependIndent("> ")}").filterIsInstance<TablePiece>()
        assertEquals("the bar runs on from piece to piece", listOf("q^v", "q^"), inQuote.map(::levels))
    }

    @Test
    fun `a lifted table is drawn by the table entry, every cell bordered, indented under its item`() {
        val document = markwon.parse("$deep\n\n$table\n")
        val state = ParagraphSeamState().also { it.seams = readerTransform(document) }
        val adapter = RecyclerAdapterEntries.buildMarkdownAdapter(context, markwon, seams = state)
        adapter.setParsedMarkdown(markwon, document)
        val step = markwon.configuration().theme().blockMargin
        assertTrue(step > 0)
        // Positions: 0 list, 1 lifted table, 2 rest of the list, 3 top-level table.
        assertEquals(4, adapter.itemCount)

        // One holder for both tables in turn, as a recycler would reuse it.
        val holder = adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(1))
            as TableBlockEntry.Holder
        val start = holder.itemView.paddingStart

        adapter.onBindViewHolder(holder, 1)
        assertEquals("indented two list levels", start + 2 * step, holder.itemView.paddingStart)
        val rows = (0 until holder.table.childCount).map { holder.table.getChildAt(it) as LinearLayout }
        assertEquals(3, rows.size)
        val cells = rows.flatMap { row -> (0 until row.childCount).map { row.getChildAt(it) as TextView } }
        assertEquals(listOf("Name", "Value", "alpha", "1", "beta", "22"), cells.map { it.text.toString() })
        // Each cell draws its own four borders (the right one included) and keeps the text off them.
        assertTrue(cells.all { it.background is GradientDrawable && it.paddingStart > 0 && it.paddingTop > 0 })

        adapter.onBindViewHolder(holder, 3)
        assertEquals("a top-level table gets the layout's padding back", start, holder.itemView.paddingStart)
    }

    private companion object {
        const val WIDTH = 400

        /** The space above and below a table block, at the tests' density of 1. */
        const val GAP = 8
    }
}
