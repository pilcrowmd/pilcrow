// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Spanned
import android.util.Size
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.MERMAID_LANGUAGE
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.markdown.fenceLanguage
import com.pilcrowmd.domain.markdown.isFrontmatter
import com.pilcrowmd.domain.markdown.place
import com.pilcrowmd.rendering.CodeHighlighter
import com.pilcrowmd.rendering.CodeHighlighting
import com.pilcrowmd.rendering.FencedCodeBlockEntry
import com.pilcrowmd.rendering.FrontmatterBlockEntry
import com.pilcrowmd.rendering.ParagraphSeamState
import com.pilcrowmd.rendering.ProseBlockEntry
import com.pilcrowmd.rendering.SearchHighlight
import com.pilcrowmd.rendering.TableFit
import com.pilcrowmd.rendering.TablePrintFit
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.PilcrowTypography
import io.noties.markwon.Markwon
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import io.noties.markwon.recycler.MarkwonAdapter
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HtmlBlock
import kotlin.reflect.KClass

/**
 * Parse [content] ONCE and return its top-level Markdown blocks as standalone (unlinked) nodes.
 * Unlinking detaches each block from its siblings/parent so rendering a node touches only its own
 * subtree (mirrors the per-block isolation the previous per-page re-parse produced). Parsing once
 * and reusing this list across both streaming passes avoids re-parsing the whole document on every
 * page draw. A top-level function (not a class member) so it adds no measurement/inflation surface
 * to the builder; binding a returned node is a read-only render, hence reusing the list is idempotent.
 */
internal fun parseTopLevelBlocks(
    markwon: Markwon,
    content: String,
    // Filled with where each block lifted out of a list or quote sat (S8-A184, S8-A208).
    seams: ParagraphSeams = ParagraphSeams(),
): List<org.commonmark.node.Node> {
    // The reader's own tree (shared passes, and the NEW-11 depth fallback), so the PDF cannot diverge
    // from the screen, except that a long paragraph is printed whole where the screen splits it (M-328).
    val document = com.pilcrowmd.rendering.ReaderTree.build(markwon, content, plain = false, seams)
    val nodes = buildList {
        var node = document.firstChild
        while (node != null) {
            add(node)
            node = node.next
        }
    }
    nodes.forEach { it.unlink() }
    return nodes
}

/**
 * Top-level blocks for the active render mode: MARKDOWN parses as always; PLAIN builds
 * the verbatim chunk tree — no parser runs, so the exported PDF matches the plain preview.
 */
internal fun topLevelBlocksForMode(
    markwon: Markwon,
    content: String,
    renderMode: com.pilcrowmd.domain.model.RenderMode,
    seams: ParagraphSeams = ParagraphSeams(),
): List<org.commonmark.node.Node> {
    if (renderMode != com.pilcrowmd.domain.model.RenderMode.PLAIN) {
        return parseTopLevelBlocks(markwon, content, seams)
    }
    // No reader cap: the PDF cuts a long block between its lines itself (#43), so it needs no seam, and
    // it lays out off the main thread, so a long line is printed whole (S8-A61).
    val document = com.pilcrowmd.rendering.PlainTextBlocks.build(
        content,
        maxChunkLines = Int.MAX_VALUE,
        maxLineChars = Int.MAX_VALUE,
    )
    val nodes = buildList {
        var node = document.firstChild
        while (node != null) {
            add(node)
            node = node.next
        }
    }
    nodes.forEach { it.unlink() }
    return nodes
}

/**
 * Builds the off-screen content layout for PDF export: a vertical [LinearLayout] holding one view per
 * top-level Markdown block, rendered with [palette] and measured at the page-content width.
 *
 * The RecyclerView-free path: parse via Markwon's plugin-aware parser, then for each top-level node
 * instantiate the matching block entry (Prose/Table/FencedCode/Frontmatter) and create+bind its holder
 * directly (MarkwonAdapter holders don't require a RecyclerView parent here). Mirrors the live preview's
 * node→entry routing (notably YAML frontmatter → FrontmatterBlockEntry).
 *
 * **Streaming & memory bound:** an earlier approach measured the entire content tree at once, holding
 * all block views alive for pagination + draw → OOM on large docs. The streaming path (forEachBlock,
 * inflateMeasuredBlock) holds O(1) block views at a time via a type-pooled holder cache and processes
 * the content in two passes: Pass 1 (measureBlockBounds) computes block bounds, Pass 2 (forEachBlock
 * during draw) re-binds only blocks visible on that page. This bounds peak memory to a small constant
 * regardless of document size.
 *
 * **Mermaid (M-70):** a ```mermaid block prints as the picture [diagram] draws for it, at the width
 * of the panel it sits in, or as its source with the reader's caption when [diagram] gives none.
 */
