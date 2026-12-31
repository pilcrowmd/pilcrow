// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.graphics.Rect
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.R
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import org.commonmark.ext.gfm.tables.TableBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A175: a table wider than the page prints whole. Before, its columns kept the width they have on
 * screen, where the table scrolls, and the ones past the right margin were not on the page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfWideTableTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val renderer = warmedMarkwonRenderer(context)
    private val markwon = renderer.printMarkwon
    private val exporter = PdfExporter(context, renderer, NullMermaidRenderer)

    @Before
    fun initMaths() {
        // Robolectric never runs jlatexmath's init provider, and without it a formula stays source text.
        ru.noties.jlatexmath.JLatexMathAndroid.init(context)
    }

    private fun table(rows: List<List<String>>, align: String = "---"): String {
        fun line(cells: List<String>) = cells.joinToString(" | ", "| ", " |")
        return (listOf(line(rows.first()), line(rows.first().map { align })) + rows.drop(1).map(::line))
            .joinToString("\n")
    }

    private fun inBullet(table: String) = "- A bullet:\n\n" + table.lines().joinToString("\n") { "  $it" } + "\n"

    private fun widthOf(page: PdfPage) =
        (exporter.ptToPx(page.contentWidthPt.toFloat()) / PdfExporter.PRINT_SCALE).toInt()

    /** The one table of [markdown], laid out for [page], as rows of cells. */
    private fun printed(markdown: String, page: PdfPage = PdfPage.NORMAL, fontScale: Float = 1f): Printed {
        val builder = PdfContentLayoutBuilder(context)
        builder.page = page
        val node = parseTopLevelBlocks(markwon, markdown).filterIsInstance<TableBlock>().single()
        val width = widthOf(page)
        val root = builder.inflateMeasuredBlock(markwon, node, LayoutInflater.from(context), width, fontScale)
        val table = root.findViewById<LinearLayout>(R.id.table_layout)
        val rows = (0 until table.childCount).map { r ->
            val row = table.getChildAt(r) as ViewGroup
            (0 until row.childCount).map { row.getChildAt(it) as TextView }
        }
        return Printed(root, rows, page)
    }

    private inner class Printed(val root: View, val rows: List<List<TextView>>, page: PdfPage) {
        val cells = rows.flatten()
        private val width = widthOf(page)
        private val pxPerPt = width.toFloat() / page.contentWidthPt

        /** The table's text on paper, in points. */
        val textPt = cells.first().textSize / pxPerPt

        val columnWidths = rows.first().map { it.width }

        fun boxOf(cell: TextView) = Rect(0, 0, cell.width, cell.height).also {
            (root as ViewGroup).offsetDescendantRectToMyCoords(cell, it)
        }

        /** What a reader of the page can see of [cell]: the lines that lie whole in the cell and on the page. */
        fun drawnText(cell: TextView): String {
            val box = boxOf(cell)
            val right = minOf(box.right, width - root.paddingRight)
            val layout = cell.layout
            return (0 until layout.lineCount).filter { line ->
                val x = box.left + cell.totalPaddingLeft
                val y = box.top + cell.totalPaddingTop
                x + layout.getLineLeft(line) >= box.left &&
                    x + layout.getLineRight(line) <= right &&
                    y + layout.getLineTop(line) >= box.top &&
                    y + layout.getLineBottom(line) <= box.bottom
            }.joinToString("") { layout.text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        }

        fun brokenWords(): List<String> = cells.flatMap { cell ->
            val text = cell.text
            (1 until cell.layout.lineCount).map { cell.layout.getLineStart(it) }
                .filter { text[it - 1].isLetterOrDigit() && text[it].isLetterOrDigit() }
                .map { text.toString() }
        }
    }

    /** Every cell of [rows] is on the page, whole, and the columns line up. */
    private fun assertWhole(rows: List<List<String>>, printed: Printed) {
        assertEquals(rows, printed.rows.map { row -> row.map { printed.drawnText(it) } })
        val edges = printed.rows.map { row -> row.map { printed.boxOf(it).left to printed.boxOf(it).right } }
        assertEquals("columns line up", 1, edges.toSet().size)
    }

    private fun words(columns: Int, rows: Int = 3) = List(rows) { r -> List(columns) { c -> "Column$c row$r text" } }

    private val longText =
        "A long note that goes on for a while, so that it has to wrap in its column. ".repeat(4).trim()

    private val shapes: Map<String, List<List<String>>> = mapOf(
        "3 short" to List(3) { r -> List(3) { c -> "c$r$c" } },
        "7 columns" to words(7),
        "12 columns" to words(12),
        "long text" to listOf(
            listOf("Name", "Kind", "Notes", "Owner", "More", "State"),
            listOf("alpha", "one", longText, "somebody", longText, "open"),
        ),
        "no spaces, and right to left" to List(2) { r ->
            List(9) { c -> if (c % 2 == 0) "表格的一个单元格里的文字$r" else "نص طويل في خلية من الجدول $r" }
        },
        "long URL" to listOf(
            listOf("Name", "Link", "Notes", "Owner", "More"),
            listOf("alpha", "https://example.com/a/very/long/path/to/some-page.html?query=1", longText, "me", longText),
        ),
    )

    @Test
    fun everyCellIsOnThePage() {
        for (rows in shapes.values) {
            for (page in PdfPage.entries) {
                for (align in listOf("---", "--:", ":-:")) {
                    val source = table(rows, align)
                    assertWhole(rows, printed(source, page))
                    assertWhole(rows, printed(inBullet(source), page))
                }
            }
        }
    }

    @Test
    fun aLinkIsWholeAndStaysALink() {
        val rows = listOf(List(9) { "Head$it" }, List(9) { "[the project page $it](https://example.com/$it)" })
        val printed = printed(table(rows))
        assertEquals(List(9) { "the project page $it" }, printed.rows[1].map { printed.drawnText(it) })
        val links = printed.rows[1].map { (it.text as Spanned).getSpans(0, it.text.length, ClickableSpan::class.java) }
        assertTrue(links.all { it.size == 1 })
    }

    /** Every block is bound to measure it and again for each page it is on: the sizes must be the same. */
    @Test
    fun aTableOverTwoPagesIsDrawnTheSameOnBoth() {
        for (columns in listOf(3, 9, 16)) { // fits, wraps, shrinks
            val builder = PdfContentLayoutBuilder(context)
            val nodes = parseTopLevelBlocks(markwon, table(words(columns, rows = 60)))
            val width = widthOf(PdfPage.NORMAL)
            val measured = builder.measurePrintBlocks(markwon, nodes, width, 1f).single()
            assertTrue("fixture: over a page", measured.bottom - measured.top > PdfPage.NORMAL.textHeightPx(width))
            val fit = builder.tableFits.getValue(nodes.single() as TableBlock)
            repeat(2) {
                val spec = PdfContentLayoutBuilder.ParseSpec(markwon, nodes, width, 1f)
                builder.forEachBlock(spec) { _, _, view ->
                    val rows = view.findViewById<LinearLayout>(R.id.table_layout)
                    val row = rows.getChildAt(rows.childCount - 1) as ViewGroup
                    assertEquals("height", measured.bottom - measured.top, view.measuredHeight - view.paddingBottom)
                    assertEquals(fit.columnWidths.toList(), (0 until row.childCount).map { row.getChildAt(it).width })
                }
            }
            assertSame("decided once", fit, builder.tableFits.values.single())
        }
    }

    @Test
    fun theNextExportDecidesAgain() {
        val builder = PdfContentLayoutBuilder(context)
        val width = widthOf(PdfPage.NORMAL)
        val source = table(words(9))
        repeat(2) { builder.measurePrintBlocks(markwon, parseTopLevelBlocks(markwon, source), width, 1f) }
        assertEquals("nothing is kept of the first", 1, builder.tableFits.size)
    }

    @Test
    fun wideColumnsWrapAndNarrowOnesKeepTheirWidth() {
        val rows = shapes.getValue("long text")
        val printed = printed(table(rows))
        assertWhole(rows, printed)
        // The same narrow columns in a table that fits.
        val alone = printed(table(rows.map { listOf(it[0], it[1], it[3], it[5]) }))
        val narrow = listOf(0, 1, 3, 5).map { printed.columnWidths[it] }
        assertEquals("narrow columns", alone.columnWidths, narrow)
        assertEquals("text size", alone.textPt, printed.textPt, 0f)
        assertEquals("no word is broken", emptyList<String>(), printed.brokenWords())
    }

    @Test
    fun theTextShrinksOnlyWhenWordsWouldBreak() {
        val fits = printed(table(words(3)))
        val shrunk = printed(table(words(12)))
        assertTrue("${shrunk.textPt} pt", shrunk.textPt < fits.textPt && shrunk.textPt >= MIN_PT)
        assertEquals("no word is broken", emptyList<String>(), shrunk.brokenWords())
        assertEquals("one size in the whole table", 1, shrunk.cells.map { it.textSize }.toSet().size)
    }

    @Test
    fun atTheSmallestTextLongWordsBreak() {
        val rows = List(2) { r -> List(12) { c -> "Uninterruptedword${r}x$c" } }
        for (page in PdfPage.entries) {
            val printed = printed(table(rows), page)
            assertWhole(rows, printed)
            assertEquals(MIN_PT, printed.textPt, 0.05f)
            assertTrue("words are broken", printed.brokenWords().isNotEmpty())
        }
    }

    @Test
    fun aSmallReadingSizeIsNotEnlargedToTheSmallestText() {
        val small = printed(table(words(3)), fontScale = 0.5f)
        val wide = printed(table(words(30)), fontScale = 0.5f)
        assertEquals(small.textPt, wide.textPt, 0f)
    }

    /** The one formula of [cell] is drawn as a formula, on one line and inside the cell's padding. */
    private fun assertFormulaWhole(cell: TextView) {
        val span = (cell.text as Spanned).getSpans(0, cell.text.length, JLatexAsyncDrawableSpan::class.java).single()
        assertTrue("typeset, not its source", span.drawable.hasResult())
        assertEquals("one line", 1, cell.layout.lineCount)
        val room = cell.width - cell.paddingLeft - cell.paddingRight
        assertTrue("${span.drawable.bounds} in $room", span.drawable.bounds.width() in 1..room)
        assertTrue("line ${cell.layout.getLineWidth(0)} in $room", cell.layout.getLineWidth(0) <= room)
    }

    @Test
    fun aFormulaKeepsItsColumnWideEnough() {
        val formula = "$$\\frac{a+b+c+d+e+f}{g+h+i+j+k+l+m}$$"
        for (columns in listOf(8, 14)) { // wrapped at full size, and shrunk
            val texts = List(columns - 1) { "words that wrap $it" }
            val rows = listOf(List(columns) { "Head$it" }, listOf(formula) + texts)
            val printed = printed(table(rows))
            assertFormulaWhole(printed.rows[1][0])
            assertEquals(texts, printed.rows[1].drop(1).map { printed.drawnText(it) })
        }
    }

    @Test
    fun everyFormulaOfAShrunkTableShrinks() {
        val rows = List(4) { r -> List(14) { c -> if (r == 0) "Heading$c" else "$$\\frac{a+b}{c}$$" } }
        val formulas = printed(table(rows)).rows.drop(1).flatten().map { cell ->
            assertFormulaWhole(cell)
            (cell.text as Spanned).getSpans(0, cell.text.length, JLatexAsyncDrawableSpan::class.java).single()
        }
        assertEquals("one size", 1, formulas.map { it.drawable.bounds.toString() }.toSet().size)
    }

    @Test
    fun anEmptyColumnKeepsItsPadding() {
        val rows = List(2) { r -> List(12) { c -> if (c == 3) "" else "Uninterruptedword${r}x$c" } }
        val printed = printed(table(rows))
        assertWhole(rows, printed)
        val cell = printed.rows[0][3]
        assertTrue("${cell.width}", cell.width >= cell.paddingLeft + cell.paddingRight && cell.paddingLeft > 0)
    }

    @Test
    fun aWideFormulaIsNotCutAtItsCell() {
        val formula = "$$" + (1..12).joinToString("+") { "x_{$it}y_{$it}" } + "$$"
        assertFormulaWhole(printed(table(listOf(listOf("A", "B"), listOf(formula, "b")))).rows[1][0])
    }

    private companion object {
        const val MIN_PT = 6f
    }
}
