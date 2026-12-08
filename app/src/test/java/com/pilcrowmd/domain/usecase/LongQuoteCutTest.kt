// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.CalloutBlock
import com.pilcrowmd.domain.markdown.CalloutContinuation
import com.pilcrowmd.domain.markdown.CellEllipsis
import com.pilcrowmd.domain.markdown.InlineCut
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.TableSplitter
import com.pilcrowmd.domain.model.RenderMode
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S8-A107: a long block quote or callout is no longer one reader block (S8-A105: a quote of 75 KB
 * bound for 0.8 s, a callout for 1.1 s), and a table cell has a span budget.
 *
 * Each size is chosen so the budget alone decides (RULES 6, the second shape).
 */
class LongQuoteCutTest {

    private val headings = ParseMarkdownHeadingsUseCase()
    private val search = SearchMarkdownUseCase(headings)

    private fun model(source: String): ReaderModel.Markdown =
        PrepareReaderModelUseCase({ headings.parseTree(it) }, headings)
            .prepare(source, RenderMode.MARKDOWN) as ReaderModel.Markdown

    /** About [chars] characters of distinct words, each ending in a space, so a cut can fall on one. */
    private fun words(tag: String, chars: Int): String = buildString {
        var i = 0
        while (length < chars) append("$tag${i++} ")
    }.trimEnd()

    private fun quote(body: String) = body.lines().joinToString("\n") { "> $it" }

    private fun textOf(node: Node): String = buildString {
        node.accept(
            object : AbstractVisitor() {
                override fun visit(text: Text) {
                    append(text.literal)
                }
            },
        )
    }

    private fun weight(node: Node) = InlineCut().weight(node)

    private fun quotes(model: ReaderModel.Markdown) = model.blocks.filterIsInstance<BlockQuote>()

    private fun callouts(model: ReaderModel.Markdown) = model.blocks.filterIsInstance<CalloutBlock>()

    // --- quotes ---

    @Test
    fun `a 34000 character quote is cut into several quotes, none over the budget`() {
        val model = model(quote(words("q", 34_000)))

        assertTrue("got ${quotes(model).size} quotes", quotes(model).size > 1)
        quotes(model).forEach { assertTrue("a piece holds ${textOf(it).length}", textOf(it).length <= 8_000) }
        quotes(model).drop(1).forEach { assertTrue(model.seams.continuesPrevious(it)) }
        quotes(model).dropLast(1).forEach { assertTrue(model.seams.continuesNext(it)) }
        assertFalse(model.seams.continuesPrevious(quotes(model).first()))
    }

    @Test
    fun `a quote of 3000 characters twice stays whole, 5000 twice is cut at the paragraph`() {
        val small = quote(words("a", 3_000) + "\n\n" + words("b", 3_000))
        val big = quote(words("a", 5_000) + "\n\n" + words("b", 5_000))
        assertEquals(1, quotes(model(small)).size)
        assertEquals(2, quotes(model(big)).size)
    }

    @Test
    fun `a quote with a long list inside is cut and the list is cut by the list rule`() {
        val items = (0 until 20).joinToString("\n") { "- ${words("l$it" + "w", 1_000)}" }
        val model = model(quote(items))

        assertTrue("got ${quotes(model).size} quotes", quotes(model).size > 1)
        quotes(model).forEach { assertTrue(textOf(it).length <= 8_000) }
    }

    @Test
    fun `a quote under the budget is left exactly as it was`() {
        val model = model(quote("short quote"))
        assertEquals(1, model.blocks.size)
        assertFalse(model.seams.continuesNext(model.blocks.single()))
    }

    // --- callouts ---

