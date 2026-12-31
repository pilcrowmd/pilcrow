// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import com.pilcrowmd.domain.model.PdfMargins

/**
 * Exports [markdown] onto bitmaps. PdfDocument has no native side here, so its pages are bitmaps of the page's size
 * in points, which is also what a real page canvas reports as its width: a code frame used to end there (S8-A184).
 */
internal fun PdfExporter.exportBitmaps(
    markdown: String,
    margins: PdfMargins = PdfMargins.NORMAL,
    palette: PdfPalette = PdfPalette.PRINT,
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
    paginateAndRenderStreaming(markdown, palette = palette, pdfDocument = document, pdfPage = PdfPage.of(margins))
    return pages
}
