// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

/** S8-A209: the lines of signs around a code block or a display formula, in a source the tree has no positions for. */
internal object FenceLines {

    /**
     * Whether a fence of formula signs stands at [start]: a run of two or more `$` alone on its line but for the
     * signs of quotes and list items before it. `[1]: $$` is an address.
     */
    fun opensFormula(content: String, start: Int): Boolean {
        var end = start
        while (content.getOrNull(end) == '$') end++
        val isRun = end - start >= 2
        while (end < content.length && content[end] in " \t\r") end++
        return isRun && (end == content.length || content[end] == '\n') && mayOpen(content, start)
    }

    /**
     * Whether nothing but [signs] stands before [at] on its line. Read back from [at], as a line may be the
     * whole note.
     */
    fun isOnlyAfter(content: String, at: Int, signs: String): Boolean {
        var i = at - 1
        while (i >= 0 && content[i] in signs) i--
        return i < 0 || content[i] == '\n'
    }

    /** Whether a block may open at [start]: nothing but the signs of quotes, list items and a footnote is before it. */
    fun mayOpen(content: String, start: Int): Boolean = signsBefore(content, start) != null

    /**
     * The end of the line at [lineStart] when it closes the fence whose signs start at [opener], else null. A
     * line less far in, or in another quote, may open the next block, so it is not taken for the closing one.
     */
    fun closingEnd(content: String, opener: Int, lineStart: Int): Int? {
        if (content.getOrNull(lineStart - 1) != '\n') return null
        val sign = content[opener]
        val signs = content.substring(opener, lineEnd(content, opener)).takeWhile { it == sign }
        val indent = signsBefore(content, opener) ?: return null
        val end = lineEnd(content, lineStart)
        val line = content.substring(lineStart, end).trimEnd()
        val before = line.substringBefore(sign)
        val closing = line.drop(before.length)
        val closes = closing.startsWith(signs) && closing.all { it == sign }
        val sameBlock = before.length >= indent.length && before.count { it == '>' } == indent.count { it == '>' }
        return end.takeIf { closes && sameBlock && before.all { it in SourceAlignment.LINE_PREFIX } }
    }

    /**
     * The signs of quotes and list items before [at] on its line, or null when other text is there. The mark of a
     * footnote is given as the four spaces its next lines start with.
     */
    private fun signsBefore(content: String, at: Int): String? {
        var i = at
        while (i > 0 && content[i - 1] in CONTAINER_SIGNS) i--
        if (i == 0 || content[i - 1] == '\n') return content.substring(i, at)
        if (content[i - 1] != ':') return null
        val isFootnote = FOOTNOTE.matches(content.substring(content.lastIndexOf('\n', i - 1) + 1, i))
        return if (isFootnote) "    " + content.substring(i, at).drop(1) else null
    }

    // Quotes, bullets, the number of an item.
    private const val CONTAINER_SIGNS = " \t>-+*.)0123456789"

    private val FOOTNOTE = Regex("""\[\^[^\]\s]+]:""")

    private fun lineEnd(content: String, from: Int): Int =
        content.indexOf('\n', from).let { if (it < 0) content.length else it }
}
