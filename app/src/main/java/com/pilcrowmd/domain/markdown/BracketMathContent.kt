// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

/**
 * Whether what stands between `\(` and `\)`, or `\[` and `\]`, reads as a formula (S8-A181).
 *
 * In Markdown both pairs are also plain escaped brackets, and some converters escape every square
 * bracket of a note (`\[x\] done`, `\[citation needed\]`). So the content decides, and when it could be
 * either, the answer is no and the text is shown.
 */
internal object BracketMathContent {

    /**
     * A sign only a formula has: a command of two letters or more (`\frac`), a `^` with something before
     * it, or a `_` after a single letter or a closing bracket (`x_1`, but not `snake_case` or `x_axis`).
     */
    private val LATEX_SIGN = Regex(
        """(?<!\\)(?:\\\\)*\\[A-Za-z]{2,}|\S\s*\^""" +
            """|(?<![\p{L}\p{N}_\\])\p{L}_(?!\p{L}{3})\S|[)}\]]_\S""",
    )

    /**
     * What a formula without such a sign does not have: a word (three letters or more, not all capitals),
     * two words in a row, two letters or more before a comma, an abbreviation (`e.g.`), a `&` or `#`, a
     * letter that is neither Latin, Greek nor a letter-like symbol such as `ℝ`, or a one-letter escape such
     * as the `\d` of a regular expression.
     */
    private val PROSE = Regex(
        """(?<!\p{L})(?=\p{L}{3})\p{Lu}*+\p{Ll}|\p{L}\s+\p{L}|(?<!\p{L})\p{L}{2,}+\s*,|\p{L}\.\p{L}""" +
            """|(?<!\\)[&#]|(?![A-Za-zͰ-Ͽ℀-⅏])\p{L}|(?<!\\)\\[A-Za-z](?![A-Za-z])""",
    )

    /** Nothing but a word or a number, as in `\(EU\)`, `\(iv\)`, `\(2019\)`. One letter is a variable. */
    private val LONE = Regex("""\s*(\p{L}{2,}|([\d.,%–-]|\\[.-])+)\s*""")

    private val RELATION = Regex("""=|\s[<>]\s""")

    private val QUOTE_MARKS = Regex("""\n[ \t>]*""")

    /**
     * [source] is the text between the signs, [square] says they are `\[` and `\]`. A [LATEX_SIGN] makes it a
     * formula. Without one it depends on the spaces. `\( price = cost \)`, with a space inside both signs, is
     * how a formula is written and no converter writes it, so symbols or a [RELATION] are enough. Without
     * the spaces it must be symbols alone, and between square signs an equation, because `\[x\]` and `\[1\]`
     * are how a converter writes `[x]` and `[1]`. A [LONE] word or number is a formula only as `\( NPV \)`.
     */
    fun isMaths(source: String, square: Boolean): Boolean {
        // Search reads the note itself, where the lines of a quote still have their marks.
        val content = source.replace(QUOTE_MARKS, "\n")
        return when {
            "://" in content || (square && content.startsWith('^')) -> false // an address, a footnote marker
            LATEX_SIGN.containsMatchIn(content) -> true
            else -> isMathsWithoutSign(content, square)
        }
    }

    private fun isMathsWithoutSign(content: String, square: Boolean): Boolean {
        if (content.none { it.isLetterOrDigit() }) return false
        val padded = content.first().isWhitespace() && content.last().isWhitespace()
        val symbolsOnly = !PROSE.containsMatchIn(content)
        return when {
            (square || !padded) && LONE.matches(content) -> false
            padded -> symbolsOnly || RELATION.containsMatchIn(content)
            else -> symbolsOnly && (!square || '=' in content)
        }
    }
}
