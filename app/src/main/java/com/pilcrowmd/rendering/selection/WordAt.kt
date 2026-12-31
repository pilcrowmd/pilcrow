// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.text.Layout
import android.text.Spanned
import android.text.SpannedString
import android.text.style.ReplacementSpan
import android.text.style.URLSpan
import android.widget.TextView
import com.pilcrowmd.rendering.nearestWord
import java.text.BreakIterator

/**
 * The word to select when a finger is held at ([x], [y]) on the list, or null when the hold is not for text: a
 * code block, a table, a `<details>` header (which takes taps), the space between two blocks.
 */
internal fun ReaderSelectionLayer.wordToHold(x: Float, y: Float): SelectedText? {
    val (block, textView, at) = textUnder(x, y) ?: return null
    val text = textView.spannedText()
    val word = textView.wordHeld(text, at.x, at.y) ?: return null
    return SelectedText(TextPlace(block, word.first), TextPlace(block, word.last + 1))
}

/** A plain text block has no spans at all. */
private fun TextView.spannedText(): Spanned = text as? Spanned ?: SpannedString(text)

/** The word [place] is in, for a drag that takes whole words; just the place where there is no word. */
internal fun ReaderSelectionLayer.wordAround(place: TextPlace): SelectedText {
    val nothing = SelectedText(place, place)
    val textView = textOf(place.block)
    val text = textView?.spannedText()
    val layout = textView?.layout
    if (text == null || layout == null) return nothing
    val word = wordAt(text, layout, place.offset, textView) ?: return nothing
    return SelectedText(place.copy(offset = word.first), place.copy(offset = word.last + 1))
}

/**
 * On the text: the word there, a whole formula or picture, or a whole link, as Android selects. Beside the
 * text, or on a sign that is no word: the nearest word of the block (S8-A171).
 */
private fun TextView.wordHeld(text: Spanned, x: Float, y: Float): IntRange? {
    val layout = layout ?: return null
    val offset = getOffsetForPosition(x, y)
    val textX = x - totalPaddingLeft + scrollX
    val line = layout.getLineForVertical((y - totalPaddingTop + scrollY).toInt())
    val lineRange = layout.getLineStart(line) until layout.getLineEnd(line)
    // The offset is the gap nearest to the finger; the character under it is on one side of that gap.
    val before = (textX < layout.getPrimaryHorizontal(offset)) != layout.isRtlCharAt(offset)
    val character = (if (before) offset - 1 else offset).coerceIn(0, maxOf(0, text.length - 1))
    val onText = textX >= layout.getLineLeft(line) && textX <= layout.getLineRight(line)
    val word = (if (onText) wordOf(text, layout, character, this) else null)
        ?: nearestWord(text, offset, lineRange, textLocale) ?: return null
    val link = text.getSpans(word.first, word.last + 1, URLSpan::class.java).firstOrNull() ?: return word
    return text.getSpanStart(link) until text.getSpanEnd(link)
}

/** The word that [offset], a gap between two characters, touches: the one after it, else the one before it. */
private fun wordAt(text: Spanned, layout: Layout, offset: Int, view: TextView): IntRange? =
    wordOf(text, layout, offset, view) ?: if (offset > 0) wordOf(text, layout, offset - 1, view) else null

/** The word that holds [character], or the formula or picture drawn over it. */
private fun wordOf(text: Spanned, layout: Layout, character: Int, view: TextView): IntRange? {
    if (character !in text.indices) return null
    text.getSpans(character, character + 1, ReplacementSpan::class.java).firstOrNull()?.let {
        return text.getSpanStart(it) until text.getSpanEnd(it)
    }
    // Only the lines around it: a block can hold thousands of characters, and a drag asks on every move.
    val line = layout.getLineForOffset(character)
    val from = layout.getLineStart(maxOf(0, line - 1))
    val to = layout.getLineEnd(minOf(layout.lineCount - 1, line + 1)).coerceAtMost(text.length)
    val breaks = BreakIterator.getWordInstance(view.textLocale)
    breaks.setText(text.substring(from, to))
    // Outside only when the layout is not of this text yet.
    val end = if (character < to) breaks.following(character - from) else BreakIterator.DONE
    if (end == BreakIterator.DONE) return null
    val word = from + breaks.previous() until from + end
    return word.takeIf { range -> range.any { text[it].isLetterOrDigit() } }
}
