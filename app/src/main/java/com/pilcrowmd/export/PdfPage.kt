// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import com.pilcrowmd.domain.model.PdfMargins

/**
 * S8-A171 (#49): where text and page number sit on the A4 page for each [PdfMargins], in points. The text
 * box starts at the margin on the left, top and right; at the bottom [footerPt] more is kept free for the
 * page number.
 */
internal enum class PdfPage(val marginPt: Int, footerPt: Int, val pageNumberBaselinePt: Int) {
    NORMAL(
        marginPt = PdfExporter.MARGIN_PT,
        footerPt = 40,
        pageNumberBaselinePt =
        PdfExporter.A4_HEIGHT_PT - PdfExporter.MARGIN_PT + PdfExporter.PAGE_NUMBER_BASELINE_OFFSET_PT,
    ),

    // The number stands on the margin line, so it keeps the same distance from the paper's edge as the text
    // does (printers cannot reach the edge) and its 12 pt digits still clear the text above by about 11 pt.
    NARROW(marginPt = 23, footerPt = 20, pageNumberBaselinePt = PdfExporter.A4_HEIGHT_PT - 23),
    ;

    val contentWidthPt: Int = PdfExporter.A4_WIDTH_PT - 2 * marginPt
    val contentHeightPt: Int = PdfExporter.A4_HEIGHT_PT - 2 * marginPt - footerPt

    /** One page's text height in layout px, for a text box laid out [contentWidthPx] wide. */
    fun textHeightPx(contentWidthPx: Int): Int = contentWidthPx * contentHeightPt / contentWidthPt

    companion object {
        fun of(margins: PdfMargins): PdfPage = when (margins) {
            PdfMargins.NORMAL -> NORMAL
            PdfMargins.NARROW -> NARROW
        }
    }
}
