// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.BlockQuoteContinuation
import com.pilcrowmd.domain.markdown.CalloutBlock
import com.pilcrowmd.domain.markdown.CalloutContinuation
import com.pilcrowmd.domain.markdown.CellEllipsis
import com.pilcrowmd.domain.markdown.CodeBlockPiece
import com.pilcrowmd.domain.markdown.Details
import com.pilcrowmd.domain.markdown.EmojiShortcode
import com.pilcrowmd.domain.markdown.EmojiShortcodeMatch
import com.pilcrowmd.domain.markdown.EmojiShortcodes
import com.pilcrowmd.domain.markdown.FenceLines
import com.pilcrowmd.domain.markdown.FootnoteReference
import com.pilcrowmd.domain.markdown.InlineMathDelimiters
import com.pilcrowmd.domain.markdown.LinkMarkup
import com.pilcrowmd.domain.markdown.ListContinuationItem
import com.pilcrowmd.domain.markdown.MERMAID_LANGUAGE
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.markdown.SourceAlignment
import com.pilcrowmd.domain.markdown.fenceLanguage
import com.pilcrowmd.domain.markdown.isFrontmatter
import com.pilcrowmd.domain.model.SearchMatches
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.internal.util.Escaping
import org.commonmark.node.Block
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text

/**
 * UseCase for searching markdown content and finding matches.
 * Searches the reader's OWN blocks — the `ReaderModel`'s, which the MarkwonAdapter paints — so it never
 * parses the document a second time (large-documents spec, Rule 1): two whole-document trees at once
 * were what ran a 5 MB file out of memory (S8-A93).
 * Stateless; encapsulates the search logic extracted from MarkdownViewModel.
 *
 * Matches are found in **rendered/visible-text space**, not raw source. Each top-level block
 * is searched over its *assembled* visible text — the same concatenated string Markwon puts in the
 * block's TextView — so a hit's per-block occurrence ordinal lines up exactly with what the highlighter
 * paints and the scroll resolver walks. This means:
 *  - hits inside non-rendered syntax (link/image destinations, image alt text) never count — they
 *    were phantom matches that could be neither highlighted nor scrolled to;
 *  - a query straddling two inline nodes of different styling (`**fre**e` → "free") DOES count, because
 *    the assembled text is concatenated exactly as the TextView is;
 *  - soft/hard line breaks are assembled as the space / newline Markwon renders, so a multi-word query
 *    spanning a break is found identically on both sides.
 * Each match keeps an exact raw-source [com.pilcrowmd.domain.model.SearchMatch.startIndex]
 * (reconstructed during assembly) for the editor's select-and-reveal, since commonmark-java 0.13.0
 * carries no source spans.
 *
 * At most `limit` matches are kept, in document order, and the scan stops there ([SearchMatches.capped]).
 *
 * [words] must be the ones the renderer was built with: a callout without a title of its own, and a
 * `<details>` without a summary, paint them, so they are searchable text.
 *
 * [emoji] must be the instance the renderer was built with (M-247): a `:shortcode:` the reader paints
 * as an emoji is modelled as that emoji, so its letters are not a match, and one it leaves literal
 * is modelled literally.
 *
 * [formulaSource] says which nodes of the reader's tree are a formula drawn as a picture, by giving their
 * source without its signs (production: the reader's maths nodes), and null for any other node. A formula
 * paints no searchable text, and only those nodes are formulas: all other text is found, whatever `$`,
 * `\(` or `\[` it holds (S8-A181, S8-A185). Without it (a tree that has no maths nodes) the raw text's
 * maths ranges alone say which text is a formula.
 */
