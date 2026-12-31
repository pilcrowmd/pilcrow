// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package io.noties.markwon.ext.latex

import android.graphics.Canvas
import android.graphics.Paint
import io.noties.markwon.core.MarkwonTheme

/**
 * The library's block formula, which can keep its place while it is not drawn yet (S8-A201). In the library's
 * package for the same reason as [InlineMathBaselineSpan].
 */
internal class BlockMathSpan(theme: MarkwonTheme, plugin: JLatexAsyncDrawableSpan) :
    JLatexAsyncDrawableSpan(theme, plugin.drawable(), plugin.color()),
    FormulaSpan {

    override val held = HeldFormula(plugin.drawable())

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val size = held.size() ?: return super.getSize(paint, text, start, end, fm)
        if (fm != null) {
            fm.ascent = -size.height
            fm.descent = 0
            fm.top = fm.ascent
            fm.bottom = 0
        }
        return size.width
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        if (held.size() != null) {
            held.drawNothing(canvas, text, paint)
        } else {
            super.draw(canvas, text, start, end, x, top, y, bottom, paint)
        }
    }
}
