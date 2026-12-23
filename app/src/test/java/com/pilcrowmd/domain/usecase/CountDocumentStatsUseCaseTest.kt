// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import com.pilcrowmd.domain.markdown.TableSplitter
import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.rendering.buildPilcrowMarkwon
import com.pilcrowmd.rendering.calloutTitleSource
import com.pilcrowmd.rendering.readerFormulaSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Issue #51: every counting rule on a small document counted by hand, on the reader's own parse
 * (production's wiring in `MarkdownViewModel.provideFactory`).
 */
@RunWith(RobolectricTestRunner::class)
class CountDocumentStatsUseCaseTest {

    private val markwon = buildPilcrowMarkwon(ApplicationProvider.getApplicationContext<Context>())
    private val readerModel = PrepareReaderModelUseCase(markwon::parse, ParseMarkdownHeadingsUseCase())
    private val counter = CountDocumentStatsUseCase(
        parse = markwon::parse,
        showsAsPlain = readerModel::showsAsPlain,
        formula = ::readerFormulaSource,
        inlineSource = ::calloutTitleSource,
    )

    private fun count(content: String, mode: RenderMode = RenderMode.MARKDOWN) = counter.count(content, mode)!!

    @Test
    fun `Markdown signs, list markers and task boxes are not counted`() {
        val stats = count("# Hello *world*\n\nA **bold** ~~strike~~ ==mark== word.\n\n- item one\n- [ ] task two\n")
        // "Hello world" / "A bold strike mark word." / "item one" / "task two"
        assertEquals(DocumentStats(11, 51, 44, paragraphs = 3, lines = 7, headings = 1, readingWords = 11), stats)
    }

    @Test
    fun `link text and picture descriptions count, addresses, HTML tags, footnote markers and front matter do not`() {
        val content = "---\ntitle: Front matter words\n---\n\n" +
            "See [the docs](https://example.com/a-b) here.\n\n" +
            "![a red fox](fox.png) said <b>hi</b>.\n\n" +
            "Note[^1] end.\n\n" +
            "<div class=\"box\">\n<!-- not shown -->\nIn a box\n</div>\n\n" +
            "[^1]: Footnote text.\n"
        // "See the docs here." 4 words, 18 characters (15 without spaces)
        // "a red fox said hi." 5, 18 (14) / "Note end." 2, 9 (8) / "In a box" 3, 8 (6) / "Footnote text." 2, 14 (13)
        val stats = count(content)
        assertEquals(DocumentStats(16, 67, 56, paragraphs = 4, lines = 17, headings = 0, readingWords = 16), stats)
    }

    @Test
    fun `a callout counts its text and a title of its own, not its marker`() {
        // "Body here." 2 words, 10 characters (9) / title "My tip" 2, 6 (5) / "Short." 1, 6 (6)
        val stats = count("> [!NOTE]\n> Body here.\n\n> [!TIP] My tip\n> Short.\n")
        assertEquals(DocumentStats(5, 22, 20, paragraphs = 2, lines = 6, headings = 0, readingWords = 5), stats)
    }

    @Test
    fun `inline code and code blocks count, line breaks in them do not`() {
        // "Use x = 1 now." 4 words, 14 characters (10) / "val a = 2" 3, 9 (6) / "b" 1, 1 (1)
        val stats = count("Use `x = 1` now.\n\n```kotlin\nval a = 2\n```\n\n    b\n")
        assertEquals(DocumentStats(8, 24, 17, paragraphs = 1, lines = 8, headings = 0, readingWords = 8), stats)
    }

    @Test
    fun `table cells count, the table's signs do not`() {
        // Name / Qty / Apple pie / 1,234
        val stats = count("| Name | Qty |\n|------|-----|\n| Apple pie | 1,234 |\n")
        assertEquals(DocumentStats(5, 21, 20, paragraphs = 0, lines = 4, headings = 0, readingWords = 5), stats)
    }

    @Test
    fun `a formula is no words, every 5 of its characters add a word to the reading time`() {
        // Text: "Area  here." 2 words, 11 characters (9). Formulas: \pi r^2 (6) and a+b=c (5), 11 / 5 = 2.
        val stats = count("Area \$\\pi r^2\$ here.\n\n\$\$\na + b = c\n\$\$\n")
        assertEquals(DocumentStats(2, 11, 9, paragraphs = 1, lines = 6, headings = 0, readingWords = 4), stats)
    }

    @Test
    fun `a formula between brackets counts as the same formula between dollars`() {
        val stats = count("Area \\( \\pi r^2 \\) here.\n\n\\[\na + b = c\n\\]\n")
        assertEquals(DocumentStats(2, 11, 9, paragraphs = 1, lines = 6, headings = 0, readingWords = 4), stats)
    }

    @Test
    fun `Chinese, Arabic and emoji in a document`() {
        // 我爱北京 4 words, 4 characters / مرحبا بالعالم 2, 13 (12) / "👍🏽 ok" 1, 4 (3)
        val stats = count("# 我爱北京\n\nمرحبا بالعالم\n\n👍🏽 ok\n")
        assertEquals(DocumentStats(7, 21, 19, paragraphs = 2, lines = 6, headings = 1, readingWords = 7), stats)
    }

    @Test
    fun `a paragraph long enough for the reader to split counts once`() {
        val words = 2_000
        val content = List(words) { "word" }.joinToString(" ")
        assertTrue("the reader splits it", content.length > com.pilcrowmd.domain.markdown.LongLineCut.MAX_BLOCK_CHARS)
        val stats = count(content)
        assertEquals(DocumentStats(words, 9_999, 8_000, paragraphs = 1, lines = 1, headings = 0, words), stats)
    }

    @Test
    fun `a paragraph with more inline parts than the reader keeps in one block counts once`() {
        val parts = ParagraphSplitter.MAX_INLINE_CHILDREN * 2
        val content = List(parts) { "*w*" }.joinToString(" ")
        val stats = count(content)
        assertEquals(DocumentStats(parts, parts * 2 - 1, parts, paragraphs = 1, lines = 1, headings = 0, parts), stats)
    }

    @Test
    fun `a table long enough for the reader to split counts every cell once and whole`() {
        // The reader cuts it into pieces and caps a cell at MAX_CELL_CHARS; the count sees neither.
        val rows = TableSplitter.PIECE_ROWS * 2 + 50
        val longWords = TableSplitter.MAX_CELL_CHARS / 2 + 500
        val longCell = List(longWords) { "w" }.joinToString(" ")
        val content = "| H1 | H2 |\n|----|----|\n" + "| a | b |\n".repeat(rows) + "| $longCell | c |\n"
        val stats = count(content)
        val words = 2 + rows * 2 + longWords + 1
        val chars = 4 + rows * 2 + (longWords * 2 - 1) + 1
        val nonSpace = 4 + rows * 2 + longWords + 1
        assertEquals(DocumentStats(words, chars, nonSpace, 0, rows + 4, 0, words), stats)
    }

    @Test
    fun `the mixed document the emulator check opens gives the same numbers there`() {
        // Words 4 + 8 + 3 + 5 + 2 + 2 + 2; characters 4 + 51 + 18 + 21 + 11 + 9 + 14; without spaces
        // 4 + 44 + 15 + 20 + 9 + 8 + 13; the formula's 6 characters add one reading word.
        val content = "---\n" +
            "title: Front matter words\n" +
            "---\n" +
            "\n" +
            "# 我爱北京\n" +
            "\n" +
            "See [the docs](https://example.com/a-b) here, well-known COVID-19 1,234 don't.\n" +
            "\n" +
            "مرحبا بالعالم 👍🏽 ok\n" +
            "\n" +
            "| Name | Qty |\n" +
            "|------|-----|\n" +
            "| Apple pie | 1,234 |\n" +
            "\n" +
            "Area \$\\pi r^2\$ here.\n" +
            "\n" +
            "Note[^1] end.\n" +
            "\n" +
            "[^1]: Footnote text.\n"
        val stats = count(content)
        assertEquals(DocumentStats(26, 128, 113, paragraphs = 5, lines = 20, headings = 1, readingWords = 27), stats)
    }

    @Test
    fun `plain text is counted as written, with no headings`() {
        val content = "# Not a heading\n\nLine *two*\nline three\n\n\nLast"
        // "# Not a heading" 3 words, 15 characters (12) / "Line *two*" 2, 10 (9) / "line three" 2, 10 (9) / "Last" 1, 4
        val stats = count(content, RenderMode.PLAIN)
        assertEquals(DocumentStats(8, 39, 34, paragraphs = 3, lines = 7, headings = null, readingWords = 8), stats)
    }

    @Test
    fun `a document too large to render is counted as written`() {
        val small = CountDocumentStatsUseCase(
            parse = markwon::parse,
            showsAsPlain = PrepareReaderModelUseCase(markwon::parse, ParseMarkdownHeadingsUseCase(), 10)::showsAsPlain,
        )
        val stats = small.count("# Heading text\n", RenderMode.MARKDOWN)!!
        assertEquals(DocumentStats(2, 14, 12, paragraphs = 1, lines = 2, headings = null, readingWords = 2), stats)
    }

    @Test
    fun `an empty document is all zeros and under a minute`() {
        val stats = count("")
        assertEquals(DocumentStats(0, 0, 0, paragraphs = 0, lines = 0, headings = 0, readingWords = 0), stats)
        assertEquals(0, stats.readingMinutes)
        assertEquals(0, count("", RenderMode.PLAIN).lines)
    }

    @Test
    fun `lines are the file's lines whatever ends them`() {
        assertEquals(4, count("a\r\nb\rc\n", RenderMode.PLAIN).lines)
        assertEquals(1, count("one line", RenderMode.PLAIN).lines)
    }

    @Test
    fun `a count told to stop gives no result`() {
        assertNull(counter.count("# A\n\nB\n", RenderMode.MARKDOWN) { false })
        assertNull(counter.count("A\nB\n", RenderMode.PLAIN) { false })
    }

    @Test
    fun `a document nested too deep for the reader is counted as written`() {
        val content = ">".repeat(com.pilcrowmd.domain.markdown.NestingLimit.MAX_DEPTH + 50) + " deep words\n"
        val stats = count(content)
        assertNull("plain: no headings", stats.headings)
        assertEquals(2, stats.words)
    }

    @Test
    fun `a parse that fails or overflows the stack is counted as written, never thrown`() {
        val failing = listOf<() -> Nothing>({ error("parser bug") }, { throw StackOverflowError() })
        failing.forEach { fail ->
            val counter = CountDocumentStatsUseCase(parse = { fail() }, showsAsPlain = readerModel::showsAsPlain)
            val stats = counter.count("# Two words\n", RenderMode.MARKDOWN)!!
            assertEquals(DocumentStats(2, 11, 9, paragraphs = 1, lines = 2, headings = null, readingWords = 2), stats)
        }
    }

    @Test
    fun `a count told to stop midway gives no result`() {
        var checks = 0
        val content = (1..20).joinToString("\n\n") { "Paragraph $it." }
        assertNull(counter.count(content, RenderMode.MARKDOWN) { ++checks < 5 })
        checks = 0
        assertNull(counter.count(content, RenderMode.PLAIN) { ++checks < 5 })
    }

    @Test
    fun `a stop is seen inside one long list, not only between top-level blocks`() {
        var checks = 0
        val list = (1..50).joinToString("\n") { "- item $it" }
        assertNull(counter.count(list, RenderMode.MARKDOWN) { ++checks < 4 })
    }

    @Test
    fun `plain text ends its lines at a carriage return too`() {
        val stats = count("one\r\rtwo\r\nthree", RenderMode.PLAIN)
        assertEquals(DocumentStats(3, 11, 11, paragraphs = 2, lines = 4, headings = null, readingWords = 3), stats)
    }

    @Test
    fun `a less-than sign that opens no tag is text in an HTML block`() {
        // Shown: "a < 5 and more" 14 characters (10) / "< 10" 4 (3) / "ok" 2 (2)
        val stats = count("<p>a < 5 and more</p>\n\n<table><tr><td>< 10</td><td>ok</td></tr></table>\n")
        assertEquals(DocumentStats(6, 20, 15, 0, 4, 0, 6), stats)
    }

    @Test
    fun `an HTML block of unclosed tags is counted in one pass`() {
        val opens = 200_000
        val content = "<div>\n" + "<".repeat(opens) + "\n"
        val started = System.nanoTime()
        val stats = count(content)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        // Every unclosed `<` is shown, so it is text: one character each, no words.
        assertEquals(opens, stats.characters)
        assertEquals(0, stats.words)
        assertTrue("one pass, took $tookMs ms", tookMs < 5_000)
    }

    @Test
    fun `a line break tag is a word boundary, in a paragraph and in a table cell`() {
        // "one" "two" / cells "a" "first" "line" "second" "line"
        val stats = count("one<br>two\n\n| a | first line<BR/>second line |\n|---|---|\n")
        assertEquals(7, stats.words)
        assertEquals(DocumentStats(7, 28, 26, 1, 5, 0, 7), stats)
    }

    @Test
    fun `entities in an HTML block count as Read mode shows them`() {
        // Tom, no-break space, &, no-break space, Jerry; then <, a character code and a hex one.
        val stats = count("<p>Tom&nbsp;&amp;&nbsp;Jerry &lt;3 &#65;&#x42;</p>\n")
        // "Tom\u00A0&\u00A0Jerry <3 AB": 17 characters, 13 without spaces; words Tom, Jerry, 3, AB
        assertEquals(DocumentStats(4, 17, 13, 0, 2, 0, 4), stats)
    }

    @Test
    fun `Markdown over the counting limit is counted as written in every mode, and says so`() {
        val limited = CountDocumentStatsUseCase(
            parse = markwon::parse,
            showsAsPlain = readerModel::showsAsPlain,
            markdownLimitChars = 20,
        )
        val content = "# A heading\n\nSome *more* text here.\n"
        val stats = limited.count(content, RenderMode.MARKDOWN)!!
        assertEquals(null, stats.headings)
        assertTrue("the note says why", stats.tooLargeForMarkdown)
        // As written: "A heading" and "Some more text here", the signs are no words.
        assertEquals(6, stats.words)
        val plainTxt = limited.count(content, RenderMode.PLAIN)!!
        assertEquals("a .txt is plain anyway", false, plainTxt.tooLargeForMarkdown)
        assertEquals(stats.copy(tooLargeForMarkdown = false), plainTxt)
        // Under the limit it is Markdown as before.
        assertEquals(1, limited.count("# Short\n", RenderMode.MARKDOWN)!!.headings)
    }

    @Test
    fun `reading time is 230 words a minute, rounded up, under a minute below that`() {
        fun minutes(words: Int) = DocumentStats(words, 0, 0, 0, 0, null, words).readingMinutes
        assertEquals(0, minutes(229))
        assertEquals(1, minutes(230))
        assertEquals(2, minutes(231))
        assertEquals(228, minutes(230 * 228))
    }
}
