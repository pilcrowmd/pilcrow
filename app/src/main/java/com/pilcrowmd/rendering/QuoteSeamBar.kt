// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.TextView
import com.pilcrowmd.domain.markdown.TableLevel
import com.pilcrowmd.domain.markdown.TablePlace
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.core.spans.BlockQuoteSpan

/**
 * Draws a block quote's bar through the padding at a seam of a cut quote (S8-A107). The bar is a
 * leading-margin span, painted only inside the lines of its block, so the padding that makes two
 * pieces meet at the line pitch (or keeps the blank line of a paragraph break) would leave a notch
 * in it. This fills [top] px at the top and [bottom] px at the bottom of the view with the same bars, each
 * of [topBars] and [bottomBars] px from the left, in the theme's own quote colour and width.
 */
internal class QuoteSeamBar(
    theme: MarkwonTheme,
    private val view: TextView,
    private val top: Int,
    private val topBars: List<Int>,
    private val bottom: Int,
    private val bottomBars: List<Int>,
) : BarDrawable() {
    private val bar = QuoteBar(theme)

    override fun draw(canvas: Canvas) {
        // The view sets its paint's colour in onDraw, after its background: read it from the view.
        val color = view.currentTextColor
        if (top > 0) topBars.forEach { bar.draw(canvas, view.paint, color, it, bounds.top, bounds.top + top) }
        if (bottom > 0) {
            bottomBars.forEach { bar.draw(canvas, view.paint, color, it, bounds.bottom - bottom, bounds.bottom) }
        }
    }
}

/**
 * How far from the left the bars of these quotes stand, each quote given as the number of blocks (items and
 * quotes) around it, in a view whose content starts at [start]. A callout is one of those blocks, but draws a
 * box and no bar ([CalloutStyle]), and [start] is inside that box.
 */
internal fun List<Int>.quoteBarsFrom(start: Int, theme: MarkwonTheme, inCallout: Boolean): List<Int> {
    val around = if (inCallout) 1 else 0
    return filter { it >= around }.map { start + (it - around) * theme.blockMargin }
}

/** Draws [drawable] over the background this view has, a callout's box, and leaves the padding as it is. */
internal fun View.setBackgroundOver(drawable: Drawable) {
    val (start, top) = paddingStart to paddingTop
    val (end, bottom) = paddingEnd to paddingBottom
    background = background?.let { LayerDrawable(arrayOf(it, drawable)) } ?: drawable
    setPaddingRelative(start, top, end, bottom)
}

/**
 * S8-A208: the bars of the quotes a table was lifted out of ([TablePlace]), beside the table. A quote that goes
 * on above or below the table has its bar run to that edge of the view, where the next block takes it up; one
 * that starts or ends with the table has it stop at the table.
 */
internal class NestedTableBars(
    theme: MarkwonTheme,
    private val view: View,
    private val levels: List<Pair<Int, TableLevel>>,
    private val textColor: Int,
) : BarDrawable() {
    private val bar = QuoteBar(theme)
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        for ((left, level) in levels) {
            val top = bounds.top + if (level.above) 0 else view.paddingTop
            val bottom = bounds.bottom - if (level.below) 0 else view.paddingBottom
            bar.draw(canvas, paint, textColor, left, top, bottom)
        }
    }
}

/** A drawable that is only drawn: its colours come from what it stands beside. */
internal abstract class BarDrawable : Drawable() {
    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Required override of Drawable; the bars are opaque")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Draws a stretch of a quote's bar as the lines of a quote draw it: the library's own span paints it. */
internal class QuoteBar(theme: MarkwonTheme) {
    private val span = BlockQuoteSpan(theme)
    private val paint = Paint()

    /** The bar [left] px from the left, from [top] to [bottom], for a text drawn with [textPaint] in [textColor]. */
    @Suppress("LongParameterList") // where the bar goes, and the text whose colour it is made from
    fun draw(canvas: Canvas, textPaint: Paint, textColor: Int, left: Int, top: Int, bottom: Int) {
        paint.set(textPaint)
        paint.color = textColor
        span.drawLeadingMargin(canvas, paint, left, 1, top, top, bottom, "", 0, 0, true, null)
    }
}
