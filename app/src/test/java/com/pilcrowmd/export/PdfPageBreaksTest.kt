// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #43: a page break no longer moves a whole long block to the next page, leaving the page above
 * mostly blank. Blocks are cut between their lines; a heading moves only with the first lines after it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfPageBreaksTest {
    private lateinit var context: Context
    private lateinit var renderer: MarkwonRenderer
    private lateinit var exporter: PdfExporter

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        renderer = warmedMarkwonRenderer(context)
        exporter = PdfExporter(context, renderer, NullMermaidRenderer)
    }

    @Test
    fun aLongListUnderAHeadingStartsOnTheHeadingsPage() {
        // The reporter's shape: a heading part way down a page, then one list longer than the rest of
        // that page. Before the fix the list moved whole and the page ended after the heading.
        val (blocks, pageHeight) = measure(fixture())
        val heading = blocks.indexOfLast { it.keepWithNext }
        val list = blocks[heading + 1]
        assertTrue("fixture: the heading is in the top half of page 1", blocks[heading].bottom < pageHeight / 2)
        assertTrue("fixture: the list does not fit under it", list.bottom > pageHeight)

        val starts = pageStartsFor(blocks, pageHeight)

        assertTrue(
            "page 2 starts inside the list, not at its top: $starts",
            starts[1] in list.top + 1 until list.bottom,
        )
        assertTrue("page 2 starts between two lines: ${starts[1]}", starts[1] in list.breaks)
        assertNoMostlyBlankPage(starts, blocks.last().bottom, pageHeight)
    }

    @Test
    fun theFixtureDocumentLeavesNoPageMostlyBlank() {
        // Headings at varied page positions over a long paragraph, a table, a code block and a list.
        val (blocks, pageHeight) = measure(fixture(sections = 6))
        val starts = pageStartsFor(blocks, pageHeight)
        assertTrue("fixture spans several pages: $starts", starts.size >= 3)
        assertNoMostlyBlankPage(starts, blocks.last().bottom, pageHeight)
    }

    @Test
    fun aBlockIsCutAtItsLastLineThatFits() {
        val blocks = listOf(PrintBlock(0, 500), PrintBlock(500, 1800, breaks = everyThirty(530, 1800)))
        assertEquals(listOf(0, 980), pageStartsFor(blocks, 1000))
    }

    @Test
    fun aHeadingMovesWithTheFirstLinesWhenNoneFitUnderIt() {
        val blocks = listOf(
            PrintBlock(0, 920),
            PrintBlock(930, 980, keepWithNext = true),
            PrintBlock(990, 1500, breaks = everyThirty(1020, 1500)),
        )
        assertEquals("the heading starts page 2", listOf(0, 930), pageStartsFor(blocks, 1000))
    }

    @Test
    fun aHeadingStaysWhenTheFirstLinesFitUnderIt() {
        val blocks = listOf(
            PrintBlock(0, 400, breaks = intArrayOf(100, 200, 300)),
            PrintBlock(410, 460, keepWithNext = true),
            PrintBlock(470, 1500, breaks = everyThirty(500, 1500)),
        )
        assertEquals("page 1 is filled to its last line", listOf(0, 980), pageStartsFor(blocks, 1000))
    }

    @Test
    fun aBlockThatCannotBeCutStillMovesWholeWithItsHeading() {
        // A picture has no break: it moves, and the heading above it goes with it.
        val blocks = listOf(PrintBlock(0, 300), PrintBlock(300, 350, keepWithNext = true), PrintBlock(350, 1200))
        assertEquals(listOf(0, 300), pageStartsFor(blocks, 1000))
    }

    @Test
    fun headingsStayRatherThanTakeAPageAloneWhenTheBlockBelowCannotJoinThem() {
        // A diagram too tall to share a page with its heading: the heading stays on page 1, the
        // diagram starts page 2, and no page holds only the heading.
        val one = listOf(PrintBlock(0, 300), PrintBlock(300, 350, keepWithNext = true), PrintBlock(350, 1320))
        assertEquals(listOf(0, 350), pageStartsFor(one, 1000))
        // Two stacked headings over a diagram taller than a page: no page of headings alone either.
        val two = listOf(
            PrintBlock(0, 800),
            PrintBlock(810, 860, keepWithNext = true),
            PrintBlock(870, 920, keepWithNext = true),
            PrintBlock(930, 2030),
        )
        assertEquals(listOf(0, 930, 1930), pageStartsFor(two, 1000))
    }

    @Test
    fun aHeadingThatWrapsIsNeverCut() {
        // A heading long enough to wrap onto several lines is one block with no break points.
        val title = "A heading long enough to wrap onto more than one line on the printed page ".repeat(3)
        val heading = measure("## $title\n\nBody.").first.first()
        val oneLine = measure("## Short\n\nBody.").first.first()
        assertTrue("fixture: the heading wraps", heading.bottom - heading.top > 2 * (oneLine.bottom - oneLine.top))
        assertEquals("no break points", 0, heading.breaks.size)
    }

    @Test
    fun noBreakInsideALineOrBesideATallerCell() {
        // A row: four lines of small text beside a box as tall as about two of them. Only the line
        // bottoms below the box are clean cuts; one above it would cut through the box. The last
        // line's bottom is never a cut: only the block's bottom padding would follow it.
        val text = TextView(context).apply {
            text = "one\ntwo\nthree\nfour"
            textSize = 12f
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        row.addView(text, LinearLayout.LayoutParams(wrap, wrap))
        layOut(row, 400)
        val lineBottoms = (0 until text.layout.lineCount).map {
            text.top + text.totalPaddingTop + text.layout.getLineBottom(it)
        }
        val alone = lineBreaksOf(row, PAGE_HEIGHT).toList()
        assertEquals("text alone: every line bottom but the last", lineBottoms.dropLast(1), alone)

        val box = View(context)
        row.addView(box, LinearLayout.LayoutParams(50, lineBottoms[1] + 1))
        layOut(row, 400)
        assertEquals("not beside the box", listOf(lineBottoms[2]), lineBreaksOf(row, PAGE_HEIGHT).toList())
    }

    @Test
    fun aTallCodeBlockIsNotCutNextToItsBlankFirstAndLastLine() {
        // S8-A184: Markwon pads code with a blank line above and below, inside the frame. A cut beside one
        // would leave a strip of empty frame on a page, so only the cuts between two code lines are left.
        val code = (1..CODE_LINES).joinToString("\n") { "line $it" }
        val (blocks, pageHeight) = measure("```\n$code\n```")
        val block = blocks.single()
        assertTrue("fixture: taller than a page", block.bottom - block.top > pageHeight)
        assertEquals("one cut between each two code lines", CODE_LINES - 1, block.breaks.size)
        val line = block.breaks[1] - block.breaks[0]
        assertTrue("page 1 can end after line 1, not before it", block.breaks.first() - block.top >= 2 * line)
        assertTrue("the last cut leaves the last line and its padding", block.bottom - block.breaks.last() >= 2 * line)
    }

    @Test
    fun breaksAreMeasuredFromTheBlocksTopThroughNestedViews() {
        // An invisible view first (its lines are not printed, so are no cuts), then the text inside a
        // nested layout with a margin and padding, then a picture-like box, so every line bottom of the
        // text is a cut. Each offset on the way down must be counted.
        val hidden = TextView(context).apply {
            text = "a\nb\nc\nd\ne"
            visibility = View.INVISIBLE
        }
        val text = TextView(context).apply { text = "one\ntwo\nthree" }
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, INNER_PADDING, 0, 0)
            addView(text)
            addView(View(context), LinearLayout.LayoutParams(50, 20))
        }
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(hidden)
        root.addView(
            inner,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = INNER_MARGIN },
        )
        layOut(root, 400)
        val textTop = hidden.height + INNER_MARGIN + INNER_PADDING + text.totalPaddingTop
        val expected = (0 until text.layout.lineCount).map { textTop + text.layout.getLineBottom(it) }
        assertEquals(expected, lineBreaksOf(root, PAGE_HEIGHT).toList())
    }

    private fun layOut(view: View, width: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    /** The export's Pass 1 at its real page size: PdfDocument itself cannot run here. */
    private fun measure(markdown: String): Pair<List<PrintBlock>, Int> {
        val markwon = renderer.printMarkwonFor(1f, PdfPalette.PRINT.code)
        val nodes = topLevelBlocksForMode(markwon, markdown, RenderMode.MARKDOWN)
        val w = (exporter.ptToPx(PdfExporter.PAGE_CONTENT_WIDTH_PT.toFloat()) / PdfExporter.PRINT_SCALE).toInt()
        val h = (exporter.ptToPx(PdfExporter.PAGE_CONTENT_HEIGHT_PT.toFloat()) / PdfExporter.PRINT_SCALE).toInt()
        return exporter.layoutBuilder.measurePrintBlocks(markwon, nodes, w, 1f) to h
    }

    /** No page but the last is filled less than [MIN_FILL] of its height. */
    private fun assertNoMostlyBlankPage(starts: List<Int>, total: Int, pageHeight: Int) {
        exporter.computePageSpans(starts, total, pageHeight).dropLast(1).forEachIndexed { i, (_, used) ->
            assertTrue("page ${i + 1} filled $used of $pageHeight px: $starts", used >= pageHeight * MIN_FILL)
        }
    }

    private companion object {
        const val MIN_FILL = 0.8f
        const val PAGE_HEIGHT = 1000
        const val CODE_LINES = 80
        const val INNER_MARGIN = 37
        const val INNER_PADDING = 11

        /** Line bottoms every 30 px from [from] to [to]. */
        fun everyThirty(from: Int, to: Int) = (from..to step 30).toList().toIntArray()

        fun item(i: Int) = "- **Item $i** with a few words after it\n  - a nested point under item $i"

        /** A short intro, then [sections] headed sections of long blocks of different kinds. */
        fun fixture(sections: Int = 1): String = buildString {
            append("# Notes\n\nA short opening paragraph that takes a couple of lines on the page.\n\n")
            for (s in 1..sections) {
                append("## Section $s\n\n")
                when (s % 4) {
                    1 -> append((1..40).joinToString("\n") { item(it) })
                    2 -> append("Long paragraph $s. " + "Some words that wrap across many lines. ".repeat(120))
                    3 -> append("| Name | Value |\n|---|---|\n" + (1..60).joinToString("\n") { "| r$it | v$it |" })
                    else -> append("```\n" + (1..90).joinToString("\n") { "line $it of the code" } + "\n```")
                }
                append("\n\n")
            }
        }
    }
}
