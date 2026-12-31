// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.internal.util.Html5Entities

/**
 * M-247: where each character of a decoded `Text` literal sits in the raw source. commonmark-java
 * keeps no source spans, and a literal is not always verbatim: `\:` is decoded to `:` and `&amp;` to
 * `&`. Search needs the true position of every character to tell a `:shortcode:` from an escaped
 * one in such a literal. Entities are decoded with commonmark's own table, so the two cannot differ.
 */
@Suppress("TooManyFunctions") // one small step per way a literal may differ from its source
object SourceAlignment {

    /**
     * The raw offset of each character of [literal], plus one last entry for the offset just past it,
     * trying each start from [from] to [from] + [window]. Null when no start lines up, for example a
     * literal the parser changed in some other way.
     */
    fun align(content: String, literal: String, from: Int, window: Int): IntArray? =
        firstStart(content, from, window) { alignAt(content, literal, it) }

    /**
     * M-401: as [align], for an inline code span's [literal]. A code span decodes no escapes or
     * entities, but the parser turns each line break inside it into a space, so a space may stand for
     * `\n`, `\r\n` or `\r` in the source, with the next line's quote signs and spaces (S8-A209).
     */
    fun alignCodeSpan(content: String, literal: String, from: Int, window: Int): IntArray? =
        firstStart(content, from, window) { alignCodeSpanAt(content, literal, it) }

    /**
     * S8-A209: as [align], for the [literal] of a code or HTML block. The parser changes nothing in its lines, but
     * takes the signs and spaces of the quote or list item off the start of each. [mayBeCut]: the last line may
     * end before the source's does, as the reader cuts a long line of code in two.
     */
    fun alignLines(content: String, literal: String, from: Int, window: Int, mayBeCut: Boolean): IntArray? =
        firstStart(content, from, window) { alignLinesAt(content, literal, it, mayBeCut) }

    /**
     * Where [literal] stands in [content] as it is, starting from [from] to [from] + [window], or null. It
     * never looks further (S8-A180): a later copy is of no use, and a text the parser changed (`a\_b`)
     * often has none, so a plain `indexOf` read to the end of the note for each such text.
     */
    fun verbatim(content: String, literal: String, from: Int, window: Int): Int? {
        val last = minOf(from + window, content.length - literal.length)
        for (start in from..last) if (content.startsWith(literal, start)) return start
        return null
    }

    private inline fun firstStart(content: String, from: Int, window: Int, attempt: (Int) -> IntArray?): IntArray? {
        val last = minOf(content.length - 1, from + window)
        for (start in from..last) {
            attempt(start)?.let { return it }
        }
        return null
    }

    private fun alignCodeSpanAt(content: String, literal: String, start: Int): IntArray? {
        val raws = IntArray(literal.length + 1)
        var j = start
        for (i in literal.indices) {
            raws[i] = j
            j += when {
                j >= content.length -> return null
                content[j] == literal[i] -> 1
                literal[i] != ' ' -> return null
                content[j] == '\n' || content[j] == '\r' -> lineBreakAndPrefix(content, j, literal, i + 1)
                else -> return null
            }
        }
        raws[literal.length] = j
        return raws
    }

    /** The length of the line break at [at] and what the parser took off the line after, [literal]'s from [next] on. */
    private fun lineBreakAndPrefix(content: String, at: Int, literal: String, next: Int): Int {
        var i = if (content.startsWith("\r\n", at)) at + 2 else at + 1
        val lineEnd = content.indexOfAny(LINE_ENDS, i).let { if (it < 0) content.length else it }

        // Where the text ends on this line, only blanks may stand between it and the signs that close it.
        fun isText(): Boolean {
            val length = minOf(lineEnd - i, literal.length - next)
            if (!content.regionMatches(i, literal, next, length)) return false
            val after = content.substring(i + length, lineEnd).trimStart()
            return after.isEmpty() || after.startsWith('`')
        }
        while (i < content.length && content[i] in LINE_PREFIX && !isText()) i++
        return i - at
    }

    private fun alignLinesAt(content: String, literal: String, start: Int, mayBeCut: Boolean): IntArray? {
        if (!lineStandsAt(content, literal, 0, start, mayBeCut)) return null
        val raws = IntArray(literal.length + 1)
        var raw = start
        var i = 0
        while (i < literal.length) {
            while (!lineStandsAt(content, literal, i, raw, mayBeCut)) {
                if (raw >= content.length || content[raw] !in LINE_PREFIX) return null
                raw++
            }
            while (i < literal.length && literal[i] != '\n') raws[i++] = raw++
            if (i < literal.length) {
                if (content.startsWith("\r\n", raw)) raw++
                raws[i++] = minOf(raw++, content.length)
            }
        }
        raws[literal.length] = minOf(raw, content.length)
        return raws
    }

    /**
     * Whether the line of [literal] at [i] stands at [raw] of [content] and ends where the line there does, or,
     * where it is the last one and [mayBeCut], before.
     */
    private fun lineStandsAt(content: String, literal: String, i: Int, raw: Int, mayBeCut: Boolean): Boolean {
        val lineEnd = literal.indexOf('\n', i)
        val length = (if (lineEnd < 0) literal.length else lineEnd) - i
        if (!content.regionMatches(raw, literal, i, length)) return false
        val after = content.getOrNull(raw + length)
        return (mayBeCut && lineEnd < 0) || after == null || after == '\n' || after == '\r'
    }

    private fun alignAt(content: String, literal: String, start: Int): IntArray? {
        val raws = IntArray(literal.length + 1)
        var i = 0
        var j = start
        while (i < literal.length) {
            if (j >= content.length) return null
            val entity = if (content[j] == '&') ENTITY.matchAt(content, j)?.value else null
            val decoded = entity?.let(Html5Entities::entityToString)?.takeIf { it != entity }
            when {
                // `\x` for ASCII punctuation decodes to `x`.
                isEscape(content, j) && content[j + 1] == literal[i] -> {
                    raws[i++] = j + 1
                    j += 2
                }
                // A known entity decodes to one or two characters, all anchored on its `&`.
                decoded != null && entity != null && literal.startsWith(decoded, i) -> {
                    repeat(decoded.length) { raws[i++] = j }
                    j += entity.length
                }
                content[j] == literal[i] -> {
                    raws[i++] = j
                    j++
                }
                else -> return null
            }
        }
        raws[literal.length] = j
        return raws
    }

    private fun isEscape(content: String, j: Int): Boolean =
        content[j] == '\\' && j + 1 < content.length && content[j + 1] in ESCAPABLE

    private val LINE_ENDS = charArrayOf('\n', '\r')

    /** What stands before a line's text in a quote or list item. */
    internal const val LINE_PREFIX = " \t>"

    private const val ESCAPABLE = "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

    /** commonmark's entity reference syntax (`Escaping.ENTITY`). */
    private val ENTITY = Regex("&(?:#x[a-f0-9]{1,6}|#[0-9]{1,7}|[a-z][a-z0-9]{1,31});", RegexOption.IGNORE_CASE)
}