    @Test
    fun `a 34000 character callout is one titled piece and continuations without a title`() {
        val model = model(quote("[!WARNING] Own title\n" + words("c", 34_000)))
        val pieces = callouts(model)

        assertTrue("got ${pieces.size} pieces", pieces.size > 1)
        assertEquals(1, pieces.count { it !is CalloutContinuation })
        assertFalse(pieces.first() is CalloutContinuation)
        assertEquals("Own title", pieces.first().title)
        pieces.drop(1).forEach {
            assertTrue(it is CalloutContinuation)
            assertEquals(pieces.first().kind, it.kind)
            assertEquals(null, it.title)
        }
        assertTrue("no plain quote is left", quotes(model).isEmpty())
        pieces.forEach { assertTrue(textOf(it).length <= 8_000) }
    }

    @Test
    fun `a fenced admonition over the budget is cut the same way`() {
        val model = model("::: note\n" + words("m", 20_000).replace(" ", "\n\n") + "\n:::\n")
        val pieces = callouts(model)

        assertTrue("got ${pieces.size} pieces", pieces.size > 1)
        assertEquals(1, pieces.count { it !is CalloutContinuation })
    }

    @Test
    fun `a piece of a plain quote that opens like an alert stays a quote`() {
        // The second piece starts with text that looks like an alert marker; only the first line of a
        // whole quote is a marker.
        val model = model(quote(words("x", 8_100) + "\n\n[!TIP] looks like a marker"))

        assertTrue(quotes(model).size > 1)
        assertTrue("no callout was made", callouts(model).isEmpty())
    }

    // --- must not change ---

    @Test
    fun `the saved bytes are the file's own string after a quote cut and a list cut`() {
        val source = quote(words("q", 34_000)) + "\n\n" +
            (0 until 20).joinToString("\n") { "- ${words("l$it" + "w", 17_000)}" } + "\n"
        val model = model(source)

        assertTrue(quotes(model).size > 1)
        assertSame(source, model.content)
    }

    @Test
    fun `search finds a hit that straddles a mid-word cut inside a quote and a callout`() {
        // 20,000 characters with no space: the cut falls inside the run, at character 8,000 of it.
        val run = "x".repeat(7_996) + "needle" + "y".repeat(12_000)
        listOf(quote(run), quote("[!NOTE]\n$run")).forEach { source ->
            val model = model(source)
            val matches = search.findSearchMatches(model.content, model.blocks, "needle")
            assertTrue((quotes(model) + callouts(model)).size > 1)
            assertEquals(1, matches.size)
            assertEquals(source.indexOf("needle"), matches.single().startIndex)
        }
    }

    @Test
    fun `contents drawer positions are the reader's block indexes after a cut quote and a cut callout`() {
        listOf(quote(words("q", 34_000)), quote("[!NOTE]\n" + words("c", 34_000))).forEach { body ->
            val source = "# One\n\n$body\n\n## Two\n\nTail.\n"
            val model = model(source)

            val two = model.headings.single { it.text == "Two" }
            assertEquals(model.blocks.size - 2, two.adapterPosition)
            assertEquals(headings.extractHeadings(source), model.headings)
            assertEquals(two.adapterPosition, model.anchors["two"])
        }
    }

    @Test
    fun `links in a cut quote all survive with their destinations, in order`() {
        val body = (0 until 20).joinToString("\n\n") { "[l$it](https://example.com/$it) ${words("k$it", 1_800)}" }
        val model = model(quote(body))

        val links = ArrayList<String>()
        quotes(model).forEach {
            it.accept(
                object : AbstractVisitor() {
                    override fun visit(link: org.commonmark.node.Link) {
                        links += link.destination
                    }
                },
            )
        }
        assertTrue(quotes(model).size > 1)
        assertEquals((0 until 20).map { "https://example.com/$it" }, links)
    }

    @Test
    fun `footnote references after a cut quote keep their order and the definition stays last`() {
        val model = model("${quote(words("q", 34_000))}\n\nSee[^1].\n\n[^1]: The note.\n")

        assertTrue(quotes(model).size > 1)
        assertTrue(textOf(model.blocks.last()).contains("The note"))
        assertTrue(textOf(model.blocks[model.blocks.size - 2]).contains("See"))
    }

