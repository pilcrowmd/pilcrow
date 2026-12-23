// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.CalloutBlock
import com.pilcrowmd.domain.markdown.DeepStack
import com.pilcrowmd.domain.markdown.EmojiShortcode
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.TextTally
import com.pilcrowmd.domain.markdown.TooDeepDocument
import com.pilcrowmd.domain.markdown.isFrontmatter
import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.domain.model.RenderMode
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.node.Block
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text

/**
 * Counts the open document for the Statistics dialog (issue #51). Blocking and CPU-bound: the caller
 * runs it off the main thread.
 *
 * Markdown is counted as Read mode shows it, on the reader's own parse with the post-parse passes but
 * WITHOUT the splits that cut long paragraphs, code blocks and tables into pieces (the PDF's tree,
 * `ReaderTree`): a cut word would count twice and a split table repeats its header. Counted: text, link
 * text, picture descriptions, inline code and code blocks, table cells, custom callout titles, footnote
 * text, the text inside HTML. Not counted: Markdown signs, link addresses, HTML tags and comments,
 * footnote markers, callout markers and front matter. A formula is no words; its characters add to the
 * reading time ([DocumentStats.readingWords]).
 *
 * A document Read mode shows as plain text (a `.txt` shown plain, too large, too deep, or a parse that
 * fails) is counted as written, with no Headings; so is Markdown over [MARKDOWN_LIMIT_CHARS], in Read and
 * Edit alike ([DocumentStats.tooLargeForMarkdown]).
 *
 * @param parse the reader's parse (production: `MarkwonRenderer.parseForReader`).
 * @param showsAsPlain `PrepareReaderModelUseCase.showsAsPlain`, so the two never disagree.
 * @param formula the source of a formula node of [parse]'s tree, inline or display, without delimiters;
 *   null for any other node.
 * @param inlineSource how a callout title reads an inline node ([ReaderDocument.transform]).
 */
