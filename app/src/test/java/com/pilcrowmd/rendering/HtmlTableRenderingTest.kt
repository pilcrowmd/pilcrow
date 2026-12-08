// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Spanned
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.HtmlBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * M-226 through the real render chain: an HTML `<table>` block paints its caption and each row on a
 * line of its own, with whitespace between cells, instead of one run-together line.
 */
@RunWith(RobolectricTestRunner::class)
class HtmlTableRenderingTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val markwon = buildPilcrowMarkwon(context)

    private fun firstBlock(markdown: String) = ReaderDocument.transform(markwon.parse(markdown)).firstChild!!

    private fun painted(markdown: String) = markwon.render(firstBlock(markdown)) as Spanned

    /** A row's cells: the text between runs of two or more whitespace characters (NBSP included). */
    private fun cells(line: String) = line.split(Regex("[\\s\\u00A0\\u2003]{2,}"))

    private fun assertTable(rendered: Spanned, expectLines: Boolean = true) {
        val lines = rendered.toString().trim().lines().let { all ->
            if (expectLines) all else all.dropWhile { !it.contains("Laboratory batch") }.take(5)
        }
        assertEquals(
            "caption and each row on a line of its own, the <br> kept: <$rendered>",
            5,
            lines.size,
        )
        assertEquals(listOf("Laboratory batch results"), cells(lines[0]))
        assertEquals(listOf("Batch", "Result"), cells(lines[1]))
        assertEquals(listOf("A-17", "Passed"), cells(lines[2]))
        assertEquals(listOf("Duplicate run within tolerance"), cells(lines[3]))
        assertEquals(listOf("Next calibration: 2026-10-01"), cells(lines[4]))
        // Only whitespace is added: search does not model a visible separator such as '|'.
        if (expectLines) {
            assertEquals(
                "Laboratorybatchresults" + "BatchResult" + "A-17Passed" + "Duplicaterunwithintolerance" +
                    "Nextcalibration:2026-10-01",
                rendered.toString().filterNot { it.isWhitespace() },
            )
        }
        // A header cell is bold, through the same span factory as `**…**`; a data cell is not.
        // Strong text carries more than one span class since S8-A48 (a colour span), so compare them all.
        val boldClasses = (markwon.render(firstBlock("**Batch**")) as Spanned)
            .let { it.getSpans(0, it.length, Any::class.java) }.map { it::class.java }.toSet()
        val text = rendered.toString()
        val batch = text.indexOf("Batch")
        val a17 = text.indexOf("A-17")
        assertTrue(
            "the header cell is bold",
            boldClasses.any { rendered.getSpans(batch, batch + "Batch".length, it).isNotEmpty() },
        )
        for (boldClass in boldClasses) {
            assertEquals(0, rendered.getSpans(a17, a17 + "A-17".length, boldClass).size)
        }
    }

    @Test
    fun `a one-line table paints its caption and rows on separate lines`() {
        assertTable(painted(ONE_LINE))
    }

    @Test
    fun `a pretty-printed table paints the same lines`() {
        assertTable(painted(PRETTY))
    }

    @Test
    fun `rendering leaves the block's literal untouched`() {
        val node = firstBlock(ONE_LINE) as HtmlBlock
        val before = node.literal
        markwon.render(node)
        assertEquals(ONE_LINE, before)
        assertEquals(before, node.literal)
    }

    @Test
    fun `search counts what the reader paints`() {
        val search = SearchMarkdownUseCase(ParseMarkdownHeadingsUseCase())
        val text = painted(ONE_LINE).toString()
        // Case-insensitive, as search is: "Batch" is painted twice (caption and header), "A-17" once.
        for ((query, painted) in listOf("Batch" to 2, "A-17" to 1)) {
            val count = Regex(Regex.escape(query), RegexOption.IGNORE_CASE).findAll(text).count()
            assertEquals(query, painted, count)
            assertEquals(query, painted, search.findSearchMatches(ONE_LINE, model(ONE_LINE).blocks, query).size)
        }
    }

    @Test
    fun `an HTML block that is not a table renders as before`() {
        // Pinned on the tree before M-226.
        val rendered = painted("<div><b>Bold</b> <span>one</span><span>two</span><br>next</div>")
        assertEquals("Boldonetwo\nnext", rendered.toString().trim())
    }

    @Test
    fun `a table that is not first in its block renders as before`() {
        // Pinned on the tree before M-226.
        val rendered = painted("<div><table><tr><td>A</td><td>B</td></tr><tr><td>C</td></tr></table></div>")
        assertEquals("ABC", rendered.toString().trim())
    }

    @Test
    fun `a malformed table does not crash and renders as before`() {
        // Unclosed cells and rows: pinned on the tree before M-226.
        val rendered = painted("<table><tr><td>A<td>B<tr><td>C</table>")
        assertEquals("ABC", rendered.toString().trim())
        val unclosed = painted("<table><caption>Cap<tr><th>H")
        assertEquals("CapH", unclosed.toString().trim())
    }

    // --- S8-A108: against the reader as the S8-A106/S8-A107 cuts left it ---

    private val headings = ParseMarkdownHeadingsUseCase()

    private fun model(source: String) = PrepareReaderModelUseCase({ headings.parseTree(it) }, headings)
        .prepare(source, RenderMode.MARKDOWN) as ReaderModel.Markdown

    private fun words(chars: Int) = buildString {
        var i = 0
        while (length < chars) append("w${i++} ")
    }.trimEnd()

    /** The reader blocks that hold an HTML table, found at any depth. */
    private fun blocksWithTable(model: ReaderModel.Markdown, kind: Class<out Node>): List<Node> =
        model.blocks.filter { kind.isInstance(it) && holdsTable(it) }

    private fun holdsTable(node: Node): Boolean {
        var found = false
        node.accept(
            object : AbstractVisitor() {
                override fun visit(htmlBlock: HtmlBlock) {
                    if (htmlBlock.literal.trimStart().startsWith("<table")) found = true
                }
            },
        )
        return found
    }

    @Test
    fun `a table inside a long quote still renders as rows after the quote is cut`() {
        val source = (words(9_000) + "\n\n" + PRETTY + "\n\n" + words(9_000)).lines().joinToString("\n") { "> $it" }
        val model = model(source)
        assertTrue("the quote was cut", model.blocks.filterIsInstance<BlockQuote>().size > 1)
        val quote = blocksWithTable(model, BlockQuote::class.java).single()
        assertTable(markwon.render(quote) as Spanned, expectLines = false)
    }

    @Test
    fun `a table inside a long list item still renders as rows after the item is cut`() {
        val source = "- " + words(9_000) + "\n\n" + PRETTY.lines().joinToString("\n") { "  $it" } +
            "\n\n  " + words(9_000)
        val model = model(source)
        val list = blocksWithTable(model, org.commonmark.node.BulletList::class.java).single()
        assertTrue(generateSequence(list.firstChild) { it.next }.any { it is ListItem })
        assertTable(markwon.render(list) as Spanned, expectLines = false)
    }

    @Test
    fun `a table of 2000 rows is over the limit and renders as it did before the fix`() {
        val rows = (1..2_000).joinToString("") { "<tr><td>a$it</td><td>b$it</td></tr>" }
        val rendered = painted("<table>$rows</table>").toString()
        assertTrue("no row break was added past the limit", !rendered.contains('\n'))
        val small = painted("<table><tr><td>a</td><td>b</td></tr><tr><td>c</td></tr></table>").toString()
        assertTrue("a small table still gets rows", small.trim().lines().size == 2)
    }

    private companion object {
        const val ONE_LINE =
            "<table><caption>Laboratory batch results</caption><thead><tr><th scope=\"col\">Batch</th>" +
                "<th scope=\"col\">Result</th></tr></thead><tbody><tr><td>A-17</td><td>Passed<br>" +
                "Duplicate run within tolerance</td></tr><tr><td colspan=\"2\">Next calibration: " +
                "2026-10-01</td></tr></tbody></table>"

        val PRETTY =
            """
            <table>
              <caption>Laboratory batch results</caption>
              <thead>
                <tr>
                  <th scope="col">Batch</th>
                  <th scope="col">Result</th>
                </tr>
              </thead>
              <tbody>
                <tr>
                  <td>A-17</td>
                  <td>Passed<br>Duplicate run within tolerance</td>
                </tr>
                <tr>
                  <td colspan="2">Next calibration: 2026-10-01</td>
                </tr>
              </tbody>
            </table>
            """.trimIndent()
    }
}
