// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.commonmark.internal.util.LinkScanner

/**
 * S8-A209: the part of a link or picture that is not painted: what follows its text, `](u.md "title")`,
 * `][label]` or a lone `]`. The tree keeps no positions, so whoever walks the source beside it has to step
 * over this part, or it takes a word in an address for the next word of the text.
 */
object LinkMarkup {

    /**
     * The offset after that part, for a link whose text ends at [from]: after the `>` of `<http://a.b>`, or
     * [from] itself when no `]` follows (the first half of a link cut in two). [address] is the link's own;
     * written any other way (with escapes, in `<>`, with a title) it is read by commonmark's scanner.
     */
    fun afterText(content: String, from: Int, address: String): Int {
        if (endsAutolink(content, from, address)) return from + 1
        var bracket = from
        while (bracket < content.length && isClosing(content, bracket)) bracket++
        if (content.getOrNull(bracket) != ']') return from
        val next = bracket + 1
        val end = when (content.getOrNull(next)) {
            // As it is written first: the name of a note may hold spaces, which the scanner does not take (M-160).
            '(' -> if (content.startsWith("$address)", next + 1)) {
                next + address.length + 2
            } else {
                afterAddress(content, next + 1)
            }
            '[' -> afterLabel(content, next + 1)
            else -> null
        }
        return end ?: next
    }

    private fun endsAutolink(content: String, from: Int, address: String): Boolean {
        fun isInside(text: String) =
            content.getOrNull(from - text.length - 1) == '<' && content.startsWith(text, from - text.length)
        // The parser puts a `mailto:` before a mail address written without one.
        return content.getOrNull(from) == '>' && (isInside(address) || isInside(address.removePrefix("mailto:")))
    }

    /** A `>` only where it starts a line in a quote. */
    private fun isClosing(content: String, at: Int): Boolean = when (content[at]) {
        in CLOSING_SIGNS -> true
        '>' -> FenceLines.isOnlyAfter(content, at, SourceAlignment.LINE_PREFIX)
        else -> false
    }

    private fun afterAddress(content: String, from: Int): Int? {
        val start = skip(content, from, BLANKS)
        // The scanner answers -1 for no address; an empty one, `[a]()`, is an address of no characters.
        val address = LinkScanner.scanLinkDestination(content, start).takeIf { it >= 0 } ?: return null
        val gap = skip(content, address, BLANKS)
        val title = if (gap > address) LinkScanner.scanLinkTitle(content, gap) else -1
        val end = if (title >= 0) skip(content, title, BLANKS) else gap
        return if (content.getOrNull(end) == ')') end + 1 else null
    }

    private fun afterLabel(content: String, from: Int): Int? =
        LinkScanner.scanLinkLabelContent(content, from).takeIf { it >= 0 && content.getOrNull(it) == ']' }?.plus(1)

    private fun skip(content: String, from: Int, signs: String): Int {
        var i = from
        while (i < content.length && content[i] in signs) i++
        return i
    }

    /** What may stand between the last word of a link's text and its `]`: `[**a**]`, `` [`a`] ``, a new line. */
    private const val CLOSING_SIGNS = "*_~=` \t\r\n"

    /** An address and its title may stand on two lines, in a quote with its signs between them. */
    private const val BLANKS = " \t\r\n>"
}