class SearchMarkdownUseCase(
    private val words: ReaderWords,
    private val emoji: EmojiShortcodes = EmojiShortcodes.NONE,
    private val formulaSource: ((Node) -> String?)? = null,
) {

    /**
     * Find the search matches in [blocks], the reader's top-level blocks for [content] (the adapter's
     * items, numbered as it numbers them). Case-insensitive; each match has the rendered matched text,
     * raw-source start index, adapter position (block), and per-block occurrence ordinal (for focused
     * highlighting). Stops after [limit] matches.
     *
     * [isCancelled] is asked once per block (and per table cell); once it says yes the scan stops there
     * and returns what it has, which the caller throws away (S8-A95: a scan the user typed past must
     * not keep its memory while the next one starts).
     */
    fun findSearchMatches(
        content: String,
        blocks: List<Node>,
        query: String,
        limit: Int = SearchMatches.MAX_MATCHES,
        isCancelled: () -> Boolean = { false },
    ): SearchMatches {
        if (query.isEmpty()) return SearchMatches.EMPTY
        return BlockScanner(content, query, words, emoji, formulaSource, SearchMatches.Builder(limit), isCancelled)
            .scan(blocks)
    }

    /**
     * Plain-mode search: matches over the literal chunk texts — the visible text IS the
     * source, so Markdown syntax is findable (`# alpha` matches). [chunkLiterals] must be the same
     * split of [content] the plain render uses (adapter position = chunk index), so raw start indices
     * are cumulative: a chunk cut at a line end is followed by the "\n" the cut dropped, one cut inside
     * a long line (S8-A61) by nothing. Case-insensitive and steps by ONE char (overlaps counted) — the
     * same rules as the markdown scan and the TextView highlighter, so counts and focus ordinals never
     * diverge. A match that runs over a cut inside a line belongs to the chunk it starts in, after
     * that chunk's own matches ([straddlingStarts]). Stops after [limit] matches, or at the next chunk
     * once [isCancelled] says yes.
     */
    fun findPlainSearchMatches(
        content: String,
        chunkLiterals: List<String>,
        query: String,
        limit: Int = SearchMatches.MAX_MATCHES,
        isCancelled: () -> Boolean = { false },
    ): SearchMatches {
        if (query.isEmpty()) return SearchMatches.EMPTY
        val matches = SearchMatches.Builder(limit)
        var chunkStart = 0
        for ((position, literal) in chunkLiterals.withIndex()) {
            if (matches.capped || isCancelled()) break
            var ordinal = 0
            fun add(index: Int) {
                matches.add(
                    content = content.substring(chunkStart + index, chunkStart + index + query.length),
                    startIndex = chunkStart + index,
                    adapterPosition = position,
                    occurrenceInBlock = ordinal++,
                )
            }
            var index = literal.indexOf(query, ignoreCase = true)
            while (index >= 0 && !matches.capped) {
                add(index)
                index = literal.indexOf(query, index + 1, ignoreCase = true)
            }
            val end = chunkStart + literal.length
            val next = chunkLiterals.getOrNull(position + 1)
            // A cut at a line end leaves that line's '\n' between the chunks; a cut inside a line, nothing.
            if (next != null && end < content.length && content[end] != '\n') {
                // A cut after a space is a word boundary: nothing runs on over it, as in the Markdown scan.
                if (literal.isNotEmpty() && !literal.last().isWhitespace()) {
                    straddlingStarts(literal, next, query).forEach(::add)
                }
                chunkStart = end
            } else {
                chunkStart = end + 1
            }
        }
        return matches.build()
    }

    /**
     * Walks the reader's blocks once, accumulating matches over each block's assembled visible text.
     * Holds the monotonic raw-source [cursor] and the running [matches] as fields so the per-block and
     * per-node helpers stay small.
     */
    // One helper per kind of node the reader paints in its own way; one field per input of the scan.
    @Suppress("TooManyFunctions", "LongParameterList")
    private class BlockScanner(
        private val content: String,
        private val query: String,
        private val words: ReaderWords,
        emoji: EmojiShortcodes,
        private val formulaSource: ((Node) -> String?)?,
        private val matches: SearchMatches.Builder,
        private val isCancelled: () -> Boolean,
    ) {
        // Never past the end (M-401): every miss advances it from wherever it is, so a cursor that
        // overran would hand later reads an offset outside the document.
        private var cursor = 0
            set(value) {
                field = value.coerceAtMost(content.length)
            }

        // The top-level block being scanned. The reader's blocks are detached from their Document,
        // so "top level" is known from here, not from a node's parent.
        private var topBlock: Node? = null

        // Whether the walk is currently inside a contiguous run of masked (formula) source, so the
        // run collapses to exactly ONE U+FFFC. This is per math RUN, not per node: a tree with no
        // inline-math processor (the parity parser's), so `$a **b** c$` arrives as three inline nodes (Text /
        // StrongEmphasis / Text) while the renderer paints one formula image. Scoped to the scanner
        // rather than to appendLiteral so a run that spans several nodes still yields one
        // placeholder — otherwise search models three images where the TextView paints one.
        // Reset at the start of every chunk, at an UNMASKED line break, and at an image; a MASKED
        // line break is interior to a multi-line display formula and keeps the run open.
        private var inMath = false

        // Where the fence of the code block being walked opens, also while its pieces are.
        private var fenceOpener: Int? = null

        // What inline HTML paints depends on the tags before it in the same render (block or cell).
        private var html = InlineHtmlPaint()

        // Raw-source positions that render as a LaTeX formula image, in a tree that has no formula nodes.
        // Their *latex source* is excluded from prose search text so math is never a match (it renders
        // as an image, not searchable text). The renderer's highlighter + scroll
        // skip the matching `JLatexAsyncDrawableSpan`s, so all three agree on the occurrence ordinals.
        // Kept as the formulas' ranges, not one flag per char (Rule 4: no document-size allocation).
        // Empty where the tree has the nodes: a range over other text is then one the parser did not take,
        // such as from a `$$` in one list item to one in the next (S8-A185).
        private val mathMask =
            MathMask(if (formulaSource == null) InlineMathDelimiters.mathRanges(content) else emptyList())

        // M-247: the `:shortcode:`s the renderer paints as emoji. Its processor only sees prose, so
        // only prose Text consults this.
        private val shortcodeIndex = ShortcodeIndex(content, emoji)

        fun scan(blocks: List<Node>): SearchMatches {
            // The paragraph just scanned, which the next block may continue (S8-A61), or the piece of
            // a code block, which the next piece continues where it cuts a long line (S8-A65).
            var previous: Chunk? = null
            var previousNode: Node? = null
            // Numbered as the adapter numbers its items: a link reference definition has none (M-214).
            for ((blockIndex, node) in blocks.withIndex()) {
                if (matches.capped || isCancelled()) break
                topBlock = node
                // occurrenceInBlock is per top-level block. A table renders as one TextView PER CELL, so
                // its ordinal threads across cells in row-major order — the exact order TableBlockEntry
                // paints and PreviewScroll walks; every other block is a single chunk.
                previous = if (node is TableBlock) {
                    val occurrence = Occurrence()
                    forEachCell(node) { cell ->
                        if (!isCancelled()) scanCell(cell, blockIndex, occurrence)
                    }
                    null
                } else {
                    val continues = continues(previousNode, node)
                    scanChunk(node, blockIndex, Occurrence(), previous.takeIf { continues })
                        .takeIf {
                            node is Paragraph ||
                                node is CodeBlockPiece ||
                                node is ListBlock ||
                                node is BlockQuote ||
                                node is CalloutBlock
                        }
                }
                previousNode = node
            }
            return matches.build()
        }

        /**
         * A block's (or table cell's) visible text, each char's raw offset, and whose matches they are.
         * [match] records the hit at [text] index `at` as the next of this block's occurrences.
         */
        private class Chunk(
            val text: String,
            val rawOffsets: IntList,
            val blockIndex: Int,
            val occurrence: Occurrence,
        ) {
            fun match(matches: SearchMatches.Builder, at: Int, shown: String) = matches.add(
                content = shown,
                startIndex = rawOffsets[at],
                adapterPosition = blockIndex,
                occurrenceInBlock = occurrence.next(),
            )

            /**
             * S8-A61: whether [next] is the following piece of the same run of text, cut by
             * [com.pilcrowmd.domain.markdown.ParagraphSplitter] in the middle of a word: its first char
             * comes straight after this one's last in the source, and that last char is not a space. A
             * cut at a space or a line break is a word boundary, and two real paragraphs always have a
             * line between them, so nothing else runs on.
             */
            fun runsInto(next: Chunk): Boolean =
                rawOffsets.last() + 1 == next.rawOffsets.first() && !text.last().isWhitespace()
        }

        /**
         * Assemble [root]'s visible text (the string Markwon renders into its TextView), then record
         * every case-insensitive occurrence of [query] in it. [occurrence] advances per hit (threaded
         * across a table's cells); the cursor advances so each hit keeps an exact raw start offset.
         * When [before], the paragraph just scanned, runs on into this one (S8-A61), the matches that
         * start in it and end here are recorded first, as [before]'s, after its own. Returns the chunk,
         * or null when the block paints no text.
         */
        private fun scanChunk(root: Node, blockIndex: Int, occurrence: Occurrence, before: Chunk?): Chunk? {
            val sb = StringBuilder()
            val rawOffsets = IntList()
            inMath = false // each chunk (block, or table cell) starts outside any math run
            html = InlineHtmlPaint()
            appendVisible(root, sb, rawOffsets)
            val text = sb.toString()
            if (text.isEmpty()) return null
            val chunk = Chunk(text, rawOffsets, blockIndex, occurrence)
            if (before != null && before.runsInto(chunk)) {
                for (at in straddlingStarts(before.text, text, query)) {
                    before.match(matches, at, (before.text.substring(at) + text).substring(0, query.length))
                }
            }
            findMatches(text, rawOffsets, blockIndex, occurrence)
            return chunk
        }

        // S8-A96: one buffer pair for every table cell. A cell is never `before` and its chunk is never
        // kept, so the buffers can be cleared per cell; a big table no longer leaves a StringBuilder, an
        // IntList, a String and a Chunk of garbage behind per cell.
        private val cellText = StringBuilder()
        private val cellOffsets = IntList()

        /** [scanChunk] for one table cell, assembled into the shared cell buffers. */
        private fun scanCell(cell: Node, blockIndex: Int, occurrence: Occurrence) {
            cellText.setLength(0)
            cellOffsets.clear()
            inMath = false
            html = InlineHtmlPaint()
            appendVisible(cell, cellText, cellOffsets)
            findMatches(cellText, cellOffsets, blockIndex, occurrence)
        }

        /** Record every case-insensitive occurrence of [query] in [text] as the next of [occurrence]. */
        private fun findMatches(text: CharSequence, rawOffsets: IntList, blockIndex: Int, occurrence: Occurrence) {
            var from = 0
            while (!matches.capped) {
                val idx = text.indexOf(query, from, ignoreCase = true)
                if (idx < 0) break
                matches.add(
                    content = text.substring(idx, idx + query.length),
                    startIndex = rawOffsets[idx],
                    adapterPosition = blockIndex,
                    occurrenceInBlock = occurrence.next(),
                )
                from = idx + 1 // step by 1 so self-overlapping queries ("aa" in "aaa") are all found
            }
        }

        /**
         * Append [node]'s visible contribution to [sb], pushing the raw-source offset of each appended
         * char to [offsets] in lockstep. Mirrors Markwon's default TextView rendering:
         *  - text / inline code / fenced+indented code / block HTML → their literal text;
         *  - inline HTML → only what it paints, never its markup (see [InlineHtmlPaint]);
         *  - soft break → a space, hard break → a newline (what Markwon draws);
         *  - image → nothing (its alt text is not painted; counting it would be a phantom match);
         *  - anything else → recurse (paragraphs, headings, links, emphasis, table cells…).
         * Link/image *destinations* are node properties, never visited, so they never count.
         */
        // One flat dispatch on the node type: each `is X ->` arm counts as a branch and none nests.
        // M-33's HtmlInline if/else and M-228's fence check took it past detekt's limit.
        @Suppress("CyclomaticComplexMethod")
        private fun appendVisible(node: Node, sb: StringBuilder, offsets: IntList) {
            when (node) {
                // Alt text is not rendered into the TextView.
                is Image -> passImage(node)
                is Link -> appendLink(node, sb, offsets)
                // S8-A61: a capped cell's "…" stands where its dropped text is. S8-A62: the cursor goes
                // on to the cell's end in the source, since the dropped text's markup has no length here.
                is CellEllipsis -> {
                    inMath = false
                    sb.append(node.literal)
                    offsets.add(cursor)
                    cursor = cellEnd(content, cursor)
                }
                // Prose Text is the only place `$…$`/`$$…$$` are parsed into math by the renderer, so
                // it always skips math. Code and inline HTML render `$` literally and stay searchable,
                // unless the whole node sits inside a formula (M-33): then it is part of the image.
                is Text -> {
                    val autolink = shortcodeIndex.isAutolinkText(node, locate(node.literal, Source.TEXT))
                    val kind = if (autolink) Source.AUTOLINK_TEXT else Source.TEXT
                    appendLiteral(node.literal, sb, offsets, kind, skipMath = true)
                }
                is Code -> {
                    val opensInMath = formulaSource == null &&
                        codeOpensInMath(content, mathMask, locate(node.literal, Source.CODE_SPAN))
                    appendLiteral(node.literal, sb, offsets, Source.CODE_SPAN, skipMath = opensInMath)
                }
                // A top-level Mermaid fence is drawn as a picture, so its source is not on screen (M-228).
                // One left inside a quote, or first in its list item (the reader lifts any other out of its list
                // into a top-level block, S8-A167), is painted as text inside that block, so it still counts, and so
                // does a piece of a fence cut for being too long to draw (S8-A31): that is shown as source.
                is FencedCodeBlock -> {
                    passOpeningFence(node)
                    if (isDrawnAsPicture(node, topLevel = node === topBlock)) {
                        cursor = placeLiteral(content, node.literal, cursor, Source.CODE_BLOCK).end
                    } else {
                        appendLiteral(node.literal, sb, offsets, Source.CODE_BLOCK)
                    }
                    passClosingFence(node)
                }
                is IndentedCodeBlock -> appendLiteral(node.literal, sb, offsets, Source.CODE_BLOCK)
                is HtmlBlock -> appendHtmlBlock(node, sb, offsets)
                // M-161: a callout paints its title where its marker was, then its content. M-227 /
                // M-251: the title is its own when it has one, and nothing else on the header line is
                // painted (fold sign, `!!!` type and quotes, `:::` type), so the cursor skips the whole
                // line: a body that repeats the title must not be placed inside it.
                is CalloutContinuation -> appendChildren(node, sb, offsets)
                is CalloutBlock -> {
                    appendAnchored(node.paintedTitle(words) + "\n", node.marker, sb, offsets)
                    cursor = lineEnd(content, cursor)
                    appendChildren(node, sb, offsets)
                }
                // M-33: a tag opens with '<' and a formula with '$', so the tag is inside a formula
                // exactly when its first character is, and then joins the formula's placeholder.
                is HtmlInline -> if (formulaSource == null && mathMask.contains(locate(node.literal))) {
                    appendLiteral(node.literal, sb, offsets, skipMath = true)
                } else {
                    appendAnchored(html.paint(node.literal, sb), node.literal, sb, offsets)
                }
                // A resolved footnote marker paints its ORDINAL, so that is what search must see —
                // appending nothing would under-model the block, and appending the raw `[^label]`
                // would count text the TextView never draws (the phantom-match class removed).
                is FootnoteReference -> appendFootnoteMarker(node, sb, offsets)
                // The reader's own tree (Rule 1) has nodes the parity parser does not make: a `:name:`
                // it paints as an emoji, and a formula drawn as a picture.
                // The emoji it paints, anchored on the opening `:`, as one found in a Text is (appendLiteral).
                is EmojiShortcode -> appendAnchored(node.emoji, ":" + node.alias + ":", sb, offsets)
                is SoftLineBreak -> appendBreak(' ', sb, offsets)
                is HardLineBreak -> appendBreak('\n', sb, offsets)
                else -> {
                    val formula = formulaSource?.invoke(node)
                    if (formula == null) {
                        appendChildren(node, sb, offsets)
                    } else {
                        appendFormula(node, formula, sb, offsets)
                    }
                }
            }
        }

        /**
         * A formula node of the reader's tree, with its [source]. It paints one picture, so it joins the
         * maths run as one U+FFFC, as the masked source of the same formula does in a tree without maths
         * nodes; then the cursor goes past the formula's place in the content.
         */
        private fun appendFormula(node: Node, source: String, sb: StringBuilder, offsets: IntList) {
            val range = locateFormula(source, isBlock = node is Block)
            if (!inMath) {
                sb.append('\uFFFC')
                offsets.add(range?.first ?: cursor)
                inMath = true
            }
            if (range != null) cursor = range.last + 1
        }

        /**
         * Where the formula with this [source] stands: the first one from the cursor that holds exactly this
         * text (S8-A209). Null when none does; then the cursor stays, and the next literal is placed from it.
         */
        private fun locateFormula(source: String, isBlock: Boolean): IntRange? {
            for (at in cursor..minOf(cursor + LOOKAHEAD, content.lastIndex)) {
                val range = if (isBlock && content[at] == '$') {
                    InlineMathDelimiters.fencedAt(content, at, source)
                } else {
                    InlineMathDelimiters.mathAt(content, at)?.takeIf { InlineMathDelimiters.holds(content, it, source) }
                }
                if (range != null) return range
            }
            return null
        }

        // S8-A209: the walk steps over what the reader does not paint. The next text is looked for from the
        // cursor on, so left before an address, a picture or a diagram it would be found inside that.

        private fun appendLink(link: Link, sb: StringBuilder, offsets: IntList) {
            if (link.firstChild == null) passSign("[")
            appendChildren(link, sb, offsets)
            cursor = LinkMarkup.afterText(content, cursor, link.destination)
        }

        private fun passSign(sign: String): Boolean {
            val start = SourceAlignment.verbatim(content, sign, cursor, LOOKAHEAD) ?: return false
            cursor = start + sign.length
            return true
        }

        /** Past a whole `![alt](address)`. The alt text is walked as any text is, into nothing. */
        private fun passImage(image: Image) {
            if (passSign("![")) {
                val htmlAround = html
                html = InlineHtmlPaint()
                appendChildren(image, StringBuilder(), IntList())
                cursor = LinkMarkup.afterText(content, cursor, image.destination)
                html = htmlAround
            }
            inMath = false // or two formulas with only a picture between them would be one placeholder
        }

        /**
         * Past the line that opens the fenced code [block], so its language is not taken for its first line. A
         * fence with another language after it is not this block's: it closed the block before.
         */
        private fun passOpeningFence(block: FencedCodeBlock) {
            if (block is CodeBlockPiece && !block.isFirst) return
            val fence = block.fenceChar.toString().repeat(block.fenceLength)
            fenceOpener = null
            val limit = cursor + LOOKAHEAD
            var from = cursor
            while (from <= limit) {
                val start = SourceAlignment.verbatim(content, fence, from, limit - from) ?: return
                val next = minOf(lineEnd(content, start) + 1, content.length)
                val info = content.substring(start + fence.length, next)
                if (FenceLines.mayOpen(content, start) && isInfo(block, info)) {
                    fenceOpener = start
                    cursor = next
                    return
                }
                from = next
            }
        }

        /** Whether [info] is what stands after [block]'s opening signs. Frontmatter's `yaml` is not in the note. */
        private fun isInfo(block: FencedCodeBlock, info: String): Boolean =
            Escaping.unescapeString(info.trim()) == if (block.isFrontmatter()) "" else block.info.orEmpty()

        /** Past the line that closes [block], whose opening one was passed. */
        private fun passClosingFence(block: FencedCodeBlock) {
            if (block is CodeBlockPiece && !block.isLast) return
            fenceOpener?.let { FenceLines.closingEnd(content, it, cursor) }?.let { cursor = it }
        }

        /**
         * M-28: two blocks inside one container (the paragraphs of a quote, the items of a list) are
         * painted on separate lines, so a '\n' goes between them. Without it `> one` / `> two` was
         * modelled as "onetwo" and a query straddling the join counted a match nothing paints. The
         * separator consumes no source: it is anchored at the cursor, which does not move. A query is
         * a single line, so the '\n' can only remove such straddling matches, never add one.
         */
        private fun appendChildren(node: Node, sb: StringBuilder, offsets: IntList) {
            var child = node.firstChild
            while (child != null) {
                if (child is Block && child.previous != null) {
                    inMath = false
                    sb.append('\n')
                    offsets.add(cursor)
                }
                appendVisible(child, sb, offsets)
                child = child.next
            }
        }

        /**
         * M-161: a `<details>` header paints its summary (and any body text in the same block) instead
         * of the raw tags, and a lone `</details>` paints nothing. Everything else keeps the literal.
         */
        private fun appendHtmlBlock(node: HtmlBlock, sb: StringBuilder, offsets: IntList) {
            val header = Details.parseHeader(node.literal, words.detailsSummary)
            when {
                header != null -> {
                    val painted = if (header.inlineBody.isEmpty()) {
                        header.summary
                    } else {
                        header.summary + "\n" +
                            header.inlineBody
                    }
                    appendAnchored(painted, node.literal, sb, offsets, Source.HTML_BLOCK)
                }
                // Nothing painted; only the cursor moves past the tag.
                Details.isCloseBlock(node.literal) ->
                    cursor = placeLiteral(content, node.literal, cursor, Source.HTML_BLOCK).end
                else -> appendLiteral(node.literal, sb, offsets, Source.HTML_BLOCK)
            }
        }

        /**
         * Append [painted] — text the renderer draws in place of [source] — with every character
         * anchored on [source]'s raw start, then move the cursor past [source]. The same anchoring
         * [appendFootnoteMarker] uses: painted characters that have no source position of their own.
         */
        private fun appendAnchored(
            painted: String,
            source: String,
            sb: StringBuilder,
            offsets: IntList,
            kind: Source = Source.VERBATIM,
        ) {
            val placed = placeLiteral(content, source, cursor, kind)
            inMath = false
            for (char in painted) {
                sb.append(char)
                offsets.add(placed.start)
            }
            cursor = placed.end
        }

        private fun locate(source: String, kind: Source = Source.VERBATIM): Int =
            placeLiteral(content, source, cursor, kind).start

        /**
         * Append [literal] verbatim, locating its real raw-source offset forward from the cursor (see
         * [placeLiteral]; [kind] says what the parser may have changed in it). When [skipMath], a char
         * whose raw position renders as a LaTeX formula image is omitted from the searchable text (the
         * cursor still advances past it, keeping later offsets aligned). In prose [Source.TEXT], a
         * `:name:` the renderer paints as an emoji is modelled as that emoji.
         */
        private fun appendLiteral(
            literal: String,
            sb: StringBuilder,
            offsets: IntList,
            kind: Source = Source.VERBATIM,
            skipMath: Boolean = false,
        ) {
            if (literal.isEmpty()) return
            val placed = placeLiteral(content, literal, cursor, kind)
            val base = placed.start
            // M-247: where each char sits in the source, when a shortcode could be among them.
            val shortcodeRaws = if (kind == Source.TEXT) shortcodeIndex.offsets(literal, placed, cursor) else null
            val raws = shortcodeRaws ?: placed.raws
            var k = 0
            while (k < literal.length) {
                // A missed literal is placed from the cursor, so near the end it can run past it (M-401).
                val raw = raws?.get(k) ?: minOf(base + k, content.length)
                val shortcode = shortcodeRaws?.let { shortcodeIndex.at(raw, room = literal.length - k) }
                if (skipMath && mathMask.contains(raw)) {
                    // Replace each contiguous math run with ONE U+FFFC (object replacement char) so the
                    // text around a formula doesn't merge into a phantom word (`foo$x$bar` stays
                    // `foo<FFFC>bar`, never `foobar`). U+FFFC never appears in a user query → unmatchable.
                    if (!inMath) {
                        sb.append('\uFFFC')
                        offsets.add(raw)
                        inMath = true
                    }
                } else if (shortcode != null) {
                    // The emoji it paints, every char anchored on the opening `:` as a footnote
                    // marker's digits are (appendFootnoteMarker); then on past the closing `:`.
                    inMath = false
                    for (char in shortcode.emoji) {
                        sb.append(char)
                        offsets.add(raw)
                    }
                    k += shortcode.range.last - shortcode.range.first
                } else {
                    inMath = false
                    sb.append(literal[k])
                    offsets.add(raw)
                }
                k++
            }
            cursor = raws?.get(literal.length) ?: (base + literal.length)
        }

        /**
         * Append the ordinal a [FootnoteReference] paints, anchored on the raw `[` of its
         * `[^label]` source.
         *
         * Two rules, both load-bearing:
         *  - **every emitted character anchors at the same `[` offset.** A two-digit ordinal must not
         *    fabricate offsets for source positions that draw no separate glyph — the same anchoring
         *    the math `U+FFFC` already uses.
         *  - **the cursor advances past the closing `]`.** The marker replaced source the walk would
         *    otherwise never consume, so without this the next literal's bounded forward search has to
         *    bridge the marker and could snap to a duplicate substring beyond it.
         *
         * A marker inside a formula contributes nothing: the surrounding math run already collapses to
         * one `U+FFFC`, and adding digits there would make a formula's interior searchable.
         */
        private fun appendFootnoteMarker(node: FootnoteReference, sb: StringBuilder, offsets: IntList) {
            val source = "[^" + node.label + "]"
            val base = SourceAlignment.verbatim(content, source, cursor, LOOKAHEAD) ?: cursor
            if (mathMask.contains(base)) {
                cursor = base + source.length
                return
            }
            inMath = false
            for (digit in node.ordinal.toString()) {
                sb.append(digit)
                offsets.add(base)
            }
            cursor = base + source.length
        }

        /**
         * Append the single whitespace char [rendered] for a line-break node, anchored at the raw `\n`
         * — unless that newline is itself inside a formula, in which case it belongs to the math run.
         *
         * Both branches matter. An **unmasked** newline ends the run: inline `$…$` is single-line, so a
         * formula closing line 1 and another opening line 2 are two runs and must not merge. A
         * **masked** newline is interior to a multi-line display `$$…$$` block (its range spans
         * newlines), which the renderer paints as ONE image — so the break is part of the run, not
         * searchable whitespace. Appending it unconditionally would both split the placeholder and
         * make the formula's interior line breaks findable, a phantom hit that can be neither
         * highlighted nor scrolled to.
         */
        private fun appendBreak(rendered: Char, sb: StringBuilder, offsets: IntList) {
            // Same bounded search as appendLiteral: a far-away `\n` must not pull the cursor forward.
            val base = SourceAlignment.verbatim(content, "\n", cursor, LOOKAHEAD) ?: cursor
            if (mathMask.contains(base)) {
                if (!inMath) {
                    sb.append('\uFFFC')
                    offsets.add(base)
                    inMath = true
                }
            } else {
                inMath = false
                sb.append(rendered)
                offsets.add(base)
            }
            cursor = base + 1
        }
    }

    /**
     * M-247: the `:shortcode:`s of one document that the renderer paints as emoji, keyed by the raw
     * offset of the opening `:`, and where a prose literal's characters sit in the source.
     */
    private class ShortcodeIndex(private val content: String, emoji: EmojiShortcodes) {
        private val byStart: Map<Int, EmojiShortcodeMatch> = emoji.ranges(content).associateBy { it.range.first }

        /**
         * The raw offset of each char of [literal] plus one past its end, or null when no shortcode can
         * be in it. A verbatim literal starts at its [placed] start; one with an escape or entity in it
         * (`\:`, `&amp;`) is aligned char by char, so an escaped `:` never opens one.
         */
        fun offsets(literal: String, placed: Placed, cursor: Int): IntArray? = when {
            byStart.isEmpty() || ':' !in literal -> null
            placed.raws != null -> placed.raws
            placed.verbatim -> IntArray(literal.length + 1) { placed.start + it }
            else -> SourceAlignment.align(content, literal, cursor, LOOKAHEAD)
        }

        /** The shortcode opening at [raw], when all of it lies within the [room] chars left in the literal. */
        fun at(raw: Int, room: Int): EmojiShortcodeMatch? =
            byStart[raw]?.takeIf { it.range.last - it.range.first < room }

        /**
         * An autolink's `<url>` is consumed whole by the renderer's autolink processor, so a `:name:` in
         * it stays literal there. Its text, located at [at], is the only [Text] that directly follows `<`.
         */
        fun isAutolinkText(node: Text, at: Int): Boolean =
            node.parent is Link && at in 1..content.length && content[at - 1] == '<'
    }

    /** Per-block occurrence counter; [next] returns the current ordinal then advances. */
    private class Occurrence(private var value: Int = 0) {
        fun next(): Int = value++
    }
}

