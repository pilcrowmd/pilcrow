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
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A171 (#49): the "PDF margins" setting on the exporter's own page drawing. PdfDocument has no native side
 * here, so its pages are bitmaps of the page's size in points; everything drawn on them is the export's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfMarginsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val exporter = PdfExporter(context, warmedMarkwonRenderer(context), NullMermaidRenderer)

    private fun export(
        markdown: String,
        margins: PdfMargins,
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

    /** The box round everything that is not white between rows [top] and [bottom], in points. */
    private fun Bitmap.ink(top: Int = 0, bottom: Int = height): Rect {
        val box = Rect(width, height, -1, -1)
        for (y in top until bottom) {
            for (x in 0 until width) {
                if (getPixel(x, y) != Color.WHITE) {
                    box.set(minOf(box.left, x), minOf(box.top, y), maxOf(box.right, x + 1), maxOf(box.bottom, y + 1))
                }
            }
        }
        return box
    }

    /** Enough full lines, in one paragraph, to run over a page. */
    private val longText = "word ".repeat(1500)

    @Test
    fun normalKeepsThePageItAlwaysHad() {
        val page = PdfPage.NORMAL
        assertEquals(PdfExporter.PAGE_CONTENT_WIDTH_PT, page.contentWidthPt)
        assertEquals(PdfExporter.PAGE_CONTENT_HEIGHT_PT, page.contentHeightPt)
        assertEquals(812, page.pageNumberBaselinePt)
    }

    @Test
    fun narrowHalvesTheSpaceOnAllFourSides() {
        val normal = export(longText, PdfMargins.NORMAL).first().ink(bottom = NUMBER_ZONE_TOP)
        val narrow = export(longText, PdfMargins.NARROW).first().ink(bottom = NARROW_NUMBER_ZONE_TOP)
        // The page margin moves from 45 pt to 23 pt; what a block adds inside it is the same on both.
        assertEquals("left", 22f, (normal.left - narrow.left).toFloat(), 1.5f)
        assertEquals("top", 22f, (normal.top - narrow.top).toFloat(), 1.5f)
        // The rule under a heading runs to the right edge of the text column.
        val normalRule = export("# A", PdfMargins.NORMAL).single().ink(bottom = NUMBER_ZONE_TOP)
        val narrowRule = export("# A", PdfMargins.NARROW).single().ink(bottom = NARROW_NUMBER_ZONE_TOP)
        assertEquals("right", 22f, (narrowRule.right - normalRule.right).toFloat(), 1.5f)
        // The bottom ends where the last line fits, so it moves by about that much.
        assertTrue("bottom: $normal, $narrow", narrow.bottom > normal.bottom + 20)
        assertTrue("inside the right margin: $narrow", narrow.right <= PdfExporter.A4_WIDTH_PT - 23)
    }

    @Test
    fun narrowPutsMoreOnAPage() {
        val note = "word ".repeat(6000) // some twelve pages, so a fifth more on each is whole pages
        val normal = export(note, PdfMargins.NORMAL).size
        val narrow = export(note, PdfMargins.NARROW).size
        assertTrue("$narrow pages narrow, $normal normal", narrow <= normal - 2)
    }

    @Test
    fun theNarrowPageNumberIsOnThePageAndClearOfTheText() {
        for (page in export(longText, PdfMargins.NARROW)) {
            val number = page.ink(top = NARROW_NUMBER_ZONE_TOP)
            assertTrue("a number is drawn", number.right > 0)
            assertTrue("inside the page: $number", number.bottom <= PdfExporter.A4_HEIGHT_PT - 20)
            val text = page.ink(bottom = NARROW_NUMBER_ZONE_TOP)
            assertTrue("clear of the text: $text, $number", number.top - text.bottom >= 8)
        }
    }

    @Test
    fun anEmptyDocumentKeepsItsNumberInBothMargins() {
        assertEquals(812, export("", PdfMargins.NORMAL).single().ink().bottom)
        assertEquals(819, export("", PdfMargins.NARROW).single().ink().bottom)
    }

    /** The exporter is one object for the app's life and reuses its views, so nothing of one export may stay. */
    @Test
    fun anExportLooksTheSameWhateverWasExportedBeforeIt() {
        val dark = PdfPalette.of(PdfColors.MATCH_APP_THEME, ThemeMode.DARK)
        val note = listOf(
            "---\ntitle: T\n---",
            "# Title",
            "Some [link](https://example.com) `code` text[^1].",
            "- item",
            "> quote",
            "> [!NOTE]\n> callout",
            "| A | B |\n|---|---|\n| one | two |",
            "```\nplain\n```",
            "```kotlin\nval x = 1\n```",
            "[^1]: The note.",
        ).joinToString("\n\n", postfix = "\n")
        fun fresh(margins: PdfMargins, palette: PdfPalette) =
            export(note, margins, palette, PdfExporter(context, warmedMarkwonRenderer(context), NullMermaidRenderer))
        val expected = mapOf(
            "light, normal" to fresh(PdfMargins.NORMAL, PdfPalette.PRINT),
            "dark, normal" to fresh(PdfMargins.NORMAL, dark),
            "dark, narrow" to fresh(PdfMargins.NARROW, dark),
        )
        val actual = mapOf(
            "light, normal" to export(note, PdfMargins.NORMAL),
            "dark, normal" to export(note, PdfMargins.NORMAL, dark),
            "dark, narrow" to export(note, PdfMargins.NARROW, dark),
        )
        for ((name, pages) in expected) {
            assertEquals("$name: pages", pages.size, actual.getValue(name).size)
            assertTrue("$name differs", pages.zip(actual.getValue(name)).all { (a, b) -> a.sameAs(b) })
        }
    }

    private companion object {
        const val NUMBER_ZONE_TOP = 760
        const val NARROW_NUMBER_ZONE_TOP = 805
    }
}