class CountDocumentStatsUseCase(
    private val parse: (String) -> Node,
    private val showsAsPlain: (String, RenderMode) -> Boolean,
    private val formula: (Node) -> String? = { null },
    private val inlineSource: (Node) -> String? = { null },
    private val markdownLimitChars: Int = MARKDOWN_LIMIT_CHARS,
) {

    /** The counts for [content] in [renderMode], or null when [keepGoing] said stop first. */
    // Safeguard 3: a parse that fails counts the text as written, as the reader shows it then.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    fun count(content: String, renderMode: RenderMode, keepGoing: () -> Boolean = { true }): DocumentStats? {
        if (showsAsPlain(content, renderMode)) return plain(content, keepGoing)
        // A second whole-document tree beside the reader's is what ran large files out of memory (search
        // stopped making one), and Edit mode has no reader tree to count on: over the limit, both modes
        // count the text as written, and the dialog says why.
        if (content.length > markdownLimitChars) return plain(content, keepGoing)?.copy(tooLargeForMarkdown = true)
        return try {
            DeepStack.run {
                val parsed = parse(content)
                if (parsed is TooDeepDocument || !keepGoing()) return@run null
                val tree = ReaderDocument.transform(parsed, splitLongParagraphs = false, inlineSource = inlineSource)
                Walk(keepGoing).run(tree)?.let { it.copy(lines = lineCount(content)) }
            } ?: if (keepGoing()) plain(content, keepGoing) else null
        } catch (e: OutOfMemoryError) {
            plain(content, keepGoing)
        } catch (e: StackOverflowError) {
            plain(content, keepGoing)
        } catch (e: Exception) {
            plain(content, keepGoing)
        }
    }

    /** Plain text, counted as written: a paragraph is a run of lines that are not blank. */
    private fun plain(content: String, keepGoing: () -> Boolean): DocumentStats? {
        val tally = TextTally()
        var paragraphs = 0
        var inParagraph = false
        var start = 0
        while (start <= content.length && content.isNotEmpty()) {
            if (!keepGoing()) return null
            var end = start
            while (end < content.length && content[end] != '\n' && content[end] != '\r') end++
            val shown = tally.add(content.substring(start, end))
            if (shown && !inParagraph) paragraphs++
            inParagraph = shown
            start = end + if (content.startsWith("\r\n", end)) 2 else 1
        }
        return DocumentStats(
            words = tally.words,
            characters = tally.characters,
            charactersWithoutSpaces = tally.nonSpaceCharacters,
            paragraphs = paragraphs,
            lines = lineCount(content),
            headings = null,
            readingWords = tally.words,
        )
    }

    /** One walk over the reader's tree. */
    private inner class Walk(private val keepGoing: () -> Boolean) {
        private val tally = TextTally()
        private var paragraphs = 0
        private var headings = 0
        private var formulaChars = 0

        fun run(document: Node): DocumentStats? {
            var top = document.firstChild
            while (top != null) {
                if (!keepGoing()) return null
                block(top)
                top = top.next
            }
            if (!keepGoing()) return null
            return DocumentStats(
                words = tally.words,
                characters = tally.characters,
                charactersWithoutSpaces = tally.nonSpaceCharacters,
                paragraphs = paragraphs,
                lines = 0,
                headings = headings,
                readingWords = tally.words + formulaChars / DocumentStats.FORMULA_CHARS_PER_WORD,
            )
        }

        private fun block(node: Node) {
            val formulaSource = formula(node)
            when {
                formulaSource != null -> addFormula(formulaSource)
                node is Heading -> {
                    headings++
                    textBlock(node)
                }
                node is TableCell -> textBlock(node)
                node is CalloutBlock -> {
                    node.title?.let { tally.add(it) }
                    children(node)
                }
                // A paragraph, or any other block that holds text directly (a task list item).
                holdsText(node) -> if (textBlock(node)) paragraphs++
                else -> literal(node)?.let { tally.add(it) } ?: children(node)
            }
        }

        /**
         * Whether [node] holds inline text itself. A table's parts are not blocks in commonmark's tables
         * extension, so they are named here: each cell is a piece of its own, not one paragraph.
         */
        private fun holdsText(node: Node): Boolean {
            val first = node.firstChild ?: return false
            val tablePart = node is TableBlock || node is TableHead || node is TableBody || node is TableRow
            return first !is Block && !tablePart
        }

        /** The text of a block that keeps it as a literal: code (not front matter) and HTML; null for others. */
        private fun literal(node: Node): String? = when (node) {
            is FencedCodeBlock -> if (node.isFrontmatter()) "" else node.literal.orEmpty()
            is IndentedCodeBlock -> node.literal.orEmpty()
            // The reader draws HTML (HtmlPlugin): its text counts, its tags and comments do not.
            is HtmlBlock -> htmlText(node.literal.orEmpty())
            else -> null
        }

        private fun children(node: Node) {
            var child = node.firstChild
            // A long list or quote is one top-level block; a stop is seen inside it too.
            while (child != null && keepGoing()) {
                block(child)
                child = child.next
            }
        }

        /**
         * Counts the text [node] holds; any block inside it is counted as a block. Returns whether it
         * shows anything.
         */
        private fun textBlock(node: Node): Boolean {
            val text = StringBuilder()
            var shown = false
            var child = node.firstChild
            while (child != null) {
                if (child is Block) {
                    shown = tally.add(text.toString()) || shown
                    text.clear()
                    block(child)
                } else {
                    shown = inline(child, text) || shown
                }
                child = child.next
            }
            return tally.add(text.toString()) || shown
        }

        /** Appends what [node] shows as text to [text]. Returns whether it shows something that is not text. */
        private fun inline(node: Node, text: StringBuilder): Boolean {
            val formulaSource = formula(node)
            if (formulaSource != null) {
                addFormula(formulaSource)
                text.append('\n') // a word boundary that is no character
                return true
            }
            val literal = inlineLiteral(node)
            if (literal != null) {
                text.append(literal)
                return false
            }
            // Anything else shows its children: link text, a picture's description. An HTML tag and a
            // footnote marker have none.
            var shown = node is Image
            var child = node.firstChild
            while (child != null) {
                shown = inline(child, text) || shown
                child = child.next
            }
            return shown
        }

        private fun inlineLiteral(node: Node): String? = when (node) {
            // The reader draws `<br>` as a line break: a word boundary that is no character.
            is HtmlInline -> if (LINE_BREAK_TAG.matches(node.literal.orEmpty())) "\n" else null
            is Text -> node.literal
            is Code -> node.literal
            is SoftLineBreak -> " "
            is HardLineBreak -> "\n"
            is EmojiShortcode -> node.emoji
            else -> null
        }

        private fun addFormula(source: String) {
            formulaChars += source.codePoints().filter { !Character.isWhitespace(it) }.count().toInt()
        }
    }

    companion object {
        /**
         * Markdown longer than this is counted as written. Above it the count would be a second
         * whole-document tree beside the reader's; 1 M characters is above the 821 KB file the task
         * measured (0.7 s on an emulator) and far below the 5-10 MB where two trees ran out of memory.
         */
        const val MARKDOWN_LIMIT_CHARS = 1_000_000

        private val LINE_BREAK_TAG = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
        private val NAMED_ENTITIES = mapOf(
            "nbsp" to "\u00A0",
            "amp" to "&",
            "lt" to "<",
            "gt" to ">",
            "quot" to "\"",
            "apos" to "'",
        )

        /** [text] with its character references read as the reader shows them; an unknown name stays. */
        private fun decodeEntities(text: String): String = text.replace(ENTITY) { match ->
            val name = match.groupValues[1]
            when {
                name.startsWith("#x") || name.startsWith("#X") -> codePoint(name.substring(2).toIntOrNull(HEX))
                name.startsWith("#") -> codePoint(name.substring(1).toIntOrNull())
                else -> NAMED_ENTITIES[name]
            } ?: match.value
        }

        private fun codePoint(value: Int?): String? =
            value?.takeIf { Character.isValidCodePoint(it) && it != 0 }?.let { String(Character.toChars(it)) }

        private const val HEX = 16

        /**
         * The text of an HTML block without its tags and comments; a tag is a word boundary. One pass, so
         * a block of thousands of unclosed `<` costs no more than its length: a `<` with no `>` after
         * it is text, and so is everything after it.
         */
        fun htmlText(html: String): String {
            val text = StringBuilder(html.length)
            var i = 0
            var open = html.indexOf('<')
            while (open >= 0) {
                val close = if (opensTag(html, open)) tagEnd(html, open) else NOT_A_TAG
                when {
                    // `a < 5`: a `<` before a space or a digit opens nothing in HTML; it is shown.
                    close == NOT_A_TAG -> open = html.indexOf('<', open + 1)
                    close < 0 -> open = -1
                    else -> {
                        text.append(html, i, open).append('\n')
                        i = close + 1
                        open = html.indexOf('<', i)
                    }
                }
            }
            return decodeEntities(text.append(html, i, html.length).toString())
        }

        /** Whether the `<` at [open] starts a tag, an end tag, a comment or a declaration. */
        private fun opensTag(html: String, open: Int): Boolean {
            val next = html.getOrNull(open + 1) ?: return false
            return next in 'a'..'z' || next in 'A'..'Z' || next == '/' || next == '!' || next == '?'
        }

        private const val NOT_A_TAG = -2

        /** The last index of the tag or comment that opens at [open]; -1 when it never closes. */
        private fun tagEnd(html: String, open: Int): Int = if (html.startsWith(COMMENT_OPEN, open)) {
            val close = html.indexOf(COMMENT_CLOSE, open + COMMENT_OPEN.length)
            if (close < 0) -1 else close + COMMENT_CLOSE.length - 1
        } else {
            html.indexOf('>', open + 1)
        }

        private const val COMMENT_OPEN = "<!--"
        private const val COMMENT_CLOSE = "-->"

        /** The file's lines as Edit mode numbers them (`\n`, `\r\n` or `\r` ends one); none in an empty file. */
        fun lineCount(content: String): Int {
            if (content.isEmpty()) return 0
            var lines = 1
            for (i in content.indices) {
                val c = content[i]
                if (c == '\n' || c == '\r' && content.getOrNull(i + 1) != '\n') lines++
            }
            return lines
        }
    }
}
