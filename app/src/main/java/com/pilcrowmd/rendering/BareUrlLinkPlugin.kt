// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.SpannableStringBuilder
import android.text.style.URLSpan
import android.text.util.Linkify
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.Prop
import io.noties.markwon.RenderProps
import io.noties.markwon.SpanFactory
import io.noties.markwon.SpannableBuilder
import io.noties.markwon.core.CoreProps
import org.commonmark.node.Block
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Text

/**
 * Bare `http://`, `https://`, `www.` and e-mail addresses in prose become links (GitHub #35).
 * Phone numbers, dates and file names such as `README.md` do not.
 *
 * Markwon's `LinkifyPlugin` is not used: it links phone numbers and any `name.tld` (`.md` is a
 * country domain), and its text listener is never told which node the text is in, so it also links
 * the text of a link a second time. This plugin replaces CorePlugin's Text visitor instead (the
 * last `on(Text)` wins, and CorePlugin is always configured first): it appends the text exactly as
 * CorePlugin does, then links the addresses in it unless the text is a link's or an image's own
 * text, or sits inside an HTML `<a>`, `<code>` or `<kbd>`. Markdown code is never a Text node.
 */
internal class BareUrlLinkPlugin : AbstractMarkwonPlugin() {

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(Text::class.java) { visitor, text ->
            val start = visitor.length()
            visitor.builder().append(text.literal)
            if (mayHoldAddress(text.literal) && !text.isLinkedAlready(visitor.renderProps())) {
                linkify(visitor, text.literal, start)
            }
        }
    }

    private fun Node.isLinkedAlready(props: RenderProps): Boolean =
        generateSequence(parent) { it.parent }.any { it is Link || it is Image } || isInsideHtmlTag(props)

    /** True when this node, or an inline ancestor, follows an unclosed HTML `<a>`, `<code>` or `<kbd>`. */
    private fun Node.isInsideHtmlTag(props: RenderProps): Boolean {
        val cache = OPEN_TAGS.get(props) ?: HashMap<Node, OpenTags>().also { OPEN_TAGS.set(props, it) }
        return generateSequence(this) { it.parent }
            .takeWhile { it !is Block }
            .any { node -> node.parent?.let { cache.getOrPut(it) { OpenTags() }.isOpenBefore(node) } == true }
    }

    /**
     * The HTML tags opened and not yet closed among one parent's children, counted per tag name (so
     * `</a><a href=…>` is still open), up to the last child asked about. Text is visited in document
     * order, so each child is counted once per render and a long paragraph costs linear time, not
     * quadratic. Kept in the render's own props, which Markwon makes new for every render.
     */
    private class OpenTags {
        private var countedUpTo: Node? = null
        private val open = HashMap<String, Int>()

        fun isOpenBefore(node: Node): Boolean {
            var next = countedUpTo?.next ?: node.parent.firstChild
            while (next != null && next !== node) {
                count(next)
                next = next.next
            }
            if (next == null) return recountBefore(node)
            countedUpTo = node.previous
            return open.values.any { it > 0 }
        }

        /** Asked about an earlier child than last time: start again from the first child. */
        private fun recountBefore(node: Node): Boolean {
            open.clear()
            countedUpTo = null
            generateSequence(node.parent.firstChild) { it.next }.takeWhile { it !== node }.forEach(::count)
            countedUpTo = node.previous
            return open.values.any { it > 0 }
        }

        /** A self-closing `<a id=…/>` opens nothing; a stray closing tag never takes a count below zero. */
        private fun count(node: Node) {
            val html = node as? HtmlInline ?: return
            val tag = HTML_TAG.find(html.literal) ?: return
            val opening = tag.groupValues[1].isEmpty()
            if (opening && html.literal.trimEnd().endsWith("/>")) return
            val name = tag.groupValues[2].lowercase()
            open[name] = ((open[name] ?: 0) + if (opening) 1 else -1).coerceAtLeast(0)
        }
    }

    /**
     * Linkify runs per run of non-space characters (an address holds no space), and never on a run
     * over [MAX_ADDRESS_CHARS]: its web pattern overflows the stack on a very long unspaced run
     * (`https://` and 200,000 more characters, measured), and render must never crash (Safeguard 3).
     */
    private fun linkify(visitor: MarkwonVisitor, literal: String, start: Int) {
        val factory = visitor.configuration().spansFactory().get(Link::class.java) ?: return
        for (run in NON_SPACE_RUN.findAll(literal)) {
            for ((range, destination) in addressesIn(run.value)) {
                val runStart = start + run.range.first
                setLink(visitor, factory, destination, runStart + range.first, runStart + range.last + 1)
            }
        }
    }

    /** Each address in [run] as (range in [run], destination); a web one only if written with a scheme or `www.`. */
    private fun addressesIn(run: String): List<Pair<IntRange, String>> {
        if (run.length > MAX_ADDRESS_CHARS || !mayHoldAddress(run)) return emptyList()
        val found = SpannableStringBuilder(run)
        if (!Linkify.addLinks(found, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES)) return emptyList()
        return found.getSpans(0, found.length, URLSpan::class.java)
            .map { (found.getSpanStart(it) until found.getSpanEnd(it)) to it.url }
            .filter { (range, url) -> url.startsWith(MAILTO) || SCHEME_OR_WWW.containsMatchIn(run.substring(range)) }
    }

    private fun setLink(visitor: MarkwonVisitor, factory: SpanFactory, destination: String, from: Int, to: Int) {
        CoreProps.LINK_DESTINATION.set(visitor.renderProps(), destination)
        val spans = factory.getSpans(visitor.configuration(), visitor.renderProps())
        SpannableBuilder.setSpans(visitor.builder(), spans, from, to)
    }

    private companion object {
        const val MAILTO = "mailto:"
        private val OPEN_TAGS: Prop<HashMap<Node, OpenTags>> = Prop.of("pilcrow.bareUrl.openTags")

        /** Longer than any address worth linking; short enough for Linkify's patterns to stay safe. */
        const val MAX_ADDRESS_CHARS = 2_048
        val NON_SPACE_RUN = Regex("\\S+")

        /** The address as written must start with a scheme or `www.`, so `README.md` stays text. */
        val SCHEME_OR_WWW = Regex("^(https?://|www\\.)", RegexOption.IGNORE_CASE)

        /** An opening (group 1 empty) or closing (`/`) HTML `<a>`, `<code>` or `<kbd>`; group 2 is the name. */
        val HTML_TAG = Regex("^<(/?)(a|code|kbd)(?=[\\s>/])", RegexOption.IGNORE_CASE)

        /** A cheap pre-check, so Linkify's patterns never run over prose that cannot hold an address. */
        fun mayHoldAddress(text: String): Boolean =
            text.contains("://") || text.contains("www.", ignoreCase = true) || text.contains('@')
    }
}