internal class PdfContentLayoutBuilder(
    private val context: Context,
    // What a `<details>` without a `<summary>` prints: the renderer's, so the PDF matches the reader.
    private val words: ReaderWords,
    // M-136: the PDF has no scope, so the four TextMate languages are tokenised inline (export runs on IO).
    private val codeHighlighter: CodeHighlighter? = null,
    // M-70: draws a diagram synchronously, or null when it cannot. The default draws none.
    private val diagram: (source: String, widthPx: Int) -> Bitmap? = { _, _ -> null },
    // Issue #17: colours a Prism4j block over MAX_HIGHLIGHT_CHARS in full, inline like the TextMate ones.
    private val prism4jHighlighter: CodeHighlighter? = null,
    // S8-A89: the export's pictures (embedded, content:// and granted relative paths), or null for alt text only.
    internal val pictures: PdfImageSource? = null,
) {

    /**
     * Pool of reusable holders keyed by block type. Reusing holders (rebind per node) instead of
     * re-inflating cuts GC churn and keeps peak memory O(types), typically 3-4 types.
     * Keyed on the class itself, not its name: R8 gives unrelated classes the same short name (M-175).
     */
    private val holderPool = mutableMapOf<KClass<out org.commonmark.node.Node>, MarkwonAdapter.Holder>()

    /** The colours of this export. A pooled holder keeps the colours it was made with: a change empties the pool. */
    internal var palette: PdfPalette = PdfPalette.PRINT
        set(value) {
            if (value != field) holderPool.clear()
            field = value
        }

    /** GitHub #53: false prints the code as typed, no ligatures. Every bind writes it, so a pooled holder follows. */
    internal var codeLigatures: Boolean = true

    /** S8-A171: the page being printed, which bounds the height of a picture or diagram. Set with [palette]. */
    internal var page: PdfPage = PdfPage.NORMAL

    /**
     * Test visibility: track the peak number of concurrently-live block views.
     * Incremented when a block view is created/in-use, decremented on release.
     * Used to verify the streaming architecture bounds memory to O(types).
     */
    private var currentLiveBlockViews = 0
    private var peakLiveBlockViews = 0

    /**
     * M-70: what this export decided for each diagram, by source and width: the picture's size as the
     * image view sees it, or `null` for "print the source". Every block is bound once to measure and
     * again to draw, and both binds must take the same height, or the block draws at a height the page
     * did not leave for it. Only the decision is kept, never the picture: a document's diagrams can be
     * tens of megabytes each, and Pass 1 meets all of them before Pass 2 draws any.
     * Cleared when Pass 1 starts, so each export asks afresh, and by [PdfExporter] when an export ends.
     */
    internal val diagrams = HashMap<Pair<String, Int>, Size?>()

    /**
     * S8-A175: the text size and column widths each table of this export is printed with, decided when it is
     * first bound, so every page it runs over draws it the same. Cleared with [diagrams].
     */
    internal val tableFits = HashMap<TableBlock, TableFit>()

    /**
     * S8-A184: how many list items deep each code block of this export sat before it was lifted out of its
     * list, by [topLevelBlocksForMode]: its frame is indented by as many list levels. S8-A208: also which
     * quotes run on beside a lifted table. Cleared with [diagrams].
     */
    internal val seams = ParagraphSeams()
    private val seamState = ParagraphSeamState().also { it.seams = seams }

    /** Expose the peak for testing. */
    fun getPeakLiveBlockViews(): Int = peakLiveBlockViews

    /** Reset peak counter for a new export. */
    fun resetPeakLiveBlockViews() {
        peakLiveBlockViews = 0
        currentLiveBlockViews = 0
    }

    /**
     * Render every LaTeX async drawable SYNCHRONOUSLY for the off-screen export (covers both block
     * `$$…$$` and inline `$$…$$` math — the inline span type extends [JLatexAsyncDrawableSpan]).
     *
     * On screen, JLatexMathPlugin builds each formula's bitmap on a background executor, then
     * `invalidate()`s the (attached) TextView when it is ready. The export is fully synchronous and
     * its TextViews are DETACHED (no window), so that callback never arrives — [AsyncDrawableSpan]
     * then draws its replacement text, i.e. the raw `\frac{…}` source. We resolve each span here on
     * the calling thread: `JLatexMathDrawable.builder(latex).build()` renders synchronously (it is
     * exactly what the plugin's async loader calls), and feeding the result back via
     * `AsyncDrawable.setResult(...)` flips `hasResult()` true so the existing span draws real math
     * and reports its true size. Per-formula `runCatching` keeps a malformed formula from aborting
     * the export — it simply retains its raw-text fallback (Safeguard 3).
     *
     * The textSize/color mirror the on-screen render: the body size in px at the reading scale
     * (M-121 — before it, the maths ignored the scale here as it did on screen) and
     * the export's own text colour (Safeguard 4).
     */
    private fun resolveLatexSynchronously(view: View, fontScale: Float) {
        when (view) {
            is ViewGroup ->
                for (i in 0 until view.childCount) resolveLatexSynchronously(view.getChildAt(i), fontScale)
            is TextView -> {
                val spanned = view.text as? Spanned ?: return
                val density = context.resources.displayMetrics.density
                val textSizePx = PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * density * fontScale
                val resized = com.pilcrowmd.rendering.resolveLatexSynchronously(
                    spanned,
                    textSizePx,
                    palette.page.primaryText.toArgb(),
                )
                // M-181: the text was laid out with the placeholders' size, and the export reuses one
                // view per block type, so a view that already laid out text keeps those line heights
                // and the formula draws over its neighbours. Setting the text again lays it out with
                // the formulas' real sizes. (On screen the plugin's own callback does this.)
                if (resized) view.text = view.text
            }
        }
    }

    /** Pass 1 asks pictures for their size only; Pass 2 decodes the ones on the page being drawn. */
    private var measuringPictures = false

    /**
     * Per-view print fix-ups, applied to the bound tree once before measure (EXPORT ONLY):
     *  - Hide the interactive "Copy" button so it is never painted into the PDF.
     *  - Bound every code `TextView` to its frame's width [blockWidthPx] via `maxWidth` so long
     *    lines WRAP instead of clipping at the right margin. On screen `code_text` is
     *    `wrap_content` inside a HorizontalScrollView (panning); print has no scrolling, so we cap the
     *    width and the TextView wraps. Syntax highlight is span-based on the characters, so it is
     *    preserved across the wrap for free. The TextView's own 12dp padding insets the text inside the
     *    frame on both sides.
     */
    private fun applyPrintFixups(rootView: View, blockWidthPx: Int) {
        // Depth-first walk applying fixups to every view
        fun walkAndFix(view: View) {
            when {
                view.id == R.id.code_copy -> view.visibility = View.GONE
                view.id == R.id.code_text && view is TextView && blockWidthPx > 0 ->
                    view.maxWidth = blockWidthPx
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walkAndFix(view.getChildAt(i))
            }
        }
        walkAndFix(rootView)
    }

    /** Create a holder (view container) for the given node type. */
    private fun createHolderForNode(
        node: org.commonmark.node.Node,
        inflater: LayoutInflater,
        parent: ViewGroup,
        fontScale: Float,
    ): io.noties.markwon.recycler.MarkwonAdapter.Holder {
        val entry = when (node) {
            is org.commonmark.ext.gfm.tables.TableBlock -> com.pilcrowmd.rendering.TableBlockEntry(
                context,
                fontScale,
                FontSets.DEFAULT,
                palette.page,
            )
            is org.commonmark.node.FencedCodeBlock ->
                fencedEntry(context, node, fontScale, codeHighlighter, prism4jHighlighter, palette, codeLigatures)
            is com.pilcrowmd.rendering.PlainTextChunk ->
                // Plain-text chunk: literal verbatim, prose typography, print colors.
                plainTextEntry(context, fontScale, palette.page)
            is com.pilcrowmd.domain.markdown.FootnoteDefinitionBlock ->
                // Footnote definition. The PDF has its own dispatch, so a node type added
                // to the reader and not to this `when` silently prints as something else.
                footnoteEntry(context, fontScale, palette.page)
            else -> {
                // Default prose entry for headings, paragraphs, lists, blockquotes, etc.
                ProseBlockEntry(context, words, fontScale, colorScheme = palette.page, seams = seamState)
            }
        }
        return entry.createHolder(inflater, parent)
    }

    /** Bind a node to its corresponding holder. */
    @Suppress("UNCHECKED_CAST")
    private fun bindHolderForNode(
        node: org.commonmark.node.Node,
        markwon: Markwon,
        holder: io.noties.markwon.recycler.MarkwonAdapter.Holder,
        fontScale: Float,
        pageContentWidthPx: Int,
    ) {
        when (node) {
            is org.commonmark.ext.gfm.tables.TableBlock -> {
                val entry = com.pilcrowmd.rendering.TableBlockEntry(
                    context,
                    fontScale,
                    FontSets.DEFAULT,
                    palette.page,
                    printFit = page.tableFit(pageContentWidthPx, tableFits),
                )
                entry.bindHolder(markwon, holder as com.pilcrowmd.rendering.TableBlockEntry.Holder, node)
            }
            is org.commonmark.node.FencedCodeBlock -> {
                val fenced = holder as FencedCodeBlockEntry.Holder
                // The pooled holder may have printed a diagram or its caption last, and the front-matter
                // card hides neither itself: reset first, as the reader's router does (M-120).
                fenced.resetMermaid()
                // S8-A184: under its list item's text, as the reader's router does; 0 puts the margin back.
                val indent = seams.listDepth(node) * markwon.configuration().theme().blockMargin
                fenced.indent(indent, pageContentWidthPx)
                val entry =
                    fencedEntry(context, node, fontScale, codeHighlighter, prism4jHighlighter, palette, codeLigatures)
                if (entry is FencedCodeBlockEntry && fenceLanguage(node.info) == MERMAID_LANGUAGE) {
                    // The panel is at most DIAGRAM_MAX_WIDTH_FRACTION of the content width, and never wider
                    // than its block, which is narrower in a list. The picture is drawn for the panel's width
                    // less the image's padding (M-70).
                    val insetPx = DIAGRAM_PADDING_DP * context.resources.displayMetrics.density
                    val panelMaxWidthPx = (pageContentWidthPx * DIAGRAM_MAX_WIDTH_FRACTION).toInt()
                        .coerceAtMost(fenced.itemView.printedWidth(pageContentWidthPx))
                    val key = node.literal.orEmpty() to (panelMaxWidthPx - 2 * insetPx).toInt()
                    val picture = diagrams.printedDiagram(key, context.resources, diagram)
                    entry.bindDiagram(markwon, fenced, node, picture)
                    // No picture: the source prints and the image stays gone, so there is no panel to fit.
                    if (picture != null) fenced.fitDiagramPanel(panelMaxWidthPx, page.textHeightPx(pageContentWidthPx))
                } else {
                    entry.bindHolder(markwon, fenced, node)
                }
            }
            is com.pilcrowmd.rendering.PlainTextChunk -> plainTextEntry(context, fontScale, palette.page).bindHolder(
                markwon,
                holder as com.pilcrowmd.rendering.PlainTextBlockEntry.Holder,
                node,
            )
            is com.pilcrowmd.domain.markdown.FootnoteDefinitionBlock ->
                footnoteEntry(context, fontScale, palette.page).bindHolder(
                    markwon,
                    holder as com.pilcrowmd.rendering.FootnoteBlockEntry.Holder,
                    node,
                )
            else -> {
                ProseBlockEntry(context, words, fontScale, colorScheme = palette.page, seams = seamState).bindHolder(
                    markwon,
                    holder as ProseBlockEntry.Holder,
                    node,
                )
            }
        }
    }

    /**
     * Streaming Pass 1: measures each pre-parsed top-level block (one live view at a time) and returns
     * its (top, bottom) Y-bounds relative to a root LinearLayout at y=0, where it may be cut between
     * pages, and whether it is a heading, for pagination (issue #43). See [measureBlockBounds].
     */
    fun measurePrintBlocks(
        markwon: Markwon,
        nodes: List<org.commonmark.node.Node>,
        pageContentWidthPx: Int,
        fontScale: Float,
    ): List<PrintBlock> {
        val bounds = mutableListOf<PrintBlock>()
        var currentY = 0
        diagrams.clear() // A new export: Pass 1 always runs first.
        tableFits.clear()
        val pageHeightPx = page.textHeightPx(pageContentWidthPx)
        measuringPictures = true
        try {
            // Replicate vertical LinearLayout stacking: each child's top/bottom includes its layout
            // margins (LinearLayout does not collapse margins). Omitting them would lose the inter-block
            // spacing the on-screen path has and shift every block, breaking print fidelity + pagination.
            forEachBlock(ParseSpec(markwon, nodes, pageContentWidthPx, fontScale)) { _, node, blockView ->
                val lp = blockView.layoutParams as? ViewGroup.MarginLayoutParams
                val topMargin = lp?.topMargin ?: 0
                val bottomMargin = lp?.bottomMargin ?: 0
                val top = currentY + topMargin
                val end = top + blockView.measuredHeight
                // S8-A192: the space under a table does not count, so it never moves a table that fits without it.
                // Nor does the space under HTML, which is how an HTML table arrives (S8-A208). In a callout the box
                // is drawn into that space.
                val isOnlySpace = node is HtmlBlock || (node is TableBlock && node.place().callout == null)
                val bottom = if (isOnlySpace) end - blockView.paddingBottom else end
                val heading = node is org.commonmark.node.Heading
                // A heading is never cut: one that wraps onto two lines moves whole (#43).
                val breaks = if (heading) IntArray(0) else lineBreaksOf(blockView, pageHeightPx)
                for (i in breaks.indices) breaks[i] += top
                bounds.add(PrintBlock(top, bottom, breaks, keepWithNext = heading))
                currentY = end + bottomMargin
            }
        } finally {
            measuringPictures = false
        }
        return bounds
    }

    /**
     * Streaming core: Iterate the pre-parsed top-level [ParseSpec.nodes]: inflate via pooled
     * holder, bind, apply print fixups, resolve LaTeX, measure, invoke [action] with the measured
     * view, and release (pool the holder for reuse). One view is live at a time; the pool keeps peak
     * memory O(types). Nodes are parsed+unlinked once up front ([parseTopLevelBlocks]) and reused
     * across passes, so this never re-parses — binding a node is idempotent (read-only render).
     *
     * @param spec Pre-parsed blocks + render inputs
     * @param inflateOnly If non-null, only these block indices are inflated/measured (the draw pass
     *   passes the blocks on the current page → ~one inflation per block, not per page)
     * @param action Callback invoked for each measured block: (index, node, view) -> Unit
     */

    /**
     * Stable inputs for one streaming render pass over pre-parsed blocks (keeps call sites small).
     */
    class ParseSpec(
        val markwon: Markwon,
        val nodes: List<org.commonmark.node.Node>,
        val pageContentWidthPx: Int,
        val fontScale: Float,
    )

    fun forEachBlock(
        spec: ParseSpec,
        inflateOnly: Set<Int>? = null,
        action: (index: Int, node: org.commonmark.node.Node, view: View) -> Unit,
    ) {
        val inflater = LayoutInflater.from(context)
        for ((index, node) in spec.nodes.withIndex()) {
            if (inflateOnly != null && index !in inflateOnly) continue
            val blockView =
                inflateMeasuredBlock(spec.markwon, node, inflater, spec.pageContentWidthPx, spec.fontScale)
            action(index, node, blockView)
            releaseBlockView(node)
        }
    }

    /**
     * Streaming primitive: Create a holder for a single node (reusing the pool), bind it,
     * apply print fixups and resolve LaTeX, measure, and return the measured view ready to draw or inspect.
     *
     * @param markwon The Markwon renderer
     * @param node The Markdown node to render
     * @param inflater LayoutInflater for creating views
     * @param pageContentWidthPx Page content width (exactly)
     * @param fontScale Font scale multiplier
     * @return A single measured block view, laid out at its own start margin: draw it at its `left`
     */
    fun inflateMeasuredBlock(
        markwon: Markwon,
        node: org.commonmark.node.Node,
        inflater: LayoutInflater,
        pageContentWidthPx: Int,
        fontScale: Float,
    ): View {
        // Increment live-view counter for testing
        currentLiveBlockViews++
        peakLiveBlockViews = maxOf(peakLiveBlockViews, currentLiveBlockViews)

        // Create or reuse a holder for this block type
        val typeKey = node::class
        val holder = if (holderPool.containsKey(typeKey)) {
            holderPool[typeKey]!!
        } else {
            // Dummy parent for holder creation (transient, not actually attached)
            val parent = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val newHolder = createHolderForNode(node, inflater, parent, fontScale)
            holderPool[typeKey] = newHolder
            newHolder
        }

        // Bind the node to the holder
        runCatching { bindHolderForNode(node, markwon, holder, fontScale, pageContentWidthPx) }
            .onFailure { e -> android.util.Log.w("PdfExporter", "Failed to bind block: ${e.message}") }

        // Apply print fixups and resolve LaTeX
        val blockWidthPx = holder.itemView.printedWidth(pageContentWidthPx)
        applyPrintFixups(holder.itemView, blockWidthPx)
        resolveLatexSynchronously(holder.itemView, fontScale)
        // Not a table: its cells hold no pictures (they show the alt text), and a centred cell is its
        // column's own alignment, which the picture pass would set back to the left (S8-A178).
        if (node !is TableBlock) {
            pictures?.printPictures(
                holder.itemView,
                pageContentWidthPx,
                page.textHeightPx(pageContentWidthPx),
                measuringPictures,
            )
        }

        holder.itemView.layOutForPrint(blockWidthPx)
        if (wrapCodeInFrames(holder.itemView)) holder.itemView.layOutForPrint(blockWidthPx)
        if (fitTablesForPrint(holder.itemView, page.textHeightPx(pageContentWidthPx))) {
            holder.itemView.layOutForPrint(blockWidthPx)
        }

        return holder.itemView
    }

    /**
     * Release a block view back to its holder pool (detach from any parent, making it ready for reuse).
     * This is a soft reset; the next forEachBlock/inflateMeasuredBlock will rebind the holder to a new node.
     * Decrements the live-view counter for testing.
     */
    private fun releaseBlockView(node: org.commonmark.node.Node) {
        currentLiveBlockViews--
        val typeKey = node::class
        holderPool[typeKey]?.let { holder ->
            (holder.itemView.parent as? ViewGroup)?.removeView(holder.itemView)
        }
    }

    companion object {
        // Padding of the Mermaid image inside the panel (adapter_code_block.xml `mermaid_image`).
        private const val DIAGRAM_PADDING_DP = 12f

        // A printed diagram is at most this share of the text width (a full-width one looks oversized).
        private const val DIAGRAM_MAX_WIDTH_FRACTION = 0.6f
    }
}