    @Test
    fun `a hit in a later piece of a cut callout is in the block that holds it`() {
        val source = quote("[!TIP]\n" + words("a", 30_000) + " zzhitzz " + words("b", 2_000))
        val model = model(source)
        val matches = search.findSearchMatches(model.content, model.blocks, "zzhitzz")

        assertEquals(1, matches.size)
        assertTrue(matches.single().adapterPosition > 0)
        assertTrue(textOf(model.blocks[matches.single().adapterPosition]).contains("zzhitzz"))
    }

    @Test
    fun `a callout keeps its kind in every piece`() {
        CalloutKindCases.forEach { (marker, kind) ->
            val pieces = callouts(model(quote("[!$marker]\n" + words("c", 20_000))))
            assertTrue(pieces.size > 1)
            pieces.forEach { assertEquals(kind, it.kind) }
        }
    }

    @Test
    fun `a paragraph break inside a nested quote is still a separated seam`() {
        val model = model(quote(quote(words("a", 5_000) + "\n\n" + words("b", 5_000))))
        val pieces = quotes(model)

        assertEquals(2, pieces.size)
        assertTrue(model.seams.separated(pieces[1]))
    }

    @Test
    fun `a cut through the middle of a paragraph is not a separated seam`() {
        val model = model(quote(words("a", 20_000)))
        quotes(model).drop(1).forEach { assertFalse(model.seams.separated(it)) }
    }

    // --- loose lists (carried over from S8-A106) ---

    @Test
    fun `the seam between two loose items is a seam, and inside a tight list nothing changes`() {
        val loose = (0 until 6).joinToString("\n\n") { "- ${words("i$it" + "w", 5_000)}" }
        val tight = (0 until 6).joinToString("\n") { "- ${words("i$it" + "w", 5_000)}" }
        val looseModel = model(loose)
        val tightModel = model(tight)

        val first = looseModel.blocks.filterIsInstance<org.commonmark.node.ListBlock>()
        assertTrue(first.size > 1)
        assertFalse((first[1] as org.commonmark.node.ListBlock).isTight)
        assertTrue(looseModel.seams.continuesPrevious(first[1]))
        assertTrue((tightModel.blocks[1] as org.commonmark.node.ListBlock).isTight)
    }

    // --- table cells ---

    private fun cells(model: ReaderModel.Markdown): List<TableCell> {
        fun walk(node: Node): List<TableCell> = (if (node is TableCell) listOf(node) else emptyList()) +
            generateSequence(node.firstChild) { it.next }.toList().flatMap { walk(it) }
        return model.blocks.flatMap { walk(it) }
    }

    @Test
    fun `a cell of 4900 spans and under 10000 characters is capped by its spans`() {
        val cell = (0 until 4_900).joinToString(" ") { "*w*" }
        val model = model("| a |\n|---|\n| $cell |\n")
        val body = cells(model).last()

        assertTrue("weight ${weight(body)}", weight(body) <= TableSplitter.MAX_CELL_SPANS)
        assertTrue(generateSequence(body.firstChild) { it.next }.last() is CellEllipsis)
    }

    @Test
    fun `a cell of 1500 spans stays whole`() {
        val cell = (0 until 1_500).joinToString(" ") { "*w*" }
        val body = cells(model("| a |\n|---|\n| $cell |\n")).last()

        assertEquals(1_500, weight(body))
        assertFalse(generateSequence(body.firstChild) { it.next }.last() is CellEllipsis)
    }

    private companion object {
        val CalloutKindCases = listOf(
            "NOTE" to com.pilcrowmd.domain.markdown.CalloutKind.NOTE,
            "WARNING" to com.pilcrowmd.domain.markdown.CalloutKind.WARNING,
            "CAUTION" to com.pilcrowmd.domain.markdown.CalloutKind.CAUTION,
        )
    }
}
