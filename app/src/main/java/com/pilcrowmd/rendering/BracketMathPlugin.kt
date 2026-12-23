// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import com.pilcrowmd.domain.markdown.EscapedBrackets
import com.pilcrowmd.domain.markdown.InlineMathDelimiters
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.ext.latex.JLatexMathBlock
import io.noties.markwon.ext.latex.JLatexMathNode
import io.noties.markwon.inlineparser.BackslashInlineProcessor
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomNode
import org.commonmark.node.HardLineBreak
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.parser.Parser

/**
 * A `\(…\)` or `\[…\]` formula (S8-A181). A [JLatexMathNode], so everything that knows the `$` formulas
 * knows it too; [MathSourceFallbackPlugin] registers the visitor for these classes, as Markwon looks a
 * visitor up by the exact class.
 */
internal class BracketMathNode(content: String, val display: Boolean) :
    JLatexMathNode(),
    EscapedBrackets {

    // As the parser without maths reads it, every escaped sign without its backslash: a callout's title
    // paints it, and the block splitter measures it, so both agree with search's tree.
    override val asText: String = content.replace(ESCAPE, "$1").let { if (display) "[$it]" else "($it)" }

    init {
        latex(content.trim())
    }

    private companion object {
        // Markdown's escapable signs, written out: `\p{Punct}` leaves `$` and `=` out on Android.
        val ESCAPE = Regex("""\\([!-/:-@\[-`{-~])""")
    }
}

/** A [formula] alone in its paragraph. It keeps the text it is measured by, which a [JLatexMathBlock] has not. */
internal class BracketMathBlock(formula: BracketMathNode) :
    JLatexMathBlock(),
    EscapedBrackets {

    override val asText: String = formula.asText

    init {
        latex(formula.latex())
    }
}

/**
 * Backslash escapes, with `\(…\)` and `\[…\]` read as formulas where [InlineMathDelimiters] says they are.
 * It replaces the library's processor, which it falls back to: the first one registered on a character
 * that answers wins, so a second processor on `\` would never be asked.
 */
internal class BracketMathInlineProcessor : BackslashInlineProcessor() {

    override fun parse(): Node? {
        val end = InlineMathDelimiters.bracketFormulaEnd(input, index) ?: return super.parse()
        val node = BracketMathNode(input.substring(index + 2, end - 2), display = input[index + 1] == '[')
        index = end
        return node
    }
}

/**
 * Sets a `\[…\]` formula on a line of its own where the source does. Alone in its paragraph it becomes the
 * block formula that `$$` on its own lines gives, except right after a list item's marker, where a centred
 * block would stand below the bullet; next to other text, a line break beside it, which Markdown
 * would draw as a space, is kept. The number of blocks does not change, so positions stay those of
 * search's tree. In the middle of a line it stays there, as `$$x$$` does.
 *
 * Registered after [NestingLimitPlugin], so the walk never meets a tree too deep for it.
 */
internal class BracketMathPlugin : AbstractMarkwonPlugin() {

    override fun configureParser(builder: Parser.Builder) {
        builder.postProcessor { document -> document.also(::setOnOwnLines) }
    }

    private fun setOnOwnLines(document: Node) {
        val formulas = ArrayList<BracketMathNode>()
        document.accept(object : AbstractVisitor() {
            override fun visit(customNode: CustomNode) {
                if (customNode is BracketMathNode && customNode.display) formulas += customNode
                visitChildren(customNode)
            }
        })
        formulas.forEach(::setOnOwnLine)
    }

    private fun setOnOwnLine(formula: BracketMathNode) {
        val paragraph = formula.parent as? Paragraph
        val isAlone = formula.previous == null && formula.next == null
        if (paragraph != null && isAlone && !isBesideMarker(paragraph)) {
            paragraph.insertAfter(BracketMathBlock(formula))
            paragraph.unlink()
        } else {
            keepLineBreak(formula.previous)
            keepLineBreak(formula.next)
        }
    }

    /** Whether [paragraph] is the first thing in a list item, on the line of its bullet, number or box. */
    private fun isBesideMarker(paragraph: Paragraph): Boolean =
        paragraph.previous == null && paragraph.parent?.parent is ListBlock

    private fun keepLineBreak(node: Node?) {
        if (node !is SoftLineBreak) return
        node.insertAfter(HardLineBreak())
        node.unlink()
    }
}
