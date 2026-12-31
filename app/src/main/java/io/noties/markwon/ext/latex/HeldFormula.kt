// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package io.noties.markwon.ext.latex

import android.graphics.Canvas
import android.graphics.Paint
import com.pilcrowmd.rendering.FormulaRoom
import com.pilcrowmd.rendering.FormulaSize
import io.noties.markwon.utils.SpanUtils
import ru.noties.jlatexmath.JLatexMathDrawable

/** A formula's span, inline or block, that can keep the formula's place while it is not drawn yet (S8-A201). */
internal interface FormulaSpan {
    val held: HeldFormula
}

/** The place of [formula] in the text. Keeps none until it is given a [room]. */
internal class HeldFormula(val formula: JLatextAsyncDrawable) {
    var room: FormulaRoom? = null
    private var noted = false

    /** The place to keep, or null: the formula is drawn (its size is then noted), or was never seen. */
    fun size(): FormulaSize? {
        val room = room ?: return null
        if (!formula.hasResult()) return room.of(formula.destination, formula.lastKnownCanvasWidth)
        if (!noted) (formula.result as? JLatexMathDrawable)?.let { room.learn(formula.destination, it) }
        noted = true
        return null
    }

    /** In place of drawing the formula: the library tells it the text's width there. */
    fun drawNothing(canvas: Canvas, text: CharSequence?, paint: Paint) =
        formula.initWithKnownDimensions(SpanUtils.width(canvas, text ?: ""), paint.textSize)
}