/**
 * Print-styled entry for a fenced block: YAML frontmatter → the metadata card, everything else →
 * a code block entry, which the builder binds as a diagram for a ```mermaid block (M-70). Both
 * extend `MarkwonAdapter.Entry<FencedCodeBlock, FencedCodeBlockEntry.Holder>`, mirroring the live
 * preview's ConditionalCodeBlockEntry.
 *
 * Top-level and shared by the create + bind dispatch: the selection used to be spelled out twice,
 * so the two could drift into creating one holder and binding another.
 */
@Suppress("LongParameterList") // The block's inputs, the two highlighters and the export's colours.
private fun fencedEntry(
    context: Context,
    node: FencedCodeBlock,
    fontScale: Float,
    codeHighlighter: CodeHighlighter?,
    prism4jHighlighter: CodeHighlighter?,
    palette: PdfPalette,
    codeLigatures: Boolean,
): MarkwonAdapter.Entry<FencedCodeBlock, FencedCodeBlockEntry.Holder> {
    return if (node.isFrontmatter()) {
        FrontmatterBlockEntry(context, fontScale, FontSets.DEFAULT, palette.page)
    } else {
        FencedCodeBlockEntry(
            context,
            fontScale,
            FontSets.DEFAULT,
            palette.code,
            highlighting = codeHighlighter?.let { CodeHighlighting(it, scope = null, prism4jHighlighter) },
            codeLigatures = codeLigatures,
        )
    }
}