/**
 * S8-A61: where a case-insensitive [query] starts in the last chars of [before] and runs on into
 * [after], two pieces of one line the reader shows as separate blocks: offsets into [before], in
 * order. Stepping by one char, like every other scan here, so overlapping matches all count.
 */
internal fun straddlingStarts(before: String, after: String, query: String): List<Int> {
    val keep = query.length - 1
    if (keep <= 0) return emptyList()
    val tailStart = maxOf(0, before.length - keep)
    val joined = before.substring(tailStart) + after.take(keep)
    val starts = ArrayList<Int>()
    var index = joined.indexOf(query, ignoreCase = true)
    while (index >= 0 && tailStart + index < before.length) {
        starts += tailStart + index
        index = joined.indexOf(query, index + 1, ignoreCase = true)
    }
    return starts
}

// Forward window for locating a literal's raw-source offset from the monotonic cursor. Large
// enough to span a normal block (paragraph/cell/most code), small enough to cap a pathological
// false match (an escape/entity literal) so it can't cascade across the document. Mirrors the
// bound the previous block-offset locator used.
private const val LOOKAHEAD = 4096

/**
 * M-33: whether the inline code span whose text starts at [codeStart] lies inside a formula, decided
 * by its OPENING backtick, not by its characters. `$b `c` d$` paints one formula, so its code is part
 * of the image; `` `$x$` `` paints the code literally, and its `$x$` must stay searchable even though
 * the raw-source math scan behind [mathMask], which knows nothing of code spans, marks those
 * characters as maths. The code's text excludes the backticks and the one space each side may carry,
 * so step back over those spaces to the backtick.
 */
