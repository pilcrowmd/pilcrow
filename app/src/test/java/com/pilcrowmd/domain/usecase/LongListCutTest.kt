// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.InlineCut
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S8-A106: a long list is no longer one reader block (S8-A105b: 20 items of 17,000 characters were
 * ONE TextView and bound for 50 s on the main thread), and a paragraph that is one long formatted
 * run is cut by the number of spans in it, not only by its characters and direct children.
 *
 * Each size below is chosen so the budget alone decides: one step smaller stays whole (RULES 6, the
 * second shape), so a test cannot pass because an earlier guard answered first.
 */
class LongListCutTest {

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

    private fun bullets(count: Int, chars: Int) =
        (0 until count).joinToString("\n") { "- ${words("i$it" + "w", chars)}" }

    private fun lists(model: ReaderModel.Markdown) = model.blocks.filterIsInstance<ListBlock>()

    private fun childrenOf(node: Node) = generateSequence(node.firstChild) { it.next }.toList()

    private fun textOf(node: Node): String = buildString {
        node.accept(
            object : AbstractVisitor() {
                override fun visit(text: Text) {
                    append(text.literal)
                }
            },
        )
    }

    private fun weight(node: Node): Int = InlineCut().weight(node)

    // --- the character budget, the list as a whole ---

    @Test
    fun `two items of 3000 characters stay one list, two of 5000 become two`() {
        assertEquals(1, lists(model(bullets(2, 3_000))).size)
        assertEquals(2, lists(model(bullets(2, 5_000))).size)
    }

    @Test
    fun `20 items of 17000 characters are no longer one block`() {
        val model = model(bullets(20, 17_000))

        // Each item alone is over the budget (17,000 > 8,000), so each is cut into three pieces.
        assertTrue("got ${lists(model).size} lists", lists(model).size > 20)
        lists(model).forEach {
            assertTrue("a piece holds at most 8,000 characters, got ${textOf(it).length}", textOf(it).length <= 8_000)
            assertTrue("a piece holds at most 1,000 spans, got ${weight(it)}", weight(it) <= 1_000)
        }
    }

    // --- the span budget ---

    /** [count] emphasised words: one span each, and only one character each. */
    private fun emphasised(count: Int) = (0 until count).joinToString(" ") { "*w*" }

    @Test
    fun `items with few characters but many spans are cut by the span budget alone`() {
        // Each item is 450 emphasised words: 450 spans, 900 characters. Two fit in 1,000, three do not.
        val two = (0 until 2).joinToString("\n") { "- ${emphasised(450)}" }
        val three = (0 until 3).joinToString("\n") { "- ${emphasised(450)}" }
        assertEquals(1, lists(model(two)).size)
        assertEquals(2, lists(model(three)).size)
    }

    @Test
    fun `one bold child holding 1500 spans and 3000 characters is cut though only its spans are over`() {
        // One direct child (limit 150), about 3,000 characters (limit 8,000): only the span budget can cut it.
        val source = "**" + emphasised(1500) + "**"
        val model = model(source)

        assertTrue("the paragraph became ${model.blocks.size} blocks", model.blocks.size > 1)
        model.blocks.forEach { assertTrue("a piece holds ${weight(it)} spans", weight(it) <= 1_000) }
        assertEquals("no word lost", 1500, model.blocks.sumOf { textOf(it).count { c -> c == 'w' } })
    }

    @Test
    fun `a paragraph of 1000 spans stays whole, 1001 is cut`() {
        // Each word is one span; the strong around them is one more.
        assertEquals(1, model("**" + emphasised(999) + "**").blocks.size)
        assertTrue(model("**" + emphasised(1000) + "**").blocks.size > 1)
    }

    // --- ordered lists ---

    @Test
    fun `ordered pieces carry on the numbering, 5 to 24, each number once`() {
        val source = (0 until 20).joinToString("\n") { "${5 + it}. ${words("o$it", 17_000)}" }
        val model = model(source)

        val firstOfItem = lists(model).filterIsInstance<OrderedList>()
            .filter { it.firstChild.javaClass == ListItem::class.java }
            .map { it.startNumber }
        assertEquals((5..24).toList(), firstOfItem)
        assertTrue(lists(model).size > 20)
    }

    // --- seams ---

    @Test
    fun `every piece but the first continues the one before, every one but the last continues into the next`() {
        val model = model(bullets(20, 17_000))
        val pieces = lists(model)

        assertFalse(model.seams.continuesPrevious(pieces.first()))
        assertTrue(model.seams.continuesNext(pieces.first()))
        pieces.drop(1).forEach { assertTrue(model.seams.continuesPrevious(it)) }
        pieces.dropLast(1).forEach { assertTrue(model.seams.continuesNext(it)) }
        assertFalse(model.seams.continuesNext(pieces.last()))
    }

    @Test
    fun `a list inside the budget is no seam`() {
        val model = model(bullets(3, 100))
        assertFalse(model.seams.continuesPrevious(model.blocks.single()))
        assertFalse(model.seams.continuesNext(model.blocks.single()))
    }

    // --- an item over the budget, and its nested list ---

    @Test
    fun `one item of 20000 characters shows its bullet once and loses no word`() {
        val text = words("x", 20_000)
        val model = model("- first\n- $text\n- last")

        val items = lists(model).flatMap { childrenOf(it) }
        val marked = items.filter { it.javaClass == ListItem::class.java }
        assertEquals("three items, three markers", 3, marked.size)
        assertTrue("the long item has continuations", items.size > 3)
        val whole = lists(model).joinToString(" ") { textOf(it) }.replace(Regex("\\s+"), "")
        assertEquals("first" + text.replace(" ", "") + "last", whole)
    }