/** S8-A175: the smallest text, in points on paper, a table is shrunk to (at 100% it prints at 9.7 pt). */
private const val MIN_TABLE_TEXT_PT = 6f

/** S8-A175: fits a table to this page, laid out [contentWidthPx] wide. */
private fun PdfPage.tableFit(contentWidthPx: Int, fits: MutableMap<TableBlock, TableFit>) =
    TablePrintFit(contentWidthPx, minTextSizePx = MIN_TABLE_TEXT_PT * contentWidthPx / contentWidthPt, fits)

/**
 * M-70: the picture to print for the diagram [key], or `null` to print its source. The first ask of an
 * export (Pass 1) draws it with [diagram] and records only the decision in this memo: the picture's
 * size as the image view sees it, or `null`. A later ask follows that decision: the source again, or
 * the picture drawn again (the renderer's cache usually has it, and Mermaid draws the same source the
 * same way). If it cannot be had a second time, an empty picture of the recorded size stands in, never
 * the source, whose height differs: the block keeps the height the page left for it.
 *
 * Top-level, as [footnoteEntry] is, so the builder class does not trip detekt's TooManyFunctions.
 */
private fun MutableMap<Pair<String, Int>, Size?>.printedDiagram(
    key: Pair<String, Int>,
    resources: Resources,
    diagram: (source: String, widthPx: Int) -> Bitmap?,
): Drawable? {
    if (key !in this) {
        val picture = diagram(key.first, key.second)?.let { BitmapDrawable(resources, it) }
        this[key] = picture?.let { Size(it.intrinsicWidth, it.intrinsicHeight) }
        return picture
    }
    val size = this[key] ?: return null
    return diagram(key.first, key.second)?.let { BitmapDrawable(resources, it) }
        ?: GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            setSize(size.width, size.height)
        }
}

