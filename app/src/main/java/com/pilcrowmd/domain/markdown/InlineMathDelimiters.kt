// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

/**
 * Pure (no-Android) LaTeX delimiter rules, shared by the renderer's inline processor and the
 * search use case so both agree on exactly which source spans are math.
 *
 * Single-`$` disambiguation (KaTeX/remark-math, tuned to keep `$`-prices literal): an opener `$` is
 * only an opener if the next char is not `$` or whitespace; the first *unescaped* `$` after it is the
 * only closer candidate, valid only if it is not preceded by whitespace, not followed by a digit
 * (kills `$US$5`), and not part of a `$$`; content is non-empty and single-line. `\$` is an escaped
 * literal dollar, never a delimiter.
 *
 * Content that starts with a digit is maths only if it holds a LaTeX sign (a backslash, `^`, `_` or
 * `{`), so `$100\,^\circ\text{C}$` renders while `$5x$` stays text (S8-A114, issue #27).
 *
 * `\( … \)` and `\[ … \]` (S8-A181) are formulas only when [bracketFormulaEnd] says so; otherwise they
 * stay what Markdown makes of them, escaped brackets.
 */
@Suppress("TooManyFunctions") // the rules of the four pairs of signs in one place, for the reader and search
object InlineMathDelimiters {

    /**
     * Index of the closing `$` for a valid single-`$` formula opening at [openerIndex] in [s], or
     * null if the `$` there does not open inline math. [openerIndex] must point at a `$`.
     */
    fun singleDollarCloser(s: String, openerIndex: Int): Int? {
        if (!opensMath(s, openerIndex)) return null
        var i = openerIndex + 1
        while (i < s.length) {
            val c = s[i]
            if (c == '\n') return null // single-line only
            if (c == '$' && !isEscaped(s, i)) {
                val priceLike = s[openerIndex + 1].isDigit() && !hasLatexSign(s, openerIndex + 1, i)
                return if (priceLike) null else validateCloser(s, i)
            }
            i++
        }
        return null // no closer on this line
    }

    /** A `$` at [openerIndex] opens math only if the next char is not `$` or whitespace. */
    private fun opensMath(s: String, openerIndex: Int): Boolean {
        if (openerIndex + 1 >= s.length) return false
        val after = s[openerIndex + 1]
        return after != '$' && after != ' ' && after != '\t'
    }

    /** Whether [s] holds a backslash, `^`, `_` or `{` in [start, end): the price-versus-maths test. */
    private fun hasLatexSign(s: String, start: Int, end: Int): Boolean =
        (start until end).any { s[it] == '\\' || s[it] == '^' || s[it] == '_' || s[it] == '{' }

    /** The first unescaped `$` after the opener closes math only if it passes the closer rules. */
    private fun validateCloser(s: String, closerIndex: Int): Int? {
        val prev = s[closerIndex - 1]
        val next = if (closerIndex + 1 < s.length) s[closerIndex + 1] else ' '
        val precededBySpace = prev == ' ' || prev == '\t'
        return if (precededBySpace || next.isDigit() || next == '$') null else closerIndex
    }

    /**
     * The index just past the closing sign of the `\( … \)` or `\[ … \]` formula that opens at the
     * backslash at [openerIndex], or null when there is none and the brackets are text. The rule:
     *  - an escaped backslash opens nothing (`\\(`), nor does a sign written straight after a letter, a
     *    digit or a link's `]`: `f\(x\)`, `[a]\(b\)`;
     *  - it closes at the first `\)` or `\]` of its own kind in the same paragraph, line breaks allowed, and
     *    within the length of a reader block, so that no formula is a paragraph search's tree would cut;
     *  - between the two there is no other opening sign, no backtick and no `$` formula, so code and
     *    `$` formulas stay what they are;
     *  - `\]` is not followed by `(`, `[` or `:`, which is a link written as text: `\[x\](url)`;
     *  - the content reads as a formula ([BracketMathContent]).
     */
    fun bracketFormulaEnd(s: String, openerIndex: Int): Int? {
        val open = s.getOrNull(openerIndex + 1)
        if ((open != '(' && open != '[') || !mayOpenBracket(s, openerIndex)) return null
        val closer = bracketCloser(s, openerIndex + 2, if (open == '(') ')' else ']') ?: return null
        val end = closer + 2
        val content = s.substring(openerIndex + 2, closer)
        val linkFollows = open == '[' && end < s.length && s[end] in "([:"
        val isFormula = !linkFollows && BracketMathContent.isMaths(content, square = open == '[')
        return if (isFormula && !holdsDollarFormula(content)) end else null
    }

