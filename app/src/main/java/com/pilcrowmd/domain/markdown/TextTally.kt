// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import java.text.BreakIterator
import java.util.Locale

/**
 * Running word and character totals over pieces of text (issue #51). Each piece starts and ends on a
 * word boundary, so a table cell or a code block never runs into the next one.
 *
 * - Characters are grapheme clusters, so `👍🏽` is one. A line break is not a character; a space or tab is,
 *   but not "without spaces".
 * - Words follow Unicode word boundaries ([BreakIterator]): a piece between boundaries is a word when it
 *   holds a letter or a digit, so punctuation and emoji are not words. Every Han, Hiragana or Katakana
 *   character is a word of its own. Two words joined by one hyphen are one word (`well-known`,
 *   `COVID-19`), and so are two runs of digits joined by a comma or full stop (`1,234`), or two runs of
 *   letters by an apostrophe or full stop (`don't`). The joins are made here rather than left to the
 *   break rules, so the JVM's and Android's rules give the same count. [wordBreaks] is the engine: the
 *   default everywhere but in tests, which pass one that splits at punctuation as Android's does.
 */
class TextTally internal constructor(private val wordBreaks: BreakIterator) {
    constructor() : this(BreakIterator.getWordInstance(Locale.ROOT))

    var words = 0
        private set
    var characters = 0
        private set
    var nonSpaceCharacters = 0
        private set

    private val graphemes = BreakIterator.getCharacterInstance(Locale.ROOT)

    /** Adds [text]. Returns whether it held a character that is not a space or a line break. */
    fun add(text: String): Boolean {
        if (text.isEmpty()) return false
        val before = nonSpaceCharacters
        countCharacters(text)
        countWords(text)
        return nonSpaceCharacters > before
    }

    private fun countCharacters(text: String) {
        graphemes.setText(text)
        var start = graphemes.first()
        var end = graphemes.next()
        while (end != BreakIterator.DONE) {
            val first = text.codePointAt(start)
            if (first != '\n'.code && first != '\r'.code) {
                characters++
                if (!isSpace(first)) nonSpaceCharacters++
            }
            start = end
            end = graphemes.next()
        }
    }

    private fun countWords(text: String) {
        wordBreaks.setText(text)
        var start = wordBreaks.first()
        var end = wordBreaks.next()
        // The last code point of the word just counted (0: the last piece was not a word), and the
        // single joining character that followed it (0: none).
        var lastOfWord = 0
        var joiner = 0
        while (end != BreakIterator.DONE) {
            val piece = Piece.of(text, start, end)
            when {
                piece.cjk > 0 || piece.letters -> {
                    words += piece.cjk
                    val joined = joiner != 0 && joins(lastOfWord, joiner, piece.first)
                    if (piece.letters && !joined) words++
                    lastOfWord = piece.last
                    joiner = 0
                }
                lastOfWord != 0 && joiner == 0 && end - start == 1 && text[start].code in JOINERS ->
                    joiner = text[start].code
                else -> {
                    lastOfWord = 0
                    joiner = 0
                }
            }
            start = end
            end = wordBreaks.next()
        }
    }

    /** What one piece between word boundaries holds. */
    private class Piece(val cjk: Int, val letters: Boolean, val first: Int, val last: Int) {
        companion object {
            fun of(text: String, start: Int, end: Int): Piece {
                var cjk = 0
                var letters = false
                var last = text.codePointBefore(end)
                var i = start
                while (i < end) {
                    val cp = text.codePointAt(i)
                    // A word may end in a combining mark (a Hindi vowel sign, a decomposed accent): the
                    // join looks at the letter it sits on.
                    if (!isMark(cp)) last = cp
                    if (isCjk(cp)) {
                        cjk++
                    } else if (Character.isLetterOrDigit(cp)) {
                        letters = true
                    }
                    i += Character.charCount(cp)
                }
                return Piece(cjk, letters, text.codePointAt(start), last)
            }
        }
    }

    private companion object {
        val HYPHENS = setOf('-'.code, '‐'.code, '‑'.code)
        val JOINERS = HYPHENS + setOf(','.code, '.'.code, '\''.code, '’'.code)

        /** Whether [joiner] between a word ending in [before] and one starting with [after] makes one word. */
        fun joins(before: Int, joiner: Int, after: Int): Boolean {
            val digits = Character.isDigit(before) && Character.isDigit(after)
            val letters = isSpacedLetter(before) && isSpacedLetter(after)
            return when (joiner) {
                in HYPHENS -> isWordChar(before) && isWordChar(after)
                ','.code -> digits
                '.'.code -> digits || letters
                else -> letters
            }
        }

        /** A letter of a script that puts spaces between words (not Han, Hiragana or Katakana). */
        fun isSpacedLetter(cp: Int): Boolean = Character.isLetter(cp) && !isCjk(cp)

        fun isWordChar(cp: Int): Boolean = isSpacedLetter(cp) || Character.isDigit(cp)

        fun isMark(cp: Int): Boolean = when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
            -> true
            else -> false
        }

        fun isSpace(cp: Int): Boolean = Character.isWhitespace(cp) || Character.isSpaceChar(cp)

        /** Han, Hiragana or Katakana, the long-vowel mark `ー` and the repeat mark `々` included. */
        fun isCjk(cp: Int): Boolean {
            if (cp == KATAKANA_LONG_VOWEL || cp == IDEOGRAPHIC_REPEAT) return true
            if (!Character.isLetter(cp)) return false
            val script = Character.UnicodeScript.of(cp)
            return script == Character.UnicodeScript.HAN ||
                script == Character.UnicodeScript.HIRAGANA ||
                script == Character.UnicodeScript.KATAKANA
        }

        const val KATAKANA_LONG_VOWEL = 0x30FC
        const val IDEOGRAPHIC_REPEAT = 0x3005
    }
}
