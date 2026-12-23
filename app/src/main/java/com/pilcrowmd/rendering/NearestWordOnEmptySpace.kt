// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Layout
import android.text.Selection
import android.text.Spannable
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.text.style.URLSpan
import android.view.View
import android.widget.TextView
import java.text.BreakIterator
import java.util.Locale

/**
 * S8-A171: a long-press on a line's empty space (right of the text, a list's indent, a blank line) starts
 * the selection at the nearest word of the block.
 *
 * The platform already selects at such a press, but only what touches the nearest offset. At the end of a
 * line that is usually its full stop, and on a blank line an invisible line break. So this selects the word
 * first and answers "not handled": the platform then finds a selection in place, keeps it, and goes on as for
 * any long-press (vibration, handles, drag by words, menu). A press on the text itself is left to it whole.
 */
internal object NearestWordOnEmptySpace : View.OnLongClickListener {
    override fun onLongClick(view: View): Boolean {
        val textView = view as? TextView ?: return false
        val text = textView.text as? Spannable ?: return false
        // No finger down: TalkBack's long click, which has no place on the text. The platform's own answer.
        val (x, y) = textView.takeFingerDown() ?: return false
        val word = textView.takeIf { it.isTextSelectable }?.wordNearEmptySpace(text, x, y)
        if (word != null) {
            // An older selection goes first, which also closes its menu; the platform would otherwise
            // throw the new one away together with that menu.
            if (textView.hasSelection()) Selection.removeSelection(text)
            Selection.setSelection(text, word.first, word.last + 1)
        }
        return false
    }
}

/** The word to select for a press at ([x], [y]), in view coordinates; null leaves the press to the platform. */
private fun TextView.wordNearEmptySpace(text: Spanned, x: Float, y: Float): IntRange? {
    val layout = layout ?: return null
    val localY = (y - totalPaddingTop).coerceIn(
        0f,
        (height - totalPaddingTop - totalPaddingBottom - 1f).coerceAtLeast(0f),
    )
    val line = layout.getLineForVertical((localY + scrollY).toInt())
    val localX = x - totalPaddingLeft + scrollX
    if (!layout.isEmptySpace(line, localX)) return null
    val offset = getOffsetForPosition(x, y)
    // Inside a selection the platform drags the selected text, as before.
    if (hasSelection() && offset in selectionStart until selectionEnd) return null
    val word = nearestWord(text, offset, layout.getLineStart(line) until layout.getLineEnd(line), textLocale)
    // A press on a link selects all of it (the platform's rule), and so does one beside it.
    val link = word?.let { text.getSpans(it.first, it.last + 1, URLSpan::class.java).firstOrNull() }
    return if (link == null) word else text.getSpanStart(link) until text.getSpanEnd(link)
}

/** True when [x] is beside the text of [line]: past its end, or in the indent before it (a bullet included). */
private fun Layout.isEmptySpace(line: Int, x: Float): Boolean =
    // The line's own left edge leaves a list's indent out in left-to-right text; the paragraph's has it.
    x < maxOf(getLineLeft(line), getParagraphLeft(line).toFloat()) ||
        x > minOf(getLineRight(line), getParagraphRight(line).toFloat())

/**
 * The word of [text] nearest to [offset]: on the pressed [line] when that has one, else anywhere in the block.
 * A word is a run with a letter or digit in it, so punctuation is none, nor is text drawn as something else
 * (a formula, a picture). Of two equally near, the earlier. Null when the block has no word at all.
 */
internal fun nearestWord(text: Spanned, offset: Int, line: IntRange, locale: Locale): IntRange? {
    val words = words(text, locale)
    fun nearest(candidates: List<IntRange>) = candidates.minByOrNull { word ->
        maxOf(word.first - offset, offset - (word.last + 1), 0)
    }
    return nearest(words.filter { it.first <= line.last && it.last >= line.first }) ?: nearest(words)
}

private fun words(text: Spanned, locale: Locale): List<IntRange> {
    val breaks = BreakIterator.getWordInstance(locale)
    breaks.setText(text.toString())
    return generateSequence(breaks.first()) { breaks.next().takeIf { it != BreakIterator.DONE } }
        .zipWithNext { start, end -> start until end }
        .filter { word -> word.any { text[it].isLetterOrDigit() } }
        .filter { word -> text.getSpans(word.first, word.last + 1, ReplacementSpan::class.java).isEmpty() }
        .toList()
}
