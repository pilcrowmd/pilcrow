// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.BreakIterator
import java.text.CharacterIterator
import java.text.StringCharacterIterator

/** Issue #51's word and character rules, each counted by hand. */
class TextTallyTest {

    private fun words(text: String) = TextTally().apply { add(text) }.words

    private fun chars(text: String) = TextTally().apply { add(text) }.let { it.characters to it.nonSpaceCharacters }

    @Test
    fun `a hyphen joins two words into one, as word processors count`() {
        assertEquals(1, words("well-known"))
        assertEquals(1, words("COVID-19"))
        assertEquals(1, words("state-of-the-art"))
        // Spaced, doubled or hanging hyphens join nothing.
        assertEquals(2, words("well - known"))
        assertEquals(2, words("x--y"))
        assertEquals(1, words("-known"))
    }

    @Test
    fun `a number with separators is one word, a comma between words is not a join`() {
        assertEquals(1, words("1,234"))
        assertEquals(1, words("1,234.56"))
        assertEquals(1, words("3.14"))
        assertEquals(2, words("Hello, world"))
        assertEquals(2, words("one,two"))
    }

    /**
     * The JVM's word rules keep `well-known`, `1,234` and `don't` in one piece, so the joins above never
     * run there; Android's split them at the punctuation. This engine splits as Android's does, so the
     * joins decide the count.
     */
    private fun splitWords(text: String) = TextTally(SplitAtPunctuation()).apply { add(text) }.words

    @Test
    fun `where the engine splits at punctuation, as Android's does, the joins make one word`() {
        assertEquals(1, splitWords("well-known"))
        assertEquals(1, splitWords("COVID-19"))
        assertEquals(1, splitWords("state-of-the-art"))
        assertEquals(1, splitWords("1,234.56"))
        assertEquals(1, splitWords("don't"))
        assertEquals(1, splitWords("e.g"))
        assertEquals(2, splitWords("Hello, world"))
        assertEquals(2, splitWords("one,two"))
        assertEquals(2, splitWords("x--y"))
        assertEquals(2, splitWords("well - known"))
    }

    @Test
    fun `a word ending in a combining mark still joins`() {
        // Hindi: ता ends in the vowel sign U+093E; decomposed accents end in U+0301 / U+0300.
        assertEquals(1, splitWords("माता-पिता"))
        assertEquals(1, splitWords("cafe\u0301-cre\u0300me"))
        assertEquals(1, splitWords("e\u0301's"))
    }

    /** Word boundaries around every character that is not a letter, digit or mark. */
    private class SplitAtPunctuation : BreakIterator() {
        private var text: CharacterIterator = StringCharacterIterator("")
        private var bounds = intArrayOf(0)
        private var index = 0

        override fun setText(newText: CharacterIterator) {
            text = newText
            val s = buildString {
                var c = newText.first()
                while (c != CharacterIterator.DONE) {
                    append(c)
                    c = newText.next()
                }
            }
            val marks = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt())
            fun wordy(c: Char) = Character.isLetterOrDigit(c) || Character.getType(c) in marks
            val list = mutableListOf(0)
            for (i in 1 until s.length) if (!wordy(s[i - 1]) || !wordy(s[i])) list.add(i)
            if (s.isNotEmpty()) list.add(s.length)
            bounds = list.toIntArray()
            index = 0
        }

        override fun getText(): CharacterIterator = text
        override fun first(): Int = bounds[0].also { index = 0 }
        override fun last(): Int = bounds.last().also { index = bounds.size - 1 }
        override fun current(): Int = bounds[index]
        override fun next(): Int = if (index + 1 < bounds.size) bounds[++index] else DONE
        override fun previous(): Int = if (index > 0) bounds[--index] else DONE
        override fun next(n: Int): Int {
            var r = current()
            repeat(n) { r = next() }
            return r
        }
        override fun following(offset: Int): Int {
            index = bounds.indexOfFirst { it > offset }.takeIf { it >= 0 } ?: return DONE
            return bounds[index]
        }
    }

    @Test
    fun `an apostrophe inside a word keeps it one word`() {
        assertEquals(1, words("don't"))
        assertEquals(1, words("l’homme"))
        assertEquals(3, words("I don't know"))
    }

    @Test
    fun `punctuation and emoji are not words`() {
        assertEquals(0, words("— … !? 👍🏽"))
        assertEquals(2, words("Hello — world!"))
    }

    @Test
    fun `every Han, Hiragana or Katakana character is a word`() {
        assertEquals(4, words("我爱北京"))
        assertEquals(4, chars("我爱北京").first)
        // コ ー ヒ ー を 飲 む: seven characters of the three scripts, the long-vowel mark included.
        assertEquals(7, words("コーヒーを飲む"))
        assertEquals(4, words("Pilcrow是好的"))
        assertEquals(4, words("北京 is big"))
    }

    @Test
    fun `Arabic counts by its spaces, a vowel mark is part of its letter`() {
        assertEquals(2, words("مرحبا بالعالم"))
        assertEquals(13 to 12, chars("مرحبا بالعالم"))
        // م َ ر ْ ح َ ب ً ا: five letters, four marks on them.
        assertEquals(1, words("مَرْحَبًا"))
        assertEquals(5 to 5, chars("مَرْحَبًا"))
    }

    @Test
    fun `Hindi counts by its spaces`() {
        assertEquals(2, words("नमस्ते दुनिया"))
    }

    @Test
    fun `a character is a grapheme, so an emoji with a skin tone or a family is one`() {
        // 👍🏽, space, o, k, space, family (three people joined by zero-width joiners).
        assertEquals(6 to 4, chars("👍🏽 ok 👨‍👩‍👧"))
        assertEquals(1, words("👍🏽 ok 👨‍👩‍👧"))
        assertEquals(1 to 1, chars("é"))
    }

    @Test
    fun `spaces and tabs are characters but not without spaces, a line break is neither`() {
        assertEquals(5 to 3, chars("a b\tc"))
        assertEquals(3 to 3, chars("a\nb\r\nc"))
        assertEquals(3 to 2, chars("a b"))
    }

    @Test
    fun `pieces never join across their edges`() {
        val tally = TextTally()
        tally.add("well-")
        tally.add("known")
        assertEquals(2, tally.words)
    }

    @Test
    fun `add says whether the piece showed anything but spaces`() {
        val tally = TextTally()
        assertFalse(tally.add(""))
        assertFalse(tally.add("  \n\t"))
        assertTrue(tally.add(" x "))
        assertEquals(1, tally.words)
    }
}
