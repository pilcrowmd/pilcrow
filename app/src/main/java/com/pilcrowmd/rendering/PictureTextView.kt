// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.app.Application
import android.content.Context
import android.text.Spanned
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import io.noties.markwon.ext.latex.FormulaSpan
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableScheduler
import io.noties.markwon.image.AsyncDrawableSpan

/**
 * S8-A200: the reader's text view. Markwon tells a picture or a formula (S8-A201) the width it has only when it
 * is drawn, a layout too late; this tells it before the text is laid out, so the first layout has its final height.
 * AppCompat's text view, as its inflater makes of the plain `TextView` tag this stands for in the layouts.
 */
class PictureTextView(context: Context, attrs: AttributeSet?) : AppCompatTextView(context, attrs) {

    init {
        // The PDF export inflates with the application's context, where the tag stays a plain TextView.
        if (context is Application) isEmojiCompatEnabled = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            val width = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
            (text as? Spanned)?.pictures()?.forEach { it.fitTo(width, textSize) }
            (text as? Spanned)?.formulas()?.forEach { it.fitTo(width, textSize) }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Markwon stops a view's loads when the list takes it off screen, and the list can bring it back without
     * binding it again: start them again. Loads that run are left alone: to Markwon a search highlight set after
     * the text makes it another text, and it would stop them and start over.
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val shown = text as? Spanned ?: return
        val waiting = shown.pictures() + shown.formulas().filterNot { it.hasResult() }
        if (waiting.any { !it.isAttached }) AsyncDrawableScheduler.schedule(this)
    }
}

/** The reader's pictures in this text; formulas are not among them. */
internal fun Spanned.pictures(): List<ReaderPicture> =
    getSpans(0, length, AsyncDrawableSpan::class.java).mapNotNull { it.drawable as? ReaderPicture }

/** The formulas in this text that keep their place (S8-A201): none in the PDF, nor in a table's cells. */
internal fun Spanned.formulas(): List<AsyncDrawable> =
    getSpans(0, length, FormulaSpan::class.java).filter { it.held.room != null }.map { it.held.formula }

/** The text column is [width] px wide: a formula is sized for it now, not when it is first drawn. */
internal fun AsyncDrawable.fitTo(width: Int, textSize: Float) {
    if (width > 0 && width != lastKnownCanvasWidth) initWithKnownDimensions(width, textSize)
}