/**
 * M-70, PDF only: sizes the diagram panel (the image with its padding) to its picture, centred in the
 * card, never wider than [maxWidthPx] nor so tall that the block (with its own margins) outgrows one
 * page's text height, with the aspect ratio kept and no upscaling. The reader's layout (match_parent,
 * full width) is untouched; the params are set on every diagram bind, so a pooled holder carries nothing
 * over. Top-level, as [footnoteEntry] is, so the builder class does not trip detekt's TooManyFunctions.
 */
private fun FencedCodeBlockEntry.Holder.fitDiagramPanel(maxWidthPx: Int, pageTextHeightPx: Int) {
    val lp = itemView.layoutParams as? ViewGroup.MarginLayoutParams
    val blockMarginsPx = (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
    mermaidImage.fitImage(maxWidthPx, pageTextHeightPx - blockMarginsPx)
}

private fun ImageView.fitImage(maxWidthPx: Int, maxHeightPx: Int) {
    layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER_HORIZONTAL,
    )
    adjustViewBounds = true
    maxWidth = maxWidthPx
    maxHeight = maxHeightPx
}

/**
 * Print-styled footnote entry — shared by the builder's create + bind dispatch, so the
 * printed note matches the screen. Top-level so the builder class does not gain a member and trip
 * detekt's TooManyFunctions threshold (the item-2 precedent).
 *
 * The back-link arrow is drawn but inert on paper — there is no list to scroll — which is the same
 * thing that happens to every other tappable span in an exported PDF.
 */
