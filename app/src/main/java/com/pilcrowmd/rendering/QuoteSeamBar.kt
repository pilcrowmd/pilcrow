// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.Layout
import android.widget.TextView
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.core.spans.BlockQuoteSpan

/**
 * Draws a block quote's bar through the padding at a seam of a cut quote (S8-A107). The bar is a
 * leading-margin span, painted only inside the lines of its block, so the padding that makes two
 * pieces meet at the line pitch (or keeps the blank line of a paragraph break) would leave a notch
 * in it. This fills [top] px at the top and [bottom] px at the bottom of the view with the same bar,
 * [start] px from the left, in the theme's own quote colour and width.
 */
internal class QuoteSeamBar(
    theme: MarkwonTheme,
    private val view: TextView,
    private val start: Int,
    private val top: Int,
    private val bottom: Int,
) : Drawable() {
    // The library's own span paints the bar, so the colour and width are the ones the lines have.
    private val span = BlockQuoteSpan(theme)
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        val layout = view.layout ?: return
        if (top > 0) bar(canvas, layout, bounds.top, bounds.top + top)
        if (bottom > 0) bar(canvas, layout, bounds.bottom - bottom, bounds.bottom)
    }

    private fun bar(canvas: Canvas, layout: Layout, from: Int, to: Int) {
        // The span styles the paint it is given, as the lines give it theirs: the text view's own.
        paint.set(view.paint)
        // The view sets its paint's colour in onDraw, after its background: read it from the view.
        paint.color = view.currentTextColor
        span.drawLeadingMargin(canvas, paint, start, 1, from, from, to, "", 0, 0, true, layout)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Required override of Drawable; the bar is opaque")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