internal fun codeOpensInMath(content: String, mathMask: MathMask, codeStart: Int): Boolean {
    var pos = minOf(codeStart, content.length) - 1
    while (pos >= 0 && content[pos] == ' ') pos--
    return pos >= 0 && content[pos] == '`' && mathMask.contains(pos)
}

/** What the parser may have changed in a literal, so where to look for it in the source (M-401). */
private enum class Source {
    /** Copied unchanged: inline HTML, markers. */
    VERBATIM,

    /** A code block: the signs and spaces of its quote or list item are off its lines, and a line may be cut. */
    CODE_BLOCK,

    /** An HTML block: as code, with whole lines only. */
    HTML_BLOCK,

    /** Prose [Text]: escapes and entities are decoded, and `:name:`s may paint as emoji. */
    TEXT,

    /** An autolink's [Text]: placed as [TEXT], but the renderer leaves its `:name:`s literal. */
    AUTOLINK_TEXT,

    /** An inline [Code] span: line breaks become spaces. */
    CODE_SPAN,
}

/** A literal's raw [start] and [end], and each char's raw offset when they are not simply consecutive. */
private class Placed(val start: Int, val end: Int, val raws: IntArray?, val verbatim: Boolean)

/**
 * Where [literal] starts in [content], searching forward from [cursor]. Bounded: a match is accepted
 * only within LOOKAHEAD of the cursor. A literal that isn't verbatim near its true position must NOT
 * snap to a distant identical string — that would corrupt every later offset in the block. On a miss,
 * fall back to the cursor so the rare offset is approximate but the walk never derails.
 *
 * M-401: a literal the parser changed (a [Source.TEXT]'s `&lt;` → `<` or `\*` → `*`, a
 * [Source.CODE_SPAN]'s line break → space) can also occur verbatim further on, and snapping to that
 * copy pushed the cursor past its real source, then past the end of the document. Its real start is
 * the first one from the cursor whose source produces it, so that is tried first.
 */
