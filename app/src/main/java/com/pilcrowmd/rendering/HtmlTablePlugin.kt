// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import io.noties.markwon.MarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.SpannableBuilder
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.html.HtmlTag
import io.noties.markwon.html.MarkwonHtmlRenderer
import io.noties.markwon.html.TagHandler
import org.commonmark.node.HtmlBlock
import org.commonmark.node.Node

/**
 * An HTML `<table>` block paints its caption and each row on a line of its own, with whitespace
 * between cells and the header cells bold (M-226).
 *
 * The HTML plugin knows no table tags, and of them only `table` starts a new line, so a table was
 * painted as one run-together line ("…resultsBatchResultA-17Passed…"). A tag handler cannot fix it:
 * it may only span the text a tag already produced, and inserting text would shift every later tag.
 * So, as [MathSourceFallbackPlugin] does for formulas, this wraps the plugin's own visitor and hands
 * it the table with line breaks and separators added to the markup ([layOut]). Everything
 * the plugin draws still comes from its own parser and tag handlers.
 *
 * Render only: the node's literal is never changed, since search finds the block by it. The plugin
 * gets a detached copy with the laid-out markup; its block visitor reads nothing but the literal.
 */
internal class HtmlTablePlugin(private val html: HtmlPlugin) : MarkwonPlugin by html {

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        html.configureVisitor(
            object : MarkwonVisitor.Builder by builder {
                override fun <N : Node> on(
                    node: Class<N>,
                    nodeVisitor: MarkwonVisitor.NodeVisitor<in N>?,
                ): MarkwonVisitor.Builder {
                    builder.on(node, nodeVisitor?.let { laidOut(it) })
                    return this
                }
            },
        )
    }

    private fun <N : Node> laidOut(visit: MarkwonVisitor.NodeVisitor<in N>) =
        MarkwonVisitor.NodeVisitor<N> { visitor, node ->
            val table = (node as? HtmlBlock)?.literal?.let(::layOut)
            if (table == null) {
                visit.visit(visitor, node)
            } else {
                // N is HtmlBlock here: the node just passed the check above.
                @Suppress("UNCHECKED_CAST")
                visit.visit(visitor, HtmlBlock().apply { literal = table } as N)
            }
        }

    private companion object {
        val TABLE_START = Regex("^\\s*<table(?=[\\s>/])", RegexOption.IGNORE_CASE)
        val TABLE_TAG = Regex("<(/?)(table|caption|tr|th|td)(?=[\\s>/])[^<>]*>", RegexOption.IGNORE_CASE)

        /**
         * Between cells: whitespace only, because search does not model a visible separator.
         * Non-breaking spaces, since the HTML parser collapses every other kind of space into one;
         * the plain space after them lets a long row wrap between cells.
         */
        const val CELL_SEPARATOR = "\u00A0\u00A0 "
        const val LINE_BREAK = "<br>"

        /** Table tags (table, caption, tr, th, td, open and close) above which a table is not laid out. */
        const val MAX_TABLE_TAGS = 2_000

        /**
         * [literal] with a line break before each row after the first line, [CELL_SEPARATOR] before
         * each cell after the first in its row, and each header cell wrapped in `<b>`; or null when
         * [literal] does not start with `<table`, or any of its table tags is left open (an unclosed
         * table renders as it always has). Pure string work, so no table, however malformed, throws.
         */
        fun layOut(literal: String): String? {
            if (!TABLE_START.containsMatchIn(literal)) return null
            val tags = TABLE_TAG.findAll(literal).take(MAX_TABLE_TAGS + 1).toList()
            // A very large table renders as it did before M-226: one block cannot be cut, so the added
            // line breaks and bold spans stay bounded (S8-A108).
            if (tags.size > MAX_TABLE_TAGS || !allClosed(tags)) return null
            val out = StringBuilder(literal.length + tags.size * LINE_BREAK.length)
            var copied = 0
            var lineStarted = false
            var cellsInRow = 0
            for (tag in tags) {
                // "tr" for `<tr …>`, "/tr" for `</tr>`.
                val key = tag.groupValues[1] + tag.groupValues[2].lowercase()
                out.append(literal, copied, tag.range.first)
                when (key) {
                    "tr" -> {
                        if (lineStarted) out.append(LINE_BREAK)
                        lineStarted = true
                        cellsInRow = 0
                    }
                    "td", "th" -> if (cellsInRow++ > 0) out.append(CELL_SEPARATOR)
                    "/th" -> out.append("</b>")
                    "/caption" -> lineStarted = true
                }
                out.append(tag.value)
                if (key == "th") out.append("<b>")
                copied = tag.range.last + 1
            }
            out.append(literal, copied, literal.length)
            return out.toString()
        }

        /** Whether each table tag name is opened as often as it is closed. */
        fun allClosed(tags: List<MatchResult>) = tags.groupBy { it.groupValues[2].lowercase() }.values.all { sameName ->
            sameName.count { it.groupValues[1].isEmpty() } * 2 == sameName.size
        }
    }
}

/**
 * S8-A192: marks the text of one `<tr>`, or of the `<caption>`, so the PDF can end a page between two rows. It draws
 * nothing. [header]: a caption, or a row of header cells only; it stays with the row under it. [table]: the table it
 * is in, the same object for every row of one table.
 */
internal class HtmlTableRowSpan(val header: Boolean, val table: Any?)

/** Puts an [HtmlTableRowSpan] on each row and caption; the tags inside keep their own handlers. */
internal class HtmlTableRowTagHandler : TagHandler() {
    override fun handle(visitor: MarkwonVisitor, renderer: MarkwonHtmlRenderer, tag: HtmlTag) {
        if (!tag.isBlock) return
        val block = tag.asBlock
        visitChildren(visitor, renderer, block)
        val header = tag.name() == "caption" || block.children().none { it.name() == "td" }
        if (tag.end() > tag.start()) {
            val table = generateSequence(block.parent()) { it.parent() }.firstOrNull { it.name() == "table" }
            SpannableBuilder.setSpans(visitor.builder(), HtmlTableRowSpan(header, table), tag.start(), tag.end())
        }
    }

    override fun supportedTags(): Collection<String> = listOf("tr", "caption")
}
