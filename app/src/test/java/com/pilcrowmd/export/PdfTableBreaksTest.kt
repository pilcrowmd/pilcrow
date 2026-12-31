// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.R
import com.pilcrowmd.domain.model.PdfColors
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.toArgb
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import io.noties.markwon.ext.tables.TableRowSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** S8-A192: a page ends between two rows of a table, never in a row that fits on a page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfTableBreaksTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val renderer = warmedMarkwonRenderer(context)
    private val exporter = PdfExporter(context, renderer, NullMermaidRenderer)

    @Before
    fun initMaths() {
        // Robolectric never runs jlatexmath's init provider, and without it a formula stays source text.
        ru.noties.jlatexmath.JLatexMathAndroid.init(context)
    }

    /** One row as printed: its top and bottom in the document, and those of each line in its cells. */
    private class Row(val top: Int, val bottom: Int, val lines: List<Pair<Int, Int>>)

    private class Printed(
        val starts: List<Int>,
        val blocks: List<PrintBlock>,
        val rows: List<Row>,
        val pageHeight: Int,
    ) {
        /** The page starts inside the table. */
        val cuts get() = starts.filter { it > rows.first().top && it < rows.last().bottom }

        fun pageOf(row: Row) = starts.indexOfLast { it <= row.top }
    }

    /** Passes 1 and 2 of the export without the drawing. [rowsOf] reads the rows of a block's view, from its top. */
    private fun printed(
        markdown: String,
        margins: PdfMargins = PdfMargins.NORMAL,
        rowsOf: (View) -> List<Row> = ::viewRows,
    ): Printed {
        val page = PdfPage.of(margins)
        val builder = exporter.layoutBuilder.also { it.page = page }
        val markwon = renderer.printMarkwonFor(1f, PdfPalette.PRINT.code)
        builder.seams.clear()
        val nodes = parseTopLevelBlocks(markwon, markdown, builder.seams)
        val width = (exporter.ptToPx(page.contentWidthPt.toFloat()) / PdfExporter.PRINT_SCALE).toInt()
        val height = (exporter.ptToPx(page.contentHeightPt.toFloat()) / PdfExporter.PRINT_SCALE).toInt()
        val blocks = builder.measurePrintBlocks(markwon, nodes, width, 1f)
        val rows = mutableListOf<Row>()
        builder.forEachBlock(PdfContentLayoutBuilder.ParseSpec(markwon, nodes, width, 1f)) { i, _, view ->
            val y = blocks[i].top
            rowsOf(view).mapTo(rows) { row ->
                Row(y + row.top, y + row.bottom, row.lines.map { (top, bottom) -> y + top to y + bottom })
            }
        }
        return Printed(pageStartsFor(blocks, height), blocks, rows, height)
    }

    private fun viewRows(root: View): List<Row> {
        val table = root.findViewById<ViewGroup>(R.id.table_layout) ?: return emptyList()
        fun boxOf(view: View) = Rect(0, 0, view.width, view.height)
            .also { (root as ViewGroup).offsetDescendantRectToMyCoords(view, it) }
        return (0 until table.childCount).map { table.getChildAt(it) as ViewGroup }.map { row ->
            val cells = (0 until row.childCount).map { row.getChildAt(it) as TextView }
            val lines = cells.flatMap { cell ->
                val text = boxOf(cell).top + cell.totalPaddingTop
                cell.layout.linesFrom(text)
            }
            Row(boxOf(row).top, boxOf(row).bottom, lines)
        }
    }

    /** The lines of text of a prose block that begin with one of [starts], each up to the next one. */
    private fun textRows(starts: Regex): (View) -> List<Row> = { root ->
        val view = root as? TextView
        val layout = view?.layout
        val lines = layout?.linesFrom(view.totalPaddingTop).orEmpty()
        val firsts = lines.indices.filter { starts.matchesAt(layout!!.text, layout.getLineStart(it)) }
        firsts.mapIndexed { i, first ->
            val last = (firsts.getOrNull(i + 1) ?: lines.size) - 1
            Row(lines[first].first, lines[last].second, emptyList())
        }
    }

    private fun assertCutBetweenRows(name: String, printed: Printed, cuts: Int = 1) {
        assertTrue("fixture: $name is cut: ${printed.starts}", printed.cuts.size >= cuts)
        for (cut in printed.cuts) {
            assertTrue("$name: $cut goes through a row", printed.rows.none { it.top < cut && cut < it.bottom })
        }
        // And at the last one that fits: the first row of a page would not have fitted on the page before.
        for (cut in printed.cuts) {
            val next = printed.rows.first { it.top >= cut }
            val before = printed.starts[printed.starts.indexOf(cut) - 1]
            assertTrue("$name: page filled", next.bottom - before > printed.pageHeight)
        }
    }

    @Test
    fun aPageEndsAtTheBottomOfARow() {
        val shapes = mapOf(
            "one line" to table(70) { listOf("r$it", "value", "n") },
            "wrapped" to table(40) { listOf("r$it", "value", WORDS.repeat(1 + it % 4)) },
            "centred" to table(40, ":-:") { listOf("r$it", "value", WORDS.repeat(1 + it % 4)) },
            "made to fit" to table(40, columns = 12) { r -> List(12) { "Column$it row$r text" } },
        )
        for (margins in PdfMargins.entries) {
            for ((name, table) in shapes) {
                assertCutBetweenRows("$name, $margins", printed("# Title\n\n$table", margins))
                val inList = "- Item:\n\n" + table.prependIndent("  ")
                assertCutBetweenRows("$name in a list, $margins", printed(inList, margins))
            }
        }
    }

    @Test
    fun theBordersAreWholeOnBothPages() {
        val pages = exporter.exportBitmaps(table(40) { listOf("r$it", "value", WORDS.repeat(1 + it % 4)) })
        assertTrue("fixture: over two pages", pages.size > 2)
        for ((i, page) in pages.withIndex()) {
            val ink = page.ink()
            assertTrue("page ${i + 1} opens with a border: $ink", page.hasBorder(ink, ink.top..ink.top + 1))
            assertTrue("page ${i + 1} ends with a border: $ink", page.hasBorder(ink, ink.bottom - 2 until ink.bottom))
        }
    }

    private fun Bitmap.ink() = Rect(width, height, 0, 0).also { box ->
        for (y in 0 until NUMBER_ZONE_TOP) {
            for (x in 0 until width) if (getPixel(x, y) != Color.WHITE) box.union(x, y, x + 1, y + 1)
        }
    }

    /** One of [rows] is drawn from edge to edge, but for the corners. */
    private fun Bitmap.hasBorder(ink: Rect, rows: IntRange) =
        rows.any { y -> (ink.left + 2 until ink.right - 2).all { getPixel(it, y) != Color.WHITE } }

    @Test
    fun aRowTallerThanAPageStartsWhereItIsAndIsCutBetweenLines() {
        val shapes = mapOf(
            "beside a short cell" to ("---" to listOf("short", TALL)),
            "beside a short centred cell" to (":-:" to listOf("short", TALL)),
            "formulas beside text" to ("---" to listOf("$WORDS $$\\frac{a+b}{c}$$ ".repeat(60), TALL)),
            "one formula, then text" to ("---" to listOf("$$\\frac{a}{\\frac{b}{c}}$$ " + WORDS.repeat(70), TALL)),
        ) + (70..73).associate { "two tall cells, centred, $it" to (":-:" to listOf(WORDS.repeat(it), TALL)) }
        for ((name, shape) in shapes) {
            val (align, tall) = shape
            val table = table(3, align, columns = 2) { if (it == 1) tall else listOf("a$it", "b") }
            val printed = printed("Text.\n\n$table")
            val row = printed.rows[1]
            assertTrue("fixture: $name is taller than two pages", row.bottom - row.top > 2 * printed.pageHeight)
            assertEquals("$name starts on page 1", 0, printed.pageOf(row))
            val cuts = printed.cuts.filter { it > row.top && it < row.bottom }
            assertTrue("$name is cut in the row: $cuts", cuts.size >= 2)
            for (cut in cuts) {
                assertTrue("$name: $cut goes through a line", row.lines.none { it.first < cut && cut < it.second })
                assertTrue("$name: text above $cut", row.lines.any { it.second <= cut })
                assertTrue("$name: text below $cut", row.lines.any { it.first >= cut })
            }
            val last = row.lines.maxOf { it.second }
            val strips = printed.blocks.last().breaks.filter { it in last until row.bottom }
            assertEquals("$name: no strip of empty cell on its own", emptyList<Int>(), strips)
            val fill = printed.starts.zipWithNext { a, b -> b - a }.dropLast(1).min()
            assertTrue("$name: pages are filled: $fill of ${printed.pageHeight}", fill > printed.pageHeight * 0.9)
        }
    }

    @Test
    fun theHeaderStaysWithTheFirstRowAndTheHeadingWithBoth() {
        val table = table(4) { listOf("r$it", "value", WORDS.repeat(3)) }
        for ((name, markdown) in mapOf("alone" to table, "under headings" to "# One\n\n## Two\n\n$table")) {
            val pages = (10..FULL_PAGE).map { lines ->
                val printed = printed(filler(lines) + markdown)
                val (header, first) = printed.rows
                assertEquals("$name after $lines lines", printed.pageOf(header), printed.pageOf(first))
                for (heading in printed.blocks.filter { it.keepWithNext }) {
                    val page = printed.starts.indexOfLast { it <= heading.top }
                    assertEquals("heading after $lines lines", printed.pageOf(header), page)
                }
                if (printed.pageOf(header) == 1) {
                    val top = printed.blocks.firstOrNull { it.keepWithNext } ?: printed.blocks.last()
                    assertEquals("$name after $lines lines opens page 2", top.top, printed.starts[1])
                    assertTrue("only when it did not fit", first.bottom > printed.pageHeight)
                }
                printed.pageOf(header)
            }
            assertEquals("fixture: $name stays for some fillers and moves for others", setOf(0, 1), pages.toSet())
        }
    }

    @Test
    fun theSpaceUnderATableDoesNotMoveIt() {
        // One header and one row, so there is no place to cut: whole on page 1 as long as its last border is.
        val table = table(1) { listOf("a", "b", "c") }
        val text = printed("Text.\n\n$table")
        val row = text.rows.last()
        val block = text.blocks.last()
        assertEquals("the block ends with its last row", row.bottom, block.bottom)
        val next = printed("Text.\n\n$table\n\nEnd.").blocks.last()
        assertEquals("the next block keeps its place", row.bottom + SPACE, next.top)
    }

    @Test
    fun aTableInAQuoteOrFirstInItsItemIsCutBetweenRowsToo() {
        val table = table(40) { listOf("r$it", "value", WORDS.repeat(1 + it % 4)) }
        val shapes = mapOf(
            "quote" to "> Text.\n>\n" + table.prependIndent("> "),
            "callout" to "> [!NOTE]\n>\n" + table.prependIndent("> ") + "\n>\n> After.",
            "quote in an item" to "- Item\n\n" + table.prependIndent("  > "),
            "first in its item" to "- " + table.prependIndent("  ").trim(),
        )
        for ((name, markdown) in shapes) {
            val printed = printed(markdown)
            assertEquals("fixture: $name rows", 41, printed.rows.size)
            assertCutBetweenRows(name, printed)
        }
    }

    @Test
    fun everyColumnOfATableInAQuoteIsOnThePage() {
        val shapes = mapOf(
            "three columns" to table(2) { listOf("r$it", WORDS.repeat(4), WORDS.repeat(4)) },
            "twelve columns" to table(2, columns = 12) { r -> List(12) { "Column$it row$r text" } },
        )
        for ((name, table) in shapes) {
            for (prefix in listOf("> ", "> > ", "- > ", "- ")) {
                val markdown = prefix + table.prependIndent(prefix.replace('-', ' ')).drop(prefix.length)
                for (page in exporter.exportBitmaps(markdown)) {
                    val ink = page.ink()
                    val right = page.width - PdfPage.NORMAL.marginPt
                    assertTrue("$name after '$prefix' ends at ${ink.right}, the text at $right", ink.right <= right)
                    // The last column's own border, not a cut one.
                    val border = (ink.top until ink.bottom).count { page.getPixel(ink.right - 1, it) != Color.WHITE }
                    assertTrue("$name after '$prefix': right border $border px", border > ink.height() / 2)
                }
            }
        }
    }

    @Test
    fun aCalloutThatEndsWithATableKeepsItsLowerEdge() {
        val quoted = table(2) { listOf("r$it", "value", "n") }.prependIndent("> ")
        // The same callout with text under the table: there the box has always ended in its own block.
        val pages = listOf("> [!NOTE]\n>\n$quoted", "> [!NOTE]\n>\n$quoted\n\nText.").map {
            exporter.exportBitmaps(it).single()
        }
        val (last, followed) = pages.map { page ->
            // Inside the box, right of the table: the tint's rows.
            val x = page.width - PdfPage.NORMAL.marginPt - 20
            (0 until NUMBER_ZONE_TOP).filter { page.getPixel(x, it) != Color.WHITE }
        }
        assertTrue("fixture: a box", last.size > 50)
        assertEquals("the box is as high at the end of the document", followed, last)
        val block = printed("> [!NOTE]\n>\n$quoted", rowsOf = { emptyList() }).blocks.last()
        val below = block.bottom - printed("> [!NOTE]\n>\n$quoted").rows.last().bottom
        assertTrue("the box goes on under the last row: $below", below >= CALLOUT_INNER)
    }

    @Test
    fun aDeeplyQuotedTableHasHalfThePageOnAWideScreenToo() {
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        try {
            metrics.widthPixels = 4000
            var tables = 0
            printed(table(1) { listOf("a", "b", "c") }.prependIndent("> ".repeat(60))) { root ->
                tables++
                assertTrue("${root.paddingStart} of ${root.width}", root.paddingStart <= root.width / 2 + 20)
                emptyList()
            }
            assertEquals("fixture: one table", 1, tables)
        } finally {
            metrics.widthPixels = width
        }
    }

    @Test
    fun aTableInAFootnoteHasTheTextColourOfTheExportAndRoomForItsWrappedCells() {
        val dark = PdfPalette.of(PdfColors.MATCH_APP_THEME, ThemeMode.DARK)
        val table = table(3) { listOf("r$it", "value", WORDS.repeat(2)) }.prependIndent("    ")
        val markdown = "Text[^n].\n\n[^n]: Note.\n\n$table"
        // A new exporter: a view that has drawn before has the colour already.
        val page = PdfExporter(context, warmedMarkwonRenderer(context), NullMermaidRenderer)
            .exportBitmaps(markdown, palette = dark).single()
        val pixels = IntArray(page.width * page.height)
        page.getPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
        val background = Color.luminance(dark.page.primaryBackground.toArgb())
        assertEquals("nothing darker than the page", 0, pixels.count { Color.luminance(it) < background * 0.8f })
        assertTrue("fixture: light text", pixels.count { Color.luminance(it) > 0.4f } > 100)

        var rows = 0
        printed(markdown) { root ->
            val view = root.findViewById<TextView>(R.id.footnote_body)
            (view?.text as? Spanned)?.let { text ->
                for (span in text.getSpans(0, text.length, TableRowSpan::class.java)) {
                    val line = view.layout.getLineForOffset(text.getSpanStart(span))
                    val height = view.layout.getLineBottom(line) - view.layout.getLineTop(line)
                    val cell = span.findLayoutForHorizontalOffset(2 * span.cellWidth())!!
                    assertTrue("a row is as high as its cells: $height for ${cell.height}", height >= cell.height)
                    rows++
                }
            }
            emptyList()
        }
        assertEquals("fixture: rows", 4, rows)
    }

    @Test
    fun inAQuoteTooTheHeaderStaysWithTheFirstRow() {
        val quoted = "> Text.\n>\n" + table(3) { listOf("r$it", "value", WORDS) }.prependIndent("> ")
        val pages = (10..FULL_PAGE).map { lines ->
            val printed = printed(filler(lines) + quoted)
            assertEquals("after $lines lines", printed.pageOf(printed.rows[0]), printed.pageOf(printed.rows[1]))
            // The rows below are free to go to the next page on their own.
            printed.pageOf(printed.rows[1]) to printed.pageOf(printed.rows[2])
        }
        assertEquals("fixture", setOf(0 to 0, 0 to 1, 1 to 1), pages.toSet())
    }

    @Test
    fun aTallRowInAQuoteIsCutBetweenItsLines() {
        val table = table(2, columns = 2) { if (it == 1) listOf("short", TALL) else listOf("after", "b") }
        val printed = printed("Text.\n\n" + table.prependIndent("> "))
        val row = printed.rows[1]
        assertEquals("starts on page 1", 0, printed.pageOf(row))
        val cuts = printed.cuts.filter { it > row.top && it < row.bottom }
        assertTrue("fixture: cut in its text: $cuts", cuts.size >= 2)
        for (cut in cuts) assertTrue("$cut", row.lines.none { it.first < cut && cut < it.second })
    }

    @Test
    fun aRowOfAnHtmlTableIsNotCut() {
        val rows = (1..45).joinToString("\n") { "<tr><td>r$it</td><td>${WORDS.repeat(1 + it % 3)}<br>more</td></tr>" }
        val table = "<table>\n<tr><th>Name</th><th>Note</th></tr>\n$rows\n</table>"
        for (markdown in listOf(table, table.prependIndent("> "))) {
            for (margins in PdfMargins.entries) {
                val printed = printed(markdown, margins, textRows(Regex("Name|r\\d+")))
                assertEquals("fixture: rows", 46, printed.rows.size)
                assertCutBetweenRows("html, $margins", printed, cuts = 2)
            }
        }
    }

    @Test
    fun anHtmlTableThatRunsOnInOneParagraphIsCutBetweenItsLines() {
        // Not laid out row by row, since it does not start with `<table`: a row ends in the middle of a line.
        val rows = (1..200).joinToString("") { "<tr><td>r$it</td><td>$WORDS</td></tr>" }
        val printed = printed("<div><table>$rows</table></div>")
        assertTrue("fixture: over several pages: ${printed.starts}", printed.starts.size > 3)
        val breaks = printed.blocks.single().breaks
        val lines = breaks.toList().zipWithNext { a, b -> b - a }.toSet()
        assertEquals("a cut after every line but the last: $lines", 1, lines.size)
        assertEquals("cut between lines", emptyList<Int>(), printed.starts.drop(1) - breaks.toSet())
    }

    @Test
    fun theCaptionAndHeaderOfAnHtmlTableStayWithItsFirstRow() {
        val table = "<table>\n<caption>Caption</caption>\n<tr><th>Name</th></tr>\n<tr><td>r1</td></tr>\n" +
            "<tr><td>r2</td></tr>\n</table>"
        val pages = (10..FULL_PAGE).map { lines ->
            val printed = printed(filler(lines) + table, rowsOf = textRows(Regex("Caption|Name|r\\d")))
            val (caption, header, first) = printed.rows.map { printed.pageOf(it) }
            assertEquals("after $lines lines", listOf(first, first), listOf(caption, header))
            first
        }
        assertEquals("fixture: stays for some fillers and moves for others", setOf(0, 1), pages.toSet())
    }

    @Test
    fun aHeaderThatLeavesNoRoomForAWholeRowStandsAlone() {
        // Together they are higher than a page, and the row on its own is not: the row is never cut.
        val header = PrintRow(0, 300, header = true, isFirst = true) { emptyList() }
        val row = PrintRow(300, 1200, header = false, isFirst = false) { emptyList() }
        assertEquals(listOf(0 to 300, 300 to 1200), listOf(header, row).uncut(1000, 1000))
        // A row that has to be cut anyway keeps its first line with the header.
        val tall = PrintRow(300, 2300, header = false, isFirst = false) { listOf(310 to 400, 400 to 2200) }
        assertTrue(0 to 400 in listOf(header, tall).uncut(1000, 1000))
        // Its first line is the first one that ends beside no other: a cut at 350 would go through the formula.
        val formula = PrintRow(300, 2300, header = false, isFirst = false) {
            listOf(310 to 350, 310 to 500, 500 to 2200)
        }
        assertTrue(0 to 500 in listOf(header, formula).uncut(1000, 1000))
    }

    /** Page starts of a block that is only [rows], cut as the export cuts it. */
    private fun List<PrintRow>.pages(pageHeight: Int): List<Int> {
        val spans = uncut(pageHeight, pageHeight)
        val breaks = map { it.bottom }.dropLast(1).filter { cut -> spans.none { it.first < cut && cut < it.second } }
        return pageStartsFor(listOf(PrintBlock(first().top, last().bottom, breaks.toIntArray())), pageHeight)
    }

    private fun rows(vararg heights: Pair<Int, Boolean>): List<PrintRow> {
        var top = 0
        return heights.mapIndexed { i, (height, header) ->
            PrintRow(top, top + height, header, isFirst = i == 0) { emptyList() }.also { top += height }
        }
    }

    @Test
    fun aCaptionAHeaderAndARowThatDoNotFitTogetherAreCutBetweenThem() {
        // Each two of them fit on a page, all three do not. The header goes with the row.
        assertEquals(listOf(0, 250), rows(250 to true, 300 to true, 550 to false).pages(1000))
        // All three fit.
        assertEquals(listOf(0, 900), rows(250 to true, 300 to true, 350 to false, 300 to false).pages(1000))
    }

    @Test
    fun aTableOfHeaderRowsOnlyIsCutBetweenThem() {
        val all = rows(*Array(30) { 100 to true })
        assertEquals(listOf(0, 1000, 2000), all.pages(1000))
        // And as a page of HTML.
        val html = (1..60).joinToString("\n") { "<tr><th>r$it</th><th>$WORDS</th></tr>" }
        val printed = printed("<table>\n$html\n</table>", rowsOf = textRows(Regex("r\\d+")))
        assertEquals("fixture: rows", 60, printed.rows.size)
        assertCutBetweenRows("header rows", printed)
    }

    @Test
    fun severalHeaderRowsStayWithTheFirstRowWhenTheyFit() {
        val table = "<table>\n<tr><th>Name</th></tr>\n<tr><th>Unit</th></tr>\n<tr><td>r1</td></tr>\n" +
            "<tr><td>r2</td></tr>\n</table>"
        val pages = (10..FULL_PAGE).map { lines ->
            val printed = printed(filler(lines) + table, rowsOf = textRows(Regex("Name|Unit|r\\d")))
            assertEquals("after $lines lines", 4, printed.rows.size)
            printed.rows.take(3).map { printed.pageOf(it) }.toSet().also {
                assertEquals("after $lines lines", 1, it.size)
            }.single()
        }
        assertEquals("the header went over the end of a page", setOf(0, 1), pages.toSet())
    }

    @Test
    fun twoTablesInOneQuoteDoNotHoldTheTextBetweenThemTogether() {
        val prose = (1..12).joinToString("") { "<p>Between $it.</p>\n" }
        val html = "<table><tr><th>Head</th></tr></table>\n$prose<table><tr><td>Body</td></tr></table>"
        for ((name, markdown) in mapOf("html" to html, "in a quote" to html.prependIndent("> "))) {
            val blocks = printed(filler(20) + markdown, rowsOf = { emptyList() }).blocks
            val block = blocks.last()
            assertTrue("$name: places to cut: ${block.breaks.toList()}", block.breaks.size >= 12)
        }
        // Nor are two tables with nothing between them one.
        val touching = "<table>\n<tr><th>Head</th></tr>\n</table>\n<table>\n<tr><td>Body</td></tr>\n</table>"
        // Nor are rows that stand in no table at all.
        val stray = "<tr><th>Head</th></tr>\n$prose<tr><td>Body</td></tr>"
        assertTrue("stray rows", printed(stray, rowsOf = { emptyList() }).blocks.last().breaks.size >= 12)
        assertTrue("a cut between them", printed(touching, rowsOf = { emptyList() }).blocks.last().breaks.isNotEmpty())
    }

    @Test
    fun theSpaceUnderAnHtmlTableDoesNotMoveItEither() {
        val table = "<table>\n<tr><th>Name</th></tr>\n<tr><td>r1</td></tr>\n</table>"
        val printed = printed("Text.\n\n$table", rowsOf = textRows(Regex("Name|r1")))
        assertEquals("the block ends with its last row", printed.rows.last().bottom, printed.blocks.last().bottom)
    }

    private fun filler(lines: Int) = (1..lines).joinToString("") { "Line $it.\n\n" }

    private fun table(rows: Int, align: String = "---", columns: Int = 3, cells: (Int) -> List<String>): String {
        fun line(cells: List<String>) = cells.joinToString(" | ", "| ", " |")
        val header = listOf(line(List(columns) { "Head$it" }), line(List(columns) { align }))
        return (header + (1..rows).map { line(cells(it)) }).joinToString("\n")
    }

    private companion object {
        const val WORDS = "some words that have to wrap in this cell because they are many and go on "
        val TALL = "tall words in a cell ".repeat(330).trim()

        /** How many one-line paragraphs fit on page 1. */
        const val FULL_PAGE = 30

        /** Above the page numbers, in points. */
        const val NUMBER_ZONE_TOP = 760

        /** The space inside a callout's box, at the tests' density of 1. */
        const val CALLOUT_INNER = 14

        /** The table layout's bottom padding, at the tests' density of 1. */
        const val SPACE = 8
    }
}
