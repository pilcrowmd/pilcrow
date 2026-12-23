// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.AdapterBlocks
import com.pilcrowmd.domain.markdown.EmojiShortcodes
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.repository.AssetEmojiTable
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A180 item 8: a paragraph with very many formulas or emoji names is several blocks in the reader. The
 * caret's block (Edit to Read), the block's line (Read to Edit) and a search match after it must all be
 * the block the reader shows. Wired as production is: the reader's own parse for all three.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderPlaceWithFormulasTest {

    private lateinit var renderer: MarkwonRenderer
    private lateinit var headings: ParseMarkdownHeadingsUseCase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ru.noties.jlatexmath.JLatexMathAndroid.init(context)
        val table = AssetEmojiTable({ context.assets.open(AssetEmojiTable.ASSET_PATH) }, canDraw = { true })
        renderer = MarkwonRenderer(context, ReaderWords.ENGLISH, emoji = EmojiShortcodes(table))
        headings = ParseMarkdownHeadingsUseCase(readerParse = renderer::parseStartForReader)
    }

    private fun model(content: String) =
        PrepareReaderModelUseCase(renderer::parseForReader, headings).prepare(content, RenderMode.MARKDOWN)
            as ReaderModel.Markdown

    private fun textOf(node: Node): String {
        val text = StringBuilder()
        node.accept(object : AbstractVisitor() {
            override fun visit(node: Text) {
                text.append(node.literal)
            }
        })
        return text.toString()
    }

    private val after = "First after.\n\nSecond with a needle.\n\n- item\n\nLast after.\n"

    /** Every place in [content] whose text is one of [marks] is found from both sides at the reader's block. */
    private fun assertPlaces(name: String, content: String, marks: List<String>) {
        val model = model(content)
        for (mark in marks) {
            val shown = model.blocks.indexOfFirst { mark in textOf(it) }
            assertTrue("$name: precondition: '$mark' is in a block", shown >= 0)
            val offset = content.indexOf(mark)
            val lineStart = content.lastIndexOf('\n', offset) + 1
            assertEquals(
                "$name: the caret at '$mark'",
                shown,
                headings.readerBlockForOffset(content, offset, model.blocks),
            )
            assertEquals(
                "$name: the caret at '$mark', with no model yet",
                shown,
                headings.readerBlockForOffset(content, offset),
            )
            assertEquals(
                "$name: the line of the block with '$mark'",
                lineStart,
                headings.offsetOfReaderBlock(content, shown, model.blocks),
            )
        }
    }

    private fun assertCutInTwo(name: String, paragraph: String) {
        val content = "Intro.\n\n$paragraph\n\n$after"
        assertTrue("$name: precondition: the reader cuts the paragraph", model(content).blocks.size > 6)
        assertPlaces(name, content, listOf("Intro", "First after", "needle", "Last after"))
    }

    @Test
    fun `places after a paragraph of many dollar formulas`() =
        assertCutInTwo("dollar", (1..80).joinToString(", ") { "\$x_{$it}\$" })

    @Test
    fun `places after a paragraph of many bracket formulas`() =
        assertCutInTwo("bracket", (1..80).joinToString(", ") { "\\(x_{$it}\\)" })

    @Test
    fun `places after a paragraph of many emoji names`() =
        assertCutInTwo("emoji", (1..80).joinToString(", ") { ":smile:" })

    @Test
    fun `places after a display formula with a blank line`() =
        assertPlaces("display", "Intro.\n\n\$\$\na = 1\n\nb = 2\n\$\$\n\n$after", listOf("First after", "Last after"))

    private fun lines(count: Int, line: (Int) -> String) =
        (1..count).joinToString("\n", postfix = "\n\n$after", transform = line)

    /** Lists and paragraphs of about the length that is cut, with inline syntax both parsers read. */
    @Test
    fun `text without reader-only syntax is cut the same by both parsers`() {
        val items = (100..400 step 20).map { n -> "items $n" to lines(n) { "- thing number $it to do, *soon*" } }
        val marks = (100..200 step 10).map { n ->
            "marks $n" to lines(n) { "**b$it** ~~s~~ ==m== [l](u) <b>h</b> https://a.b `c` \\* &amp;" }
        }
        val quotes = (100..400 step 20).map { n -> "quote $n" to lines(n) { "> - quoted thing number $it to do" } }
        for ((name, content) in items + marks + quotes) {
            assertEquals(
                name,
                model(content).blocks.map { textOf(it) },
                AdapterBlocks.of(headings.parseDocument(content)!!).map { textOf(it) },
            )
        }
    }

    /** `[ ]` is no text to the reader, so its list is shorter and is cut at another item, or not at all. */
    @Test
    fun `places after a long checklist`() {
        for (n in 260..400 step 20) {
            val content = lines(n) { "- [${if (it % 2 == 0) "x" else " "}] thing number $it to do" }
            assertPlaces("checklist of $n", content, listOf("First after", "needle", "Last after"))
        }
    }

    /** The reader's parse is the slower one: a note with nothing only it can read is counted without it. */
    @Test
    fun `a note without formulas or emoji names is not parsed by the reader's parser`() {
        var parses = 0
        val counting = ParseMarkdownHeadingsUseCase(
            readerParse = { start, fences ->
                parses++
                renderer.parseStartForReader(start, fences)
            },
        )
        val plain = "Costs 5 at 10:30, a (b) [c].\n\n$after"
        assertEquals(1, counting.readerBlockForOffset(plain, plain.indexOf("First after")))
        assertEquals(0, parses)

        val formula = "Costs \$5\$.\n\n$after"
        assertEquals(1, counting.readerBlockForOffset(formula, formula.indexOf("First after")))
        assertEquals("the whole note and the start of it", 2, parses)
    }

    /** The prefix ends inside the admonition, before the fence that closes it. */
    @Test
    fun `a caret inside a fenced admonition is in the admonition's block`() {
        val content = "Intro.\n\n::: note\nInside.\n\nMore inside.\n:::\n\nAfter it.\n"
        val shown = model(content).blocks.indexOfFirst { "Inside" in textOf(it) }
        assertEquals(shown, headings.readerBlockForOffset(content, content.indexOf("More inside")))
    }

    /** Search walks the reader's own blocks already, so its place was right before; this holds it there. */
    @Test
    fun `a search match after many formulas is in the block that shows it`() {
        val content = (1..80).joinToString(", ") { "\$x_{$it}\$" } + "\n\n$after"
        val model = model(content)
        val match = SearchMarkdownUseCase(headings).findSearchMatches(content, model.blocks, "needle").single()
        assertEquals(model.blocks.indexOfFirst { "needle" in textOf(it) }, match.adapterPosition)
        assertEquals(content.indexOf("needle"), match.startIndex)
    }
}