private fun placeLiteral(content: String, literal: String, cursor: Int, kind: Source): Placed {
    val isBlock = kind == Source.CODE_BLOCK || kind == Source.HTML_BLOCK
    if (isBlock && !content.startsWith(literal, cursor)) {
        // Line by line first: a `>` of the quote can look like the block's own.
        SourceAlignment.alignLines(content, literal, cursor, LOOKAHEAD, mayBeCut = kind == Source.CODE_BLOCK)
            ?.let { return Placed(it.first(), it.last(), it, verbatim = false) }
    }
    val found = SourceAlignment.verbatim(content, literal, cursor, LOOKAHEAD)
    val window = if (found != null) found - cursor - 1 else LOOKAHEAD
    val aligned = when {
        found == cursor || isBlock || kind == Source.VERBATIM -> null
        kind == Source.CODE_SPAN -> SourceAlignment.alignCodeSpan(content, literal, cursor, window)
        else -> SourceAlignment.align(content, literal, cursor, window)
    }
    return when {
        aligned != null -> Placed(aligned.first(), aligned.last(), aligned, verbatim = false)
        found != null -> Placed(found, found + literal.length, null, verbatim = true)
        else -> Placed(cursor, cursor + literal.length, null, verbatim = false)
    }
}

/**
 * Where the table cell that holds [from] ends: its closing `|`, or the end of the row's line. `\|` stays
 * inside the cell, exactly as in commonmark's own row split (a `\` before anything else is plain).
 */
