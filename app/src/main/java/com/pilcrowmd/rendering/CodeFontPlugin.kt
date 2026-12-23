// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import com.pilcrowmd.ui.theme.codeFontFeatures
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.core.spans.CodeBlockSpan
import io.noties.markwon.core.spans.CodeSpan
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.IndentedCodeBlock

/**
 * pilcrow#52: code in [typeface], the font set's code font, as the editor draws it. Markwon's own code spans
 * put the system monospace on the paint, over whatever typeface the TextView has.
 *
 * GitHub #53: [ligatures] off also sets the paint's font features to none, so `->` is drawn as typed. On sets
 * nothing, as before.
 *
 * Not `MarkwonTheme.codeTypeface`: once that is set, Markwon no longer draws code at 87 % of the text around
 * it. HTML `<code>` and `<kbd>` follow, because they take their span from the [Code] factory. Registered
 * after CorePlugin, whose three factories it replaces.
 *
 * S8-A184: [layoutWidthFrame] is the PDF's: see [CodeBlockFontSpan].
 */
internal class CodeFontPlugin(
    private val typeface: Typeface,
    private val ligatures: Boolean = true,
    private val layoutWidthFrame: Boolean = false,
) : AbstractMarkwonPlugin() {
    override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
        val features = codeFontFeatures(ligatures)
        builder
            .setFactory(Code::class.java) { configuration, _ ->
                InlineCodeFontSpan(configuration.theme(), typeface, features)
            }
            .setFactory(FencedCodeBlock::class.java) { configuration, _ ->
                CodeBlockFontSpan(configuration.theme(), typeface, features, layoutWidthFrame)
            }
            .setFactory(IndentedCodeBlock::class.java) { configuration, _ ->
                CodeBlockFontSpan(configuration.theme(), typeface, features, layoutWidthFrame)
            }
    }
}

// [features] is null with ligatures on, and then the paint is left as it was.
private class InlineCodeFontSpan(theme: MarkwonTheme, private val face: Typeface, private val features: String?) :
    CodeSpan(theme) {
    override fun updateMeasureState(paint: TextPaint) {
        super.updateMeasureState(paint)
        paint.typeface = face
        if (features != null) paint.fontFeatureSettings = features
    }

    override fun updateDrawState(paint: TextPaint) {
        super.updateDrawState(paint)
        paint.typeface = face
        if (features != null) paint.fontFeatureSettings = features
    }
}

/**
 * S8-A184: Markwon ends the frame behind the code at the canvas width. On screen that is the text view's own
 * width. The PDF's page canvas is 595 units wide however wide the text is laid out, so the frame stopped part
 * of the way across the code (the heading rule's fault, M-191). With [layoutWidthFrame] it ends at the
 * layout's width, the text's width on any canvas. Each line then paints the frame down to the block's end, not
 * only behind itself: side by side, the scaled lines' rectangles left a light hairline between them.
 */
private class CodeBlockFontSpan(
    private val theme: MarkwonTheme,
    private val face: Typeface,
    private val features: String?,
    private val layoutWidthFrame: Boolean,
) : CodeBlockSpan(theme) {
    private val framePaint = Paint()

    override fun drawLeadingMargin(
        c: Canvas,
        p: Paint,
        x: Int,
        dir: Int,
        top: Int,
        baseline: Int,
        bottom: Int,
        text: CharSequence,
        start: Int,
        end: Int,
        first: Boolean,
        layout: Layout,
    ) {
        if (!layoutWidthFrame) {
            super.drawLeadingMargin(c, p, x, dir, top, baseline, bottom, text, start, end, first, layout)
            return
        }
        framePaint.color = theme.getCodeBlockBackgroundColor(p)
        val left = if (dir > 0) x else 0
        val right = if (dir > 0) layout.width else x
        val lastLine = layout.getLineForOffset((text as Spanned).getSpanEnd(this))
        val blockBottom = layout.getLineBottom(lastLine)
        c.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), blockBottom.toFloat(), framePaint)
    }

    override fun updateMeasureState(paint: TextPaint) {
        super.updateMeasureState(paint)
        paint.typeface = face
        if (features != null) paint.fontFeatureSettings = features
    }

    override fun updateDrawState(paint: TextPaint) {
        super.updateDrawState(paint)
        paint.typeface = face
        if (features != null) paint.fontFeatureSettings = features
    }
}
