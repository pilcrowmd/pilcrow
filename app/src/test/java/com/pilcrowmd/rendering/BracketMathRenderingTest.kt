// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.HeadingAnchors
import com.pilcrowmd.domain.markdown.InlineMathDelimiters
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.testing.readerModelFor
import io.noties.markwon.ext.latex.JLatexMathBlock
import io.noties.markwon.ext.latex.JLatexMathNode
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A181: `\(…\)` and `\[…\]` in the tree the reader and the PDF draw, parsed as production parses. */
@RunWith(RobolectricTestRunner::class)
class BracketMathRenderingTest {

    private val markwon = buildPilcrowMarkwon(ApplicationProvider.getApplicationContext())

    private class Found {
        val inline = ArrayList<String>()
        val blocks = ArrayList<String>()
        val text = StringBuilder()
        var hardBreaks = 0
    }

    private fun read(markdown: String): Found = Found().also { found ->
        markwon.parse(markdown).accept(object : AbstractVisitor() {
            override fun visit(customNode: CustomNode) {
                if (customNode is JLatexMathNode) found.inline += customNode.latex()
                visitChildren(customNode)
            }

            override fun visit(customBlock: CustomBlock) {
                if (customBlock is JLatexMathBlock) found.blocks += customBlock.latex()
                visitChildren(customBlock)
            }

            override fun visit(text: Text) {
                found.text.append(text.literal)
            }

            override fun visit(hardLineBreak: HardLineBreak) {
                found.hardBreaks++
            }
        })
    }

    @Test
    fun `a formula is drawn where a dollar formula is`() {
        val f = """\( x_1*y*z \)"""
        listOf(
            "so $f holds", "- item $f", "> quote $f", "> [!NOTE]\n> body $f", "# Head $f",
            "| a | b |\n|---|---|\n| $f | c |", "**bold $f**", "[link $f](u)", "1. one\n   - two $f",
        ).forEach { assertEquals(it, listOf("x_1*y*z"), read(it).inline) }
    }

    @Test
    fun `a display formula alone in its paragraph is a block, as between lines of double dollars`() {
        listOf(
            "\\[ E = mc^2 \\]",
            "before\n\n\\[\nE = mc^2\n\\]\n\nafter",
            "- item\n\n  \\[ E = mc^2 \\]",
            "> \\[\n> E = mc^2\n> \\]",
            "a[^1]\n\n[^1]: \\[ E = mc^2 \\]",
        ).forEach {
            assertEquals(it, listOf("E = mc^2"), read(it).blocks)
            assertEquals(it, emptyList<String>(), read(it).inline)
        }
    }

    @Test
    fun `a display formula right after a list marker stays on the marker's line`() {
        listOf("- \\[ E = mc^2 \\]", "1. \\[\n   E = mc^2\n   \\]", "- [x] \\[ E = mc^2 \\]").forEach {
            assertEquals(it, listOf("E = mc^2"), read(it).inline)
        }
    }

    @Test
    fun `a display formula on its own line of a paragraph keeps that line`() {
        val found = read("so\n\\[ E = mc^2 \\]\nholds\nhere")
        assertEquals(listOf("E = mc^2"), found.inline)
        assertEquals("one break before it, one after it, and not the last", 2, found.hardBreaks)
        assertEquals("a round one stays in its line", 0, read("so\n\\( x \\)\nholds").hardBreaks)
    }

    @Test
    fun `what is no formula reads as escaped brackets`() {
        mapOf(
            """\[not a link\]""" to "[not a link]",
            """\[x\](url)""" to "[x](url)",
            """\[ ]""" to "[ ]",
            """f\(x\)""" to "f(x)",
            """\\(x)""" to """\(x)""",
            """\*a\* \# \${'$'}5""" to "*a* # ${'$'}5",
        ).forEach { (markdown, text) ->
            val found = read(markdown)
            assertEquals(text, found.text.toString())
            assertEquals(emptyList<String>(), found.inline + found.blocks)
        }
        assertEquals("a backslash at the end of a line still breaks it", 1, read("a\\\nb").hardBreaks)
        assertEquals(emptyList<String>(), read("`\\(x\\)`\n\n```\n\\[ x^2 \\]\n```\n\n    \\(x\\)").inline)
    }

    /** The reader and search must see the same formulas, whatever is around them. */
    @Test
    fun `the source ranges are the formulas of the tree`() {
        listOf(
            """a \(x\) b \[y^2\] c ${'$'}z${'$'} d f\(x\) \[not\] \\(q\\)""",
            "\\[ a^2\n\nb \\]", "> \\[\n> x\n>\\]", "\\[\nf(x)\n    > 0\n\\]",
            "> \\[\n> a^2\n> \\]\n> and \\(b\\)", "> \\(x\n> y\\)", "1. a\n\n   \\[\n   b^2\n   \\]\n2. \\(c\\)",
            "`\\(a\\)` \\(b\\) `\\[ c \\]`", "\\[ see `x^2` \\]", """\(see ${'$'}x^2${'$'}\)""", """\[a^2\]\(b\)""",
            "| \\(a\\) | \\[b^2\\] |\n|---|---|\n| \\(c\\) | \\[x\\] |",
        ).forEach {
            val found = read(it)
            // Without the signs, and without the quote marks and line breaks only the source has.
            val inSource = InlineMathDelimiters.mathRanges(it).map { range -> it.substring(range).trim('$') }
                .map { formula -> if (formula.startsWith('\\')) formula.drop(2).dropLast(2) else formula }
            fun bare(formulas: List<String>) = formulas.map { one -> one.filterNot { c -> c in " \n>" } }.sorted()
            assertEquals(it, bare(inSource), bare(found.inline + found.blocks))
        }
    }

    @Test
    fun `a heading lists the formula's source and keeps its anchor`() {
        val renderer = MarkwonRenderer(ApplicationProvider.getApplicationContext())
        val model = renderer.readerModelFor("# The \\( O(n) \\) bound\n") as ReaderModel.Markdown
        assertEquals(listOf("The O(n) bound"), model.headings.map { it.text })
        // GitHub reads the signs as escaped brackets, and so did this app: a link written for them still lands.
        assertEquals(0, HeadingAnchors.blockIndexOf(model.anchors, "#the--on--bound"))
    }

    @Test
    fun `a callout title shows the formula as escaped brackets, as before`() {
        fun title(node: Node) = calloutTitleSource(node.firstChild.firstChild)
        assertEquals("( x_1 )", title(markwon.parse("""\( x_1 \)""")))
        assertEquals("(10%)", title(markwon.parse("""\(10\%\)""")))
        assertEquals("[ x_1 ]", title(markwon.parse("""\[ x_1 \] a""")))
        assertEquals("${'$'}x_1${'$'}", title(markwon.parse("${'$'}x_1${'$'}")))
    }
}
