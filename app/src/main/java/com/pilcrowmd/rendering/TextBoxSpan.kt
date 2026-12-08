// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.Layout
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.UpdateAppearance
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min

/**
 * Marks a run of text to stand on a box of [backgroundColor], for `==marked==` and search hits (S8-A103).
 * The box itself is drawn by [TextBoxPainterSpan]. The stock `BackgroundColorSpan` fills the whole line
 * box, and the reader's lines carry extra leading, so colour showed under the text.
 */
internal class TextBoxSpan(val backgroundColor: Int) :
    CharacterStyle(),
    UpdateAppearance {

    /** The band [TextBoxPainterSpan] last measured for this run, and the paint it was measured for. */
    internal var bandTextSize = Float.NaN
    internal var bandTypeface: Typeface? = null
    internal var ascent = 0f
    internal var descent = 0f

    // An earlier span's line-box fill (an inline-code chip) is drawn in the glyph pass, over the box:
    // there the chip takes the colour, whole. Everywhere else the painter draws the box.
    override fun updateDrawState(tp: TextPaint) {
        if (tp.bgColor != 0) tp.bgColor = backgroundColor
    }
}

/**
 * Draws every [TextBoxSpan] of the text, from the font's ascent to its descent around the baseline, with
 * no padding: the box never reaches the extra leading, so nothing moves and no line gets taller.
 *
 * A leading-margin span of width 0, as [DiffLineBackgroundSpan] is: leading margins are drawn in the
 * text pass, under the glyphs, and are handed the Layout, which gives each run's exact horizontal
 * extent (bidi-safe).
 *
 * One painter per paragraph (a run of text between line breaks) that holds a mark, set from the
 * paragraph's start, by [cover]. Markwon's code-block fill and a diff line's tint are opaque leading
 * margins too, and a search hit in code shows only if its painter is drawn after them. Layout draws
 * a flat `SpannableString`'s margins in the order they were set, and a `SpannableStringBuilder`'s (the
 * reader's prose, M-322) by where they start: a painter set last, starting at the hit's own paragraph,
 * comes after a fill that starts at or before that paragraph in both.
 */
internal class TextBoxPainterSpan : LeadingMarginSpan {

    // Made on the first draw: a long code block full of hits has a painter on every line, few on screen.
    private val fill by lazy(LazyThreadSafetyMode.NONE) { Paint() }
    private val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
    private val work by lazy(LazyThreadSafetyMode.NONE) { TextPaint() }
    private val metrics by lazy(LazyThreadSafetyMode.NONE) { Paint.FontMetrics() }

    override fun getLeadingMargin(first: Boolean): Int = 0

    override fun drawLeadingMargin(
        canvas: Canvas,
        paint: Paint,
        x: Int,
        dir: Int,
        top: Int,
        baseline: Int,
        bottom: Int,
        text: CharSequence,
        start: Int,
        end: Int,
        first: Boolean,
        layout: Layout?,
    ) {
        val spanned = text as? Spanned ?: return
        if (layout == null) return
        // Span order: a later span, a search hit over a `==mark==`, paints on top.
        val marks = spanned.getSpans(start, end, TextBoxSpan::class.java)
        if (marks.isEmpty()) return
        val line = layout.getLineForOffset(start)
        val lineLeft = min(layout.getLineLeft(line), layout.getLineRight(line))
        val lineRight = max(layout.getLineLeft(line), layout.getLineRight(line))
        for (mark in marks) {
            val from = max(start, spanned.getSpanStart(mark))
            val to = min(end, spanned.getSpanEnd(mark))
            if (from >= to) continue
            // The selection path is exact in x but as tall as the line (font padding, a taller
            // neighbour, and the extra leading too before Android 9), and runs to the layout's edge
            // where the run reaches the line's end: the band and the clips cut it to size.
            layout.getSelectionPath(from, to, path)
            if (mark.bandTextSize != paint.textSize || mark.bandTypeface != paint.typeface) {
                measureBand(spanned, mark, paint)
            }
            fill.color = mark.backgroundColor
            val saved = canvas.save()
            canvas.clipRect(lineLeft, top.toFloat(), lineRight, bottom.toFloat())
            canvas.clipPath(path)
            canvas.drawRect(lineLeft, baseline + mark.ascent, lineRight, baseline + mark.descent, fill)
            canvas.restoreToCount(saved)
        }
    }

    /**
     * Gives [mark] the band of the tallest font in its run: a heading or inline code inside it is not
     * the body's size. A replacement (maths, a footnote marker, a picture) changes no font, so its run
     * counts as the text around it. Measured once per text size and typeface and kept on the mark: with
     * thousands of search hits, a span scan per hit per frame is too slow (M-322).
     */
    private fun measureBand(text: Spanned, mark: TextBoxSpan, base: Paint) {
        val end = text.getSpanEnd(mark)
        var up = Float.MAX_VALUE
        var down = -Float.MAX_VALUE
        var i = text.getSpanStart(mark)
        while (i < end) {
            val next = text.nextSpanTransition(i, end, MetricAffectingSpan::class.java)
            // The TextPaint overload also carries the extras a plain Paint copy drops.
            val textPaint = base as? TextPaint
            if (textPaint != null) work.set(textPaint) else work.set(base)
            text.getSpans(i, next, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(work) }
            work.getFontMetrics(metrics)
            up = min(up, metrics.ascent)
            down = max(down, metrics.descent)
            i = next
        }
        mark.ascent = up
        mark.descent = down
        mark.bandTextSize = base.textSize
        mark.bandTypeface = base.typeface
    }

    companion object {
        /**
         * Sets the painters [text]'s marks need, after every span it has now, in place of any it had.
         * Call it again after adding an opaque leading margin to a text that may hold marks.
         */
        fun cover(text: Spannable) {
            text.getSpans(0, text.length, TextBoxPainterSpan::class.java).forEach(text::removeSpan)
            val paragraphs = TreeMap<Int, Int>()
            for (mark in text.getSpans(0, text.length, TextBoxSpan::class.java)) {
                addParagraphs(text, text.getSpanStart(mark), text.getSpanEnd(mark), paragraphs)
            }
            for ((start, end) in paragraphs) {
                text.setSpan(TextBoxPainterSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        /** Adds to [into], as start to end, each paragraph of [text] that [start, end) touches. */
        fun addParagraphs(text: CharSequence, start: Int, end: Int, into: MutableMap<Int, Int>) {
            var from = TextUtils.lastIndexOf(text, '\n', start - 1) + 1
            while (from < end) {
                val lineBreak = TextUtils.indexOf(text, '\n', from)
                val to = if (lineBreak < 0) text.length else lineBreak + 1
                into[from] = to
                from = to
            }
        }
    }
}
