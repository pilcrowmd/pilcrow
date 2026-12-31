// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.scilab.forge.jlatexmath.TeXIcon
import ru.noties.jlatexmath.JLatexMathDrawable

/** A formula's picture, [width] by [height] px, of which [depth] px are below its baseline. */
internal data class FormulaSize(val width: Int, val height: Int, val depth: Int) {

    /** As Markwon narrows a formula wider than the text column, [column] px; 0 when that is not known yet. */
    fun within(column: Int): FormulaSize {
        if (column !in 1 until width) return this
        val narrowed = (column / (width / height.toFloat()) + HALF_PX).toInt()
        return FormulaSize(column, narrowed, (depth * narrowed / height.toFloat() + HALF_PX).toInt())
    }

    private companion object {
        const val HALF_PX = 0.5f
    }
}

/**
 * S8-A201: the formulas the reader has seen or measured, so a block keeps a formula's height while it is drawn
 * again, as [PictureSizes] does for pictures. Sizes only. A formula grows with the text, so what is known at one
 * text size gives the height at every other; should it be a little off, the drawing that follows puts it right.
 */
internal class FormulaSizes {
    /** The [size] at [textSizePx], and the formula's box without the library's margin, in px at that text size. */
    private class Known(val size: FormulaSize, val textSizePx: Float, drawn: TeXIcon) {
        private val width = drawn.trueIconWidth
        private val depth = drawn.trueIconDepth
        private val ascent = drawn.trueIconHeight - depth

        fun at(newTextSizePx: Float): FormulaSize {
            if (newTextSizePx == textSizePx) return size
            // The library's own sums (TeXIcon.getIconHeight and the others).
            val factor = newTextSizePx / textSizePx
            val margin = (MARGIN * newTextSizePx).toInt()
            val below = (depth * factor + ROUND_UP).toInt() + margin
            val above = (ascent * factor + ROUND_UP).toInt() + margin
            return FormulaSize((width * factor + ROUND_UP).toInt() + 2 * margin, above + below, below)
        }

        private companion object {
            const val MARGIN = 0.18f
            const val ROUND_UP = 0.99f
        }
    }

    private val known = LruCache<String, Known>(MAX_KNOWN)

    fun of(latex: String, textSizePx: Float): FormulaSize? = known[latex]?.at(textSizePx)

    fun learn(latex: String, textSizePx: Float, drawn: JLatexMathDrawable) {
        if (!isKept(latex) || drawn.intrinsicHeight <= 0) return
        val size = FormulaSize(drawn.intrinsicWidth, drawn.intrinsicHeight, drawn.icon().iconDepth)
        known.put(latex, Known(size, textSizePx, drawn.icon()))
    }

    private fun isKept(latex: String) = latex.length <= LONGEST_KEPT

    fun forget(latex: String) {
        known.remove(latex)
    }

    /**
     * Measures a note's [formulas] (as written in it) before the reader comes to them, one after another, off
     * the main thread. Measuring one is building it, and building runs its `\newcommand`s, which count for the
     * whole app: a note that defines any is left alone, so they still take effect in reading order. Ends when
     * it is cancelled.
     */
    suspend fun measure(formulas: List<String>, textSizePx: Float) = withContext(Dispatchers.Default) {
        if (!MathSourceFallbackPlugin.libraryReady() || formulas.any(DEFINITION::containsMatchIn)) return@withContext
        for (written in formulas.take(MAX_KNOWN)) {
            ensureActive()
            val latex = drawnLatex(written)
            if (isKept(latex) && known[latex] == null) build(latex, textSizePx)?.let { learn(latex, textSizePx, it) }
        }
    }

    /**
     * Null when the library cannot draw it: the reader finds that out for itself and shows the source. Catches
     * all the library's own loader does, no memory included (Safeguard 3); nothing in here suspends.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun build(latex: String, textSizePx: Float): JLatexMathDrawable? = try {
        MathLibraryLock.use { JLatexMathDrawable.builder(latex).textSize(textSizePx).build() }
    } catch (e: Throwable) {
        Log.w("JLatexMath", mathRejectedLog(latex, e))
        null
    }

    private companion object {
        const val MAX_KNOWN = 2000
        const val LONGEST_KEPT = 2048
        val DEFINITION = Regex("""\\(re)?new(command|environment)\b|\\def\b|\\DeclareMath(Operator|Sizes)\b""")
    }
}

/** [FormulaSizes] at the text size of one Markwon instance, for the spans it makes. */
internal class FormulaRoom(private val sizes: FormulaSizes, private val textSizePx: Float) {

    /** The room to keep for [latex] in a text column of [column] px (0: not known yet), or null if never seen. */
    fun of(latex: String, column: Int): FormulaSize? = sizes.of(latex, textSizePx)?.within(column)

    fun learn(latex: String, drawn: JLatexMathDrawable) = sizes.learn(latex, textSizePx, drawn)
}
