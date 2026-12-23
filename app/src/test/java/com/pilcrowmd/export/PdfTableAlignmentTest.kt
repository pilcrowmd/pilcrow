// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * S8-A178 item 2: a table column prints with the alignment the note gives it. A centred column used to
 * print at the left, because the pass that centres pictures set every other centred text back. Read from
 * where each line of the laid-out cell starts and ends, not from a flag.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class PdfTableAlignmentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon = warmedMarkwonRenderer(context).printMarkwon

    // With its picture pass, as the exporter builds it: that pass is what set the centred cells back.
    private val builder = PdfContentLayoutBuilder(context, ReaderWords.ENGLISH, pictures = PdfImageSource(context))

    private fun row(cells: List<String>) = cells.joinToString(" | ", "| ", " |")

    /** The cells of the one table in [markdown], header row first, as the PDF lays them out. */
    private fun cells(markdown: String): List<List<TextView>> {
        val node = parseTopLevelBlocks(markwon, markdown).single()
        val block = builder.inflateMeasuredBlock(markwon, node, LayoutInflater.from(context), PAGE_WIDTH_PX, 1f)
        val table = block.findViewById<LinearLayout>(R.id.table_layout)
        return (0 until table.childCount).map { r ->
            val cells = table.getChildAt(r) as ViewGroup
            (0 until cells.childCount).map { cells.getChildAt(it) as TextView }
        }
    }

    /** Where every line of the cell sits in the room it has: "left", "centre" or "right". */
    private fun TextView.side(): String {
        val room = width - totalPaddingLeft - totalPaddingRight
        val sides = (0 until lineCount).map { line ->
            val before = layout.getLineLeft(line)
            val after = room - layout.getLineRight(line)
            when {
                before + after < MIN_SLACK_PX -> "full"
                abs(before - after) <= 2f -> "centre"
                before < after -> "left"
                else -> "right"
            }
        }.toSet() - "full"
        assertEquals("one side for every line of \"$text\"", 1, sides.size)
        return sides.single()
    }

    @Test
    fun `each column of a table that fits prints with its own alignment, header and body`() {
        val cells = cells(
            listOf(
                row(listOf("A left header", "A centred header", "A right header", "A plain header")),
                row(listOf(":--", ":-:", "--:", "---")),
                row(listOf("x", "x", "x", "x")),
                row(listOf("left", "centred", "right", "plain").map { "a longer $it body" }),
            ).joinToString("\n"),
        )
        assertEquals(listOf("left", "centre", "right", "left"), cells[1].map { it.side() })
        // The header is narrower than the longer body row, so it has room to show its side too.
        assertEquals(listOf("left", "centre", "right", "left"), cells[0].map { it.side() })
    }

    @Test
    fun `a wide table fitted to the page keeps its centred columns, wrapped lines included`() {
        val columns = 9
        val cells = cells(
            listOf(
                row(List(columns) { "Column $it" }),
                row(List(columns) { if (it % 2 == 0) ":-:" else "--:" }),
                row(List(columns) { "some text of unequal words that has to wrap" }),
                row(List(columns) { "x" }),
            ).joinToString("\n"),
        )
        assertTrue("precondition: the table is wide enough to wrap", cells[1][0].lineCount > 1)
        val expected = List(columns) { if (it % 2 == 0) "centre" else "right" }
        assertEquals(expected, cells[1].map { it.side() })
        assertEquals(expected, cells[2].map { it.side() })
    }

    private companion object {
        const val PAGE_WIDTH_PX = 1000

        /** Less free room than this in a line says nothing about its side. */
        const val MIN_SLACK_PX = 8f
    }
}
