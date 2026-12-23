// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.PdfColors
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.toArgb
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * S8-A184: code blocks on the exporter's own pages. The frame starts at the block's indent and ends at the
 * right text margin with all code inside it, and a block that fits on a page is not cut.
 *
 * PdfDocument has no native side here, so its pages are bitmaps of the page's size in points, which is also
 * what a real page canvas reports as its width: the frame used to end there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfCodeBlocksTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val exporter = PdfExporter(context, warmedMarkwonRenderer(context), NullMermaidRenderer)

    private fun export(
        markdown: String,
        margins: PdfMargins = PdfMargins.NORMAL,
        palette: PdfPalette = PdfPalette.PRINT,
        exporter: PdfExporter = this.exporter,
    ): List<Bitmap> {
        val pages = mutableListOf<Bitmap>()
        val document = object : PdfDocument() {
            override fun startPage(pageInfo: PageInfo): Page {
                val bitmap = Bitmap.createBitmap(pageInfo.pageWidth, pageInfo.pageHeight, Bitmap.Config.ARGB_8888)
                pages += bitmap
                // Page's one constructor is private: (Canvas, PageInfo).
                val create = Page::class.java.getDeclaredConstructor(Canvas::class.java, PageInfo::class.java)
                create.isAccessible = true
                return create.newInstance(Canvas(bitmap), pageInfo)
            }

            override fun finishPage(page: Page) = Unit
        }
        exporter.paginateAndRenderStreaming(
            markdown,
            palette = palette,
            pdfDocument = document,
            pdfPage = PdfPage.of(margins),
        )
        return pages
    }

    /** The box round every pixel [matches] accepts between rows [top] and [bottom], or null when there is none. */
    private fun Bitmap.box(top: Int = 0, bottom: Int = height, matches: (Int) -> Boolean): Rect? {
        var box: Rect? = null
        for (y in top until bottom) {
            for (x in 0 until width) {
                if (!matches(getPixel(x, y))) continue
                box = (box ?: Rect(x, y, x + 1, y + 1)).also { it.union(x, y, x + 1, y + 1) }
            }
        }
        return box
    }

    private fun Bitmap.frame(palette: PdfPalette = PdfPalette.PRINT): Rect? {
        val background = palette.code.codeBlockBg.toArgb()
        return box { it == background }
    }

    /** The same colour but for rounding where two scaled rectangles meet. */
    private fun Int.isNear(other: Int): Boolean =
        listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { abs(it(this) - it(other)) <= 2 }

    /** The text column's left and right edge in points: a block's own side space inside the page margin. */
    private fun textColumn(margins: PdfMargins): Pair<Int, Int> {
        val scale = PdfExporter.POINTS_PER_INCH / context.resources.displayMetrics.densityDpi.toFloat()
        val inset = PdfPage.of(margins).marginPt + SIDE_DP * scale * PdfExporter.PRINT_SCALE
        return inset.toInt() to (PdfExporter.A4_WIDTH_PT - inset).toInt()
    }

    /** Every place a code block can stand, with one long line that has to wrap. */
    private val nestings = mapOf(
        "top level" to "```\n$LONG_CODE\n```",
        "indented" to "Text.\n\n    $LONG_CODE",
        "in a list" to "1. Item.\n\n   ```\n   $LONG_CODE\n   ```\n",
        "first in a list item" to "1. ```\n   $LONG_CODE\n   ```\n",
        "in a nested list" to "- a\n  - b\n\n    ```\n    $LONG_CODE\n    ```\n",
        "in a quote" to "> Text.\n>\n> ```\n> $LONG_CODE\n> ```\n",
        "in a quote in a list" to "- a\n\n  > ```\n  > $LONG_CODE\n  > ```\n",
        "in a callout" to "> [!NOTE]\n> ```\n> $LONG_CODE\n> ```\n",
    )

    @Test
    fun theFrameEndsAtTheRightTextMarginWithAllCodeInside() {
        val dark = PdfPalette.of(PdfColors.MATCH_APP_THEME, ThemeMode.DARK)
        for (margins in PdfMargins.entries) {
            for ((name, markdown) in nestings) {
                assertFrameHoldsTheCode(name, export(markdown, margins).single(), margins, PdfPalette.PRINT)
                assertFrameHoldsTheCode("$name, dark", export(markdown, margins, dark).single(), margins, dark)
            }
        }
    }

    private fun assertFrameHoldsTheCode(name: String, page: Bitmap, margins: PdfMargins, palette: PdfPalette) {
        val (left, right) = textColumn(margins)
        val label = "$name, $margins"
        val frame = checkNotNull(page.frame(palette)) { "$label: no frame" }
        // A callout's box has padding of its own on the right, and is itself drawn wider than the frame.
        val callout = name.startsWith("in a callout")
        val end = if (callout) right - CALLOUT_PADDING_PT else right
        assertTrue("$label: ends at $end: $frame", abs(frame.right - end) <= 2)
        assertTrue("$label: starts inside the text column ($left): $frame", frame.left >= left - 1)
        // Everything drawn on the frame's rows, but not the page or the frame, is code (or a quote's bar).
        val background = palette.code.codeBlockBg.toArgb()
        val pageColour = palette.page.primaryBackground.toArgb()
        val ink = page.box(frame.top + 3, frame.bottom - 3) { !it.isNear(background) && !it.isNear(pageColour) }!!
        assertTrue("$label: nothing outside the frame: $ink, $frame", callout || ink.right <= frame.right + 2)
        for (y in frame.top + 5 until frame.bottom - 5) {
            for (x in frame.right - CLEAR_PT until frame.right - 2) {
                val clear = page.getPixel(x, y).isNear(background)
                assertTrue("$label: clear of the right edge at $x,$y", clear)
            }
        }
    }

    @Test
    fun theFrameStartsAtItsIndent() {
        val top = export(nestings.getValue("top level")).single().frame()!!.left
        val list = export(nestings.getValue("in a list")).single().frame()!!.left
        val nested = export(nestings.getValue("in a nested list")).single().frame()!!.left
        assertTrue("top level at the text margin: $top", abs(top - textColumn(PdfMargins.NORMAL).first) <= 2)
        assertTrue("$top, $list, $nested", list > top + 5 && abs((nested - list) - (list - top)) <= 1)
    }

    @Test
    fun aReusedViewKeepsNoIndent() {
        val list = "1. Item.\n\n   ```\n   in the list\n   ```\n"
        val both = export("$list\n```\nat the top level\n```\n").single()
        val background = PdfPalette.PRINT.code.codeBlockBg.toArgb()
        val first = both.box { it == background }!!
        val alone = export("```\nat the top level\n```\n").single().frame()!!
        val firstInList = export(list).single().frame()!!
        assertTrue("fixture: the list's frame is narrower", firstInList.left > alone.left + 5)
        assertEquals("the second block starts at the text margin", alone.left, first.left)
        assertEquals("and ends where it does alone", alone.right, first.right)
        // The other way round, on the same exporter and on a new one.
        val fresh = PdfExporter(context, warmedMarkwonRenderer(context), NullMermaidRenderer)
        assertTrue(export(list).single().sameAs(export(list, exporter = fresh).single()))
    }

    @Test
    fun aBlockThatFitsOnAPageIsNeverCut() {
        val code = (1..8).joinToString("\n") { "line $it" }
        val shapes = mapOf(
            "top level" to "```\n$code\n```",
            "in a list" to "1. Item.\n\n   ```\n${code.prependIndent("   ")}\n   ```\n",
            "in a quote" to "> Text.\n>\n> ```\n${code.prependIndent("> ")}\n> ```\n",
            "indented" to "Text.\n\n${code.prependIndent("    ")}\n",
        )
        for ((name, shape) in shapes) {
            var moved = 0
            for (lines in FILLER_LINES) {
                val pages = export(filler(lines) + shape)
                val holding = pages.indices.filter { pages[it].frame() != null }
                assertEquals("$name after $lines lines: pages with the frame: $holding", 1, holding.size)
                if (holding.single() == 1) moved++
            }
            assertTrue("fixture: $name moves for some fillers and not for others: $moved", moved in 1 until 12)
        }
    }

    @Test
    fun aHeadingMovesWithTheBlockUnderIt() {
        val block = "## Heading\n\n```\n${(1..8).joinToString("\n") { "line $it" }}\n```"
        val onOnePage = export(block).single().inkRows()
        var moved = 0
        for (lines in FILLER_LINES) {
            val pages = export(filler(lines) + block)
            if (pages.size == 1 || pages[0].frame() != null) continue
            moved++
            assertEquals("after $lines lines the heading starts page 2", onOnePage, pages[1].inkRows())
        }
        assertTrue("fixture: the block moved", moved > 0)
    }

    @Test
    fun aBlockTallerThanAPageStartsWhereItIsAndIsCutBetweenLines() {
        val code = (1..120).joinToString("\n") { "line $it" }
        for (shape in listOf("```\n$code\n```", "1. Item.\n\n   ```\n${code.prependIndent("   ")}\n   ```\n")) {
            val pages = export(filler(10) + shape)
            assertTrue("fixture: several pages", pages.size >= 3)
            assertTrue("it starts on page 1", pages[0].frame()!!.height() > 300)
            for ((index, page) in pages.withIndex()) {
                val frame = page.frame()!!
                val ink = page.box(frame.top, frame.bottom) { Color.luminance(it) < 0.2f }
                assertTrue("page ${index + 1} shows code in its frame", ink != null && ink.height() > 8)
                // A cut through a line would leave glyphs on the frame's last row.
                val lastRow = page.box(frame.bottom - 2, frame.bottom) { Color.luminance(it) < 0.2f }
                assertEquals("page ${index + 1}: no glyph is cut", null, lastRow)
            }
        }
    }

    @Test
    fun aLongListWithCodeInItStillFillsItsPage() {
        // Issue #43 with a code block in the list: only the block moves, the items before it stay.
        val code = "\n  ```\n  a\n  b\n  c\n  ```"
        val items = (1..70).joinToString("\n") { "- Item $it" + if (it == 20) code else "" }
        val pages = export("## List\n\n$items")
        assertTrue("fixture: several pages", pages.size >= 2)
        for (page in pages.dropLast(1)) {
            val bottom = page.box(bottom = NUMBER_ZONE_TOP) { it != Color.WHITE }!!.bottom
            assertTrue("filled to $bottom", bottom > NUMBER_ZONE_TOP - CODE_BLOCK_PT)
        }
    }

    private fun Bitmap.inkRows(): Int = box(bottom = NUMBER_ZONE_TOP) { it != Color.WHITE }!!.height()

    private fun filler(lines: Int) = (1..lines).joinToString("") { "Line $it.\n\n" }

    private companion object {
        /** Every block's side space, in the layouts. */
        const val SIDE_DP = 20
        const val CALLOUT_PADDING_PT = 10

        /** Points next to the frame's right edge that must hold no code. */
        const val CLEAR_PT = 4
        const val NUMBER_ZONE_TOP = 760
        const val CODE_BLOCK_PT = 110

        /** One-line paragraphs before the block: from well inside page 1 to over its end. */
        val FILLER_LINES = 14..25

        // The long word has no place to break, so its lines run as far right as they are let.
        val LONG_CODE = "val value = compute(alpha, beta, gamma, delta) ".repeat(3) + "x".repeat(300)
    }
}
