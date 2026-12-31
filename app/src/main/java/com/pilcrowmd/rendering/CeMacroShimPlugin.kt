// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.ext.latex.JLatexMathBlock
import io.noties.markwon.ext.latex.JLatexMathNode
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.Node
import java.util.Collections
import java.util.WeakHashMap

/**
 * Applies [CeMacroShim] to every math node's latex payload in `beforeRender`, so JLaTeXMath
 * receives translated chemistry instead of the unknown `\ce` macro (which would fail parsing and
 * raw-dump the whole equation). Then applies [EquationTagShim] (M-225), so an equation number
 * (`\tag{1}`, `\notag`), which JLaTeXMath also does not know, no longer turns the formula into
 * its source.
 *
 * Runs after markdown parse, before span building — on every path that calls [io.noties.markwon.Markwon.render]
 * (preview recycler entries and the PDF layout builder alike). It walks ONLY the two ext-latex
 * node types, so prose, code blocks, and every other node are structurally unreachable; the
 * markdown source and node offsets are never touched (the latex payload is render-only state).
 * Both shims return the same reference for payloads they do not touch and never emit what they
 * rewrite (`\ce{`, `\tag`), so repeat renders of a retained node tree (recycler rebinds) are no-ops.
 * Whoever needs the formula as written in the note gets it from [readerFormulaSource].
 */
class CeMacroShimPlugin : AbstractMarkwonPlugin() {

    override fun beforeRender(node: Node) {
        node.accept(object : AbstractVisitor() {
            override fun visit(customNode: CustomNode) {
                if (customNode is JLatexMathNode) {
                    customNode.latex(rewrite(customNode, customNode.latex()))
                }
                visitChildren(customNode)
            }

            override fun visit(customBlock: CustomBlock) {
                if (customBlock is JLatexMathBlock) {
                    customBlock.latex(rewrite(customBlock, customBlock.latex()))
                }
                visitChildren(customBlock)
            }
        })
    }

    private fun rewrite(formula: Node, latex: String): String {
        val rewritten = drawnLatex(latex)
        if (rewritten !== latex) written.putIfAbsent(formula, latex)
        return rewritten
    }

    internal companion object {
        /** M-163: the source of each formula rewritten here, for a copy. Weak: gone with its tree. */
        private val written: MutableMap<Node, String> = Collections.synchronizedMap(WeakHashMap())

        /** What the user wrote for [formula], or null when it was not rewritten and the node still has it. */
        fun sourceOf(formula: Node): String? = written[formula]
    }
}

/** The formula JLaTeXMath is given for [latex], as written in the note. */
internal fun drawnLatex(latex: String): String = EquationTagShim.translate(CeMacroShim.translate(latex))