    /** Whether the backslash at [index] stands where a bracket formula may open. */
    private fun mayOpenBracket(s: String, index: Int): Boolean {
        val before = s.getOrNull(index - 1) ?: return true
        // Chinese, Japanese and Korean put no space between a word and a formula, so their letters may precede one.
        val runsOn = before.isLetterOrDigit() && before < FIRST_UNSPACED_LETTER
        val afterLink = before == ']' && !isEscaped(s, index - 1)
        return !runsOn && !afterLink && !isEscaped(s, index)
    }

    /** The backslash of the first `\`[close] from [from]; null when something that ends the search is first. */
    private fun bracketCloser(s: String, from: Int, close: Char): Int? {
        var i = from
        val end = minOf(s.length, from + LongLineCut.MAX_BLOCK_CHARS)
        while (i < end) {
            val next = s.getOrNull(i + 1)
            val isEscape = s[i] == '\\'
            if (isEscape && next == close) return i
            val opensAnother = isEscape && (next == '(' || next == '[')
            val paragraphEnds = s[i] == '\n' && blankLineFollows(s, i)
            if (opensAnother || paragraphEnds || s[i] == '`') return null
            // Past an escaped character, but not past a line break, which may end the paragraph.
            i += if (isEscape && next != '\n') 2 else 1
        }
        return null
    }

    private fun holdsDollarFormula(content: String): Boolean =
        content.indices.any { content[it] == '$' && mathAt(content, it) != null }

    /**
     * All raw-source character ranges (inclusive) that render as LaTeX math: display `$$…$$`, inline
     * `$…$`, `\(…\)` and `\[…\]`. Used by search to exclude math from searchable text (it renders as a formula
     * image, not text). Escaped `\$` is never a delimiter. Ranges are non-overlapping, left-to-right.
     *
     * This reads the note without its blocks, so a `\(` or `\[` range may run over the end of a list item or
     * a table cell, and a `$$` range over the end of any block, where the parser finds no formula. So
     * search over the reader's tree goes by the formulas in it instead.
     *
     * Read left to right as the renderer's inline parser reads it: a code span is consumed whole, so
     * a `$` inside one never opens a formula (in `` `$HOME`, `PATH`, `$PWD` `` nothing is maths), while
     * a formula that opens first may still close on a `$` inside a later code span.
     */
    fun mathRanges(content: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var i = 0
        while (i < content.length) {
            val range = mathAt(content, i)
            when {
                range != null -> {
                    ranges.add(range)
                    i = range.last + 1
                }
                content[i] == '`' -> i = afterCodeSpan(content, i)
                else -> i++
            }
        }
        return ranges
    }

    /**
     * The index after the backtick run at [start], and after the code span it opens if it opens one:
     * a run opens a code span when the next run of the same length closes it. A code span does not
     * outlast its paragraph, so no closer is looked for past a blank line. An escaped backtick is
     * literal and opens nothing.
     */
    private fun afterCodeSpan(content: String, start: Int): Int {
        if (isEscaped(content, start)) return start + 1
        val openEnd = runEnd(content, start)
        var i = openEnd
        while (i < content.length) {
            when {
                content[i] == '`' -> {
                    val closeEnd = runEnd(content, i)
                    if (closeEnd - i == openEnd - start) return closeEnd
                    i = closeEnd
                }
                content[i] == '\n' && blankLineFollows(content, i) -> return openEnd
                else -> i++
            }
        }
        return openEnd
    }