private fun cellEnd(content: String, from: Int): Int {
    var i = from
    while (i < content.length && content[i] != '|' && content[i] != '\n') {
        i += if (content[i] == '\\' && content.getOrNull(i + 1) == '|') 2 else 1
    }
    return i
}

/** The index of the line break ending the line that holds [from], or the end of [content]. */
private fun lineEnd(content: String, from: Int): Int =
    content.indexOf('\n', from).let { if (it < 0) content.length else it }

/** Visit every [TableCell] of [table] in row-major order (header row, then body rows; cells L→R). */
private fun forEachCell(table: TableBlock, action: (TableCell) -> Unit) {
    var section: Node? = table.firstChild
    while (section != null) {
        if (section is TableHead || section is TableBody) forEachRow(section, action)
        section = section.next
    }
}

private fun forEachRow(section: Node, action: (TableCell) -> Unit) {
    var row: Node? = section.firstChild
    while (row != null) {
        if (row is TableRow) forEachCellInRow(row, action)
        row = row.next
    }
}

private fun forEachCellInRow(row: TableRow, action: (TableCell) -> Unit) {
    var cell: Node? = row.firstChild
    while (cell != null) {
        if (cell is TableCell) action(cell)
        cell = cell.next
    }
}

/** Whether [block] is a top-level ([topLevel]) Mermaid fence, which the reader draws as a picture, not as text. */
private fun isDrawnAsPicture(block: FencedCodeBlock, topLevel: Boolean): Boolean =
    block !is CodeBlockPiece && topLevel && fenceLanguage(block.info) == MERMAID_LANGUAGE