    @Test
    fun `an item with a long paragraph and a long nested list is cut into pieces that each fit`() {
        val nested = (0 until 4).joinToString("\n") { "  - ${words("n$it" + "w", 6_000)}" }
        val source = "- ${words("p", 12_000)}\n$nested\n- tail"
        val model = model(source)

        assertTrue(lists(model).size > 2)
        lists(model).forEach {
            assertTrue("a piece holds ${textOf(it).length} characters", textOf(it).length <= 8_000)
        }
        val text = lists(model).joinToString(" ") { textOf(it) }.replace(Regex("\\s+"), "")
        val expected = (words("p", 12_000) + (0 until 4).joinToString("") { words("n$it" + "w", 6_000) } + "tail")
            .replace(" ", "")
        assertEquals(expected, text)
    }

    // --- must not change ---

    @Test
    fun `search finds every hit once, in source order, at its source offset, across the cut`() {
        val needle = "zzneedlezz"
        val items = (0 until 12).map { i -> "- ${words("a$i" + "w", 9_000)} $needle ${words("b$i" + "w", 2_000)}" }
        val source = items.joinToString("\n")
        val model = model(source)

        val matches = search.findSearchMatches(model.content, model.blocks, needle)

        val expected = Regex(needle).findAll(source).map { it.range.first }.toList()
        assertEquals(12, expected.size)
        assertEquals(expected, matches.map { it.startIndex })
        assertEquals("each hit's block holds its text", true, matches.all { it.adapterPosition < model.blocks.size })
        assertEquals(
            "positions run forward",
            matches.map { it.adapterPosition },
            matches.map { it.adapterPosition }.sorted(),
        )
        assertTrue(model.blocks.size > 12)
        // The hit's adapter position is the block that holds the needle.
        matches.forEach { assertTrue(textOf(model.blocks[it.adapterPosition]).contains(needle)) }
    }

    @Test
    fun `a hit that straddles the cut through an unspaced item is still found`() {
        // 20,000 characters with no space: the cut falls inside the run, at character 8,000 of it.
        val run = "x".repeat(7_996) + "needle" + "y".repeat(12_000)
        val source = "- $run\n- tail\n"
        val model = model(source)

        assertTrue("the item was cut", lists(model).size > 2)
        val matches = search.findSearchMatches(model.content, model.blocks, "needle")
        assertEquals(listOf(source.indexOf("needle")), matches.map { it.startIndex })
    }

    @Test
    fun `contents drawer positions are the reader's block indexes after a cut list`() {
        val source = "# One\n\n${bullets(6, 17_000)}\n\n## Two\n\nTail.\n"
        val model = model(source)

        model.headings.forEach { assertTrue(textOf(model.blocks[it.adapterPosition]).isNotEmpty()) }
        val two = model.headings.single { it.text == "Two" }
        assertEquals(model.blocks.size - 2, two.adapterPosition)
        assertEquals(headings.extractHeadings(source), model.headings)
        assertEquals(two.adapterPosition, model.anchors["two"])
    }

    @Test
    fun `links in a cut list all survive with their destinations`() {
        val source = (0 until 20).joinToString("\n") { "- [l$it](https://example.com/$it) ${words("k$it", 9_000)}" }
        val model = model(source)

        val links = ArrayList<String>()
        lists(model).forEach {
            it.accept(
                object : AbstractVisitor() {
                    override fun visit(link: Link) {
                        links += link.destination
                    }
                },
            )
        }
        assertEquals((0 until 20).map { "https://example.com/$it" }, links)
    }

    @Test
    fun `task list markers keep their order and state across the cut`() {
        val source = (0 until 12).joinToString("\n") {
            "- [${if (it % 3 == 0) "x" else " "}] t$it ${words("c", 6_000)}"
        }
        val model = model(source)

        val states = ArrayList<String>()
        lists(model).forEach {
            it.accept(
                object : AbstractVisitor() {
                    override fun visit(text: Text) {
                        Regex("^\\[(.)] t(\\d+) ").find(text.literal)?.let { m ->
                            states += "${m.groupValues[1]}:${m.groupValues[2]}"
                        }
                    }
                },
            )
        }
        assertTrue(lists(model).size > 1)
        assertEquals((0 until 12).map { "${if (it % 3 == 0) "x" else " "}:$it" }, states)
    }

    @Test
    fun `footnote references after a cut list keep their order and the definition stays last`() {
        val source = "${bullets(6, 17_000)}\n\nSee[^1].\n\n[^1]: The note.\n"
        val model = model(source)

        assertTrue(lists(model).size > 6)
        val last = model.blocks.last()
        assertTrue("the footnote definition stays the last block", textOf(last).contains("The note"))
        assertTrue(textOf(model.blocks[model.blocks.size - 2]).contains("See"))
    }

    @Test
    fun `a paragraph-only splitter call leaves a document with no list as it was`() {
        val source = "A short paragraph.\n\n- one\n- two\n"
        val model = model(source)
        assertEquals(2, model.blocks.size)
        assertTrue(model.blocks[1] is ListBlock)
        assertTrue(model.blocks[0] is Paragraph)
    }
}