    private fun runEnd(content: String, start: Int): Int {
        var end = start
        while (end < content.length && content[end] == '`') end++
        return end
    }

    /** Whether the line after the newline at [newline] is blank (spaces, tabs and quote markers only). */
    private fun blankLineFollows(content: String, newline: Int): Boolean {
        var i = newline + 1
        while (i < content.length && content[i] in " \t>") i++
        return i >= content.length || content[i] == '\n' || content[i] == '\r'
    }

    /**
     * The range of the `$$` formula on lines of its own whose fence opens at [start], or null when none does.
     * [latex] is what the parser read, one line break per line from the fence's own on, so it says where the
     * formula ends when no fence closes it: with its quote or list item, not at a `$$` further on. Only a
     * `\ce` over several lines may have lost line breaks since (the reader rewrites it), so a formula that
     * holds one and has no fence after its lines runs to the next `$$`.
     */
    fun fencedAt(content: String, start: Int, latex: String, inListItem: Boolean): IntRange? {
        if (!content.startsWith("$$", start)) return null
        var end = start
        repeat(latex.count { it == '\n' }) { end = lineEnd(content, end) + 1 }
        end = minOf(end, content.length)
        val lastLine = content.substring(end, lineEnd(content, end))
        val inQuote = '>' in content.substring(content.lastIndexOf('\n', start) + 1, start)
        return when {
            closesFence(lastLine, inQuote, inListItem) -> start until end + lastLine.length
            "\\ce" in content.substring(start, end) -> mathAt(content, start)
            else -> start until end
        }
    }

    /** Whether [line] is a `$$` fence in the same quote or list item, not one that opens the next formula. */
    private fun closesFence(line: String, inQuote: Boolean, inListItem: Boolean): Boolean {
        val isFence = "$$" in line && line.all { it in " \t\r>$" }
        return isFence && (!inQuote || '>' in line) && (!inListItem || line[0] != '$')
    }

    private fun lineEnd(content: String, from: Int): Int =
        content.indexOf('\n', minOf(from, content.length)).let { if (it < 0) content.length else it }

    /** Whether the formula at [range] of [content] is [latex] between its signs. */
    fun holds(content: String, range: IntRange, latex: String): Boolean {
        val signs = if (content[range.first] == '\\' || content[range.first + 1] == '$') 2 else 1
        return content.substring(range).drop(signs).dropLast(signs).trim() == latex.trim()
    }

    /** The math range that STARTS at [i], with any of the four pairs of signs, or null if none does. */
    fun mathAt(content: String, i: Int): IntRange? {
        if (content[i] == '\\') {
            return bracketFormulaEnd(content, i)?.let { i until it }
        }
        if (content[i] != '$' || isEscaped(content, i)) return null
        if (i + 1 < content.length && content[i + 1] == '$') {
            // Display `$$…$$`: close at the next `$$` (mirrors ext-latex's (\${2})([\s\S]+?)\1).
            val close = content.indexOf("$$", i + 2)
            return if (close >= 0) i..(close + 1) else null
        }
        return singleDollarCloser(content, i)?.let { i..it }
    }

    /** A character is escaped iff preceded by an odd run of backslashes. */
    private fun isEscaped(s: String, index: Int): Boolean {
        var backslashes = 0
        var j = index - 1
        while (j >= 0 && s[j] == '\\') {
            backslashes++
            j--
        }
        return backslashes % 2 == 1
    }

    // Hebrew, the first alphabet after Latin, Greek and Cyrillic, which all put spaces between words.
    private const val FIRST_UNSPACED_LETTER = '\u0590'
}
