// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Spanned
import com.pilcrowmd.domain.markdown.Highlight
import com.pilcrowmd.domain.markdown.HighlightDelimiterProcessor
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import org.commonmark.node.Node
import java.util.TreeMap

/**
 * S8-A88: `==text==` paints on [PilcrowColorScheme.highlight], the markers hidden. The parse half
 * is [HighlightDelimiterProcessor], which the search parser registers too; this hooks it into the
 * inline parser and paints the node's children on a [TextBoxSpan], drawn from font ascent to descent
 * by the [TextBoxPainterSpan]s that [afterRender] adds for them.
 *
 * The span is applied while the node is visited, so the search highlight, added to the finished
 * text afterwards, lands on top of it: the search colour wins while searching. Text inside keeps
 * its own spans (bold, links, maths), because the children are visited first.
 */
internal class HighlightPlugin(private val colorScheme: PilcrowColorScheme) : AbstractMarkwonPlugin() {

    override fun configure(registry: MarkwonPlugin.Registry) {
        registry.require(MarkwonInlineParserPlugin::class.java) {
            it.factoryBuilder().addDelimiterProcessor(HighlightDelimiterProcessor())
        }
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        val colour = colorScheme.highlight.toArgb()
        builder.on(Highlight::class.java) { visitor, node ->
            val start = visitor.length()
            visitor.visitChildren(node)
            visitor.setSpans(start, TextBoxSpan(colour))
        }
    }

    // One painter per paragraph with a mark, as TextBoxPainterSpan.cover sets them. Their place among
    // the spans does not matter here: no code-block fill lies under marked text.
    override fun afterRender(node: Node, visitor: MarkwonVisitor) {
        val builder = visitor.builder()
        val paragraphs = TreeMap<Int, Int>()
        for (span in builder.getSpans(0, visitor.length())) {
            if (span.what is TextBoxSpan) TextBoxPainterSpan.addParagraphs(builder, span.start, span.end, paragraphs)
        }
        for ((start, end) in paragraphs) {
            builder.setSpan(TextBoxPainterSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