/**
 * Whether search block [node] may go on with the text of [before]: two paragraphs, two pieces of one code
 * block, the rest of a list item or of a quote or callout cut by the splitter. A cut mid-word makes the join
 * real; at a word or block boundary the chunks' source offsets are not adjacent and nothing is joined.
 */
private fun continues(before: Node?, node: Node): Boolean = when (node) {
    is Paragraph -> before is Paragraph
    is CodeBlockPiece -> before is CodeBlockPiece && before.group === node.group
    // S8-A106: the rest of a list item cut across blocks; a real next item never starts a continuation.
    is ListBlock -> before is ListBlock && node.firstChild is ListContinuationItem
    // S8-A107: the rest of a cut quote or callout.
    is CalloutContinuation -> before is CalloutBlock
    is BlockQuoteContinuation -> before is BlockQuote
    else -> false
}

/**
 * The raw-source positions inside a formula, kept as the formulas' sorted, non-overlapping [ranges]
 * ([InlineMathDelimiters.mathRanges]) rather than one flag per char of the document (Rule 4). The scan
 * asks about positions that mostly move forward, so the last range found is tried first.
 */
internal class MathMask(ranges: List<IntRange>) {
    private val firsts = IntArray(ranges.size) { ranges[it].first }
    private val lasts = IntArray(ranges.size) { ranges[it].last }
    private var hint = 0

