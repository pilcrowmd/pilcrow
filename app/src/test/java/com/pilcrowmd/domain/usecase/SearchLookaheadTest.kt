// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.AdapterBlocks
import com.pilcrowmd.domain.markdown.SourceAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

/** S8-A180 item 5: the search model looks for a text only as far on as it can use the answer. */
class SearchLookaheadTest {

    private fun String.indexOfNear(literal: String, cursor: Int) =
        SourceAlignment.verbatim(this, literal, cursor, LOOKAHEAD)

    @Test
    fun `a copy within the window is found, one past it is not`() {
        val near = "x".repeat(LOOKAHEAD) + "needle"
        assertEquals(LOOKAHEAD, near.indexOfNear("needle", 0))
        assertNull("one char further on", "x$near".indexOfNear("needle", 0))
        assertEquals("counted from the cursor", LOOKAHEAD + 1, "x$near".indexOfNear("needle", 1))
    }

    @Test
    fun `it stops at the end of the text`() {
        assertNull("abc".indexOfNear("cd", 0))
        assertNull("abc".indexOfNear("abc", 1))
        assertNull("a cursor past the end", "abc".indexOfNear("a", 9))
    }

    /** What the old search accepted, over random texts of few letters, so hits near and far both occur. */
    @Test
    fun `it answers as a search of the whole text did`() {
        val random = Random(180)
        repeat(2_000) {
            val gap = random.nextInt(LOOKAHEAD - 4, LOOKAHEAD + 4)
            val text = buildString {
                repeat(random.nextInt(1, 12)) { append("ab_\\"[random.nextInt(4)]) }
                append("z".repeat(gap))
                repeat(random.nextInt(1, 12)) { append("ab_\\"[random.nextInt(4)]) }
            }
            val literal = (1..random.nextInt(1, 4)).joinToString("") { "ab_\\"[random.nextInt(4)].toString() }
            val cursor = random.nextInt(0, 14)
            val whole = text.indexOf(literal, cursor).takeIf { it in cursor..(cursor + LOOKAHEAD) }
            assertEquals("'$literal' from $cursor, gap $gap", whole, text.indexOfNear(literal, cursor))
        }
    }

    @Test
    fun `texts the parser changed are found where they are written`() {
        val content = "a\\_b c\n\n".repeat(MANY)
        val parse = ParseMarkdownHeadingsUseCase()
        val blocks = AdapterBlocks.of(parse.parseDocument(content)!!)
        val found = SearchMarkdownUseCase(parse).findSearchMatches(content, blocks, "a_b", limit = MANY + 1)
        assertEquals(MANY, found.size)
        assertEquals(content.length - 8, found.last().startIndex)
    }

    private companion object {
        const val LOOKAHEAD = 4096
        const val MANY = 2_000
    }
}