private fun footnoteEntry(context: android.content.Context, fontScale: Float, scheme: PilcrowColorScheme) =
    com.pilcrowmd.rendering.FootnoteBlockEntry(
        context,
        fontScale,
        FontSets.DEFAULT,
        scheme,
        SearchHighlight(),
    )

/** Print-styled plain-text entry — shared by the builder's create + bind dispatch. */
private fun plainTextEntry(context: android.content.Context, fontScale: Float, scheme: PilcrowColorScheme) =
    com.pilcrowmd.rendering.PlainTextBlockEntry(
        context,
        fontScale,
        FontSets.DEFAULT,
        SearchHighlight(),
        scheme,
    )

/**
 * Streaming Pass 1: Measure block bounds WITHOUT holding all views in memory.
 * Iterates each pre-parsed top-level block, inflates/measures/releases it, and returns the
 * (top, bottom) Y-bounds for each block relative to a root LinearLayout at y=0.
 *
 * @param markwon The Markwon renderer
 * @param nodes Pre-parsed top-level blocks (see [parseTopLevelBlocks])
 * @param pageContentWidthPx Page content width (exactly)
 * @param fontScale Font scale multiplier
 * @return List of (top, bottom) Y-bounds in pixels for each top-level block
 */
internal fun PdfContentLayoutBuilder.measureBlockBounds(
    markwon: Markwon,
    nodes: List<org.commonmark.node.Node>,
    pageContentWidthPx: Int,
    fontScale: Float,
): List<Pair<Int, Int>> = measurePrintBlocks(markwon, nodes, pageContentWidthPx, fontScale).map { it.top to it.bottom }
