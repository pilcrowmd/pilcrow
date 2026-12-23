// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.pilcrowmd.R
import io.noties.markwon.core.spans.CodeBlockSpan

/**
 * S8-A184, PDF only: code that is drawn as part of a longer text (in a quote, a callout or a note, first in its
 * list item, or indented instead of fenced) wraps short of its frame's right edge by the padding the frame has
 * on the left. A span cannot narrow the lines from the right, so a line break is put in where each line has to
 * wrap; only the printed copy of the text gets it. [root] must be laid out. True when a text changed, so
 * [root] needs a new layout.
 */
internal fun wrapCodeInFrames(root: View): Boolean = when {
    // The code block's own view: its padding does this.
    root.id == R.id.code_text -> false
    root is TextView -> wrapCodeInFrames(root)
    root is ViewGroup -> (0 until root.childCount).count { wrapCodeInFrames(root.getChildAt(it)) } > 0
    else -> false
}

private fun wrapCodeInFrames(view: TextView): Boolean {
    val text = view.text as? Spanned ?: return false
    val layout = view.layout ?: return false
    val breaks = text.getSpans(0, text.length, CodeBlockSpan::class.java).flatMap { span ->
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        val width = layout.width - span.getLeadingMargin(true)
        val lines = layout.getLineForOffset(start)..layout.getLineForOffset(end)
        if (width <= 0 || lines.none { layout.getLineRight(it) > width }) return@flatMap emptyList()
        val narrower = StaticLayout.Builder.obtain(text, start, end, view.paint, width).build()
        (0 until narrower.lineCount - 1).map(narrower::getLineEnd).filter { text[it - 1] != '\n' }
    }
    if (breaks.isEmpty()) return false
    val wrapped = SpannableStringBuilder(text)
    breaks.sortedDescending().forEach { wrapped.insert(it, "\n") }
    view.text = wrapped
    return true
}