    /** Whether [pos] is inside a formula. */
    fun contains(pos: Int): Boolean {
        val i = indexFrom(pos)
        return i < firsts.size && firsts[i] <= pos
    }

    // The index of the first range whose last position is at or after [pos] (size when there is none).
    private fun indexFrom(pos: Int): Int {
        if (isFirstFrom(hint, pos)) return hint
        var low = 0
        var high = lasts.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lasts[mid] < pos) low = mid + 1 else high = mid
        }
        hint = low
        return low
    }

    private fun isFirstFrom(i: Int, pos: Int): Boolean = i < lasts.size && lasts[i] >= pos && endsBefore(i - 1, pos)

    private fun endsBefore(i: Int, pos: Int): Boolean = i < 0 || lasts[i] < pos
}

/** A growable list of ints: one raw offset per char of a block's text, without a boxed Integer each (Rule 4). */
internal class IntList {
    private var values = IntArray(INITIAL_INTS)
    var size = 0
        private set

    fun add(value: Int) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    operator fun get(index: Int): Int {
        if (index !in 0 until size) throw IndexOutOfBoundsException("index $index, size $size")
        return values[index]
    }

    fun clear() {
        size = 0
    }

    fun first(): Int = get(0)

    fun last(): Int = get(size - 1)
}

private const val INITIAL_INTS = 64
