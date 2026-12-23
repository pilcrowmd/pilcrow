// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.ListContinuationItem
import com.pilcrowmd.domain.markdown.ListTable
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.TablePiece
import com.pilcrowmd.domain.markdown.TableSplitter
import com.pilcrowmd.domain.markdown.listDepth
import io.noties.markwon.Markwon
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A173: a table inside a list item is drawn like a top-level one, in Read mode and in the PDF:
 * every cell its own bordered view, with its padding, and the list going on after it. Before, Markwon's
 * row span drew it flat inside the list's text: no right border, text on the row lines (issue #49's
 * picture). The cut lifts it out of its list as a [ListTable] that keeps how deep it sat.
 */
@RunWith(RobolectricTestRunner::class)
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
    private fun pdfBlocks(source: String): List<Node> = children(ReaderTree.build(markwon, source, plain = false))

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
                assertEquals(source, listOf("ListBlock", "ListTable", "ListBlock"), blocks.map(::kind))
                assertEquals(source, depth, (blocks[1] as TableBlock).listDepth())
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
        listOf(bullet, numbered, deep).forEach { source ->
            val whole = words(markwon.parse(source))
            assertEquals(source, whole, readerBlocks(source).flatMap(::words))
            assertEquals(source, whole, pdfBlocks(source).flatMap(::words))
        }
    }

    @Test
    fun `a table first in its item, one in a quote, and a top-level table stay where they are`() {
        val first = readerBlocks("- ${table.lines().first()}\n  ${table.lines().drop(1).joinToString("\n  ")}\n")
        assertEquals(listOf("ListBlock"), first.map(::kind))

        val quoted = readerBlocks("- item\n\n  > ${table.lines().joinToString("\n  > ")}\n")
        assertEquals(listOf("ListBlock"), quoted.map(::kind))

        val top = readerBlocks("$table\n")
        assertEquals(listOf("TableBlock"), top.map(::kind))
        assertEquals(0, (top.single() as TableBlock).listDepth())
    }

    @Test
    fun `the PDF lifts the table but keeps a fence in its list`() {
        val source = "1. Code:\n   ```bash\n   ls\n   ```\n2. Table:\n\n${indented(table, 3)}\n"
        val blocks = pdfBlocks(source)
        assertEquals(listOf("ListBlock", "ListTable"), blocks.map(::kind))
        assertTrue(children(children(blocks[0]).first()).any { it is FencedCodeBlock })
    }

    @Test
    fun `a long table in a list is cut into pieces that keep its depth`() {
        val rows = (1..TableSplitter.PIECE_ROWS + 5).joinToString("\n") { "| r$it | $it |" }
        val long = "| H | V |\n|---|---|\n$rows"
        val blocks = readerBlocks("- Outer\n  - Inner:\n\n${indented(long, 4)}\n")
        val pieces = blocks.filterIsInstance<TablePiece>()
        assertEquals(2, pieces.size)
        assertEquals(listOf(2, 2), pieces.map { it.listDepth() })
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
}
