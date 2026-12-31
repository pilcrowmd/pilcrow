// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ClickableSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.EmojiShortcode
import com.pilcrowmd.domain.markdown.FootnoteReference
import com.pilcrowmd.domain.markdown.TablePlace
import com.pilcrowmd.domain.markdown.drawnRows
import com.pilcrowmd.domain.markdown.place
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.FontSet
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.PilcrowTypography
import io.noties.markwon.Markwon
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.recycler.MarkwonAdapter
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.node.Code
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text

/**
 * MarkwonAdapter.Entry for GFM tables. Markwon's default TableRowSpan fits the table to the
 * TextView width and wraps every cell — it cannot produce a wide table that scrolls. So we render
 * the table as a native Android TableLayout instead: each cell is a TextView sized to its content,
 * columns auto-align, and the whole TableLayout sits in a HorizontalScrollView.
 *
 * Cell inline content (bold, inline code, links, maths) is rendered through the shared Markwon
 * instance and set the way prose sets it (M-17, M-32; [TableCellRenderPlugin] makes a single cell
 * renderable). If that fails for a cell, it falls back to the cell's plain text. try/catch guards
 * the whole bind so a malformed table never crashes the adapter (Safeguard 3).
 */
@Suppress("TooManyFunctions") // the adapter's three hooks and the steps of one bind; one class keeps them together
class TableBlockEntry internal constructor(
    private val context: Context,
    private val fontScale: Float = 1.0f,
    private val fontSet: FontSet = FontSets.DEFAULT,
    private val colorScheme: PilcrowColorScheme = DarkColorScheme,
    private val searchHighlight: SearchHighlight = SearchHighlight(),
    // S8-A175: the PDF export's page to fit the table in; null on screen, where a wide table scrolls.
    private val printFit: TablePrintFit? = null,
) : MarkwonAdapter.Entry<TableBlock, TableBlockEntry.Holder>() {

    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value,
        context.resources.displayMetrics,
    ).toInt()

    private val fallback = TableFallback(context, colorScheme, fontScale)

    override fun createHolder(inflater: LayoutInflater, parent: ViewGroup): Holder {
        val root = inflater.inflate(R.layout.adapter_table_block, parent, false)
        // root IS the HorizontalScrollView — let a wide table pan sideways inside the RecyclerView.
        root.enableHorizontalNestedScroll()
        return Holder(root)
    }

    override fun bindHolder(markwon: Markwon, holder: Holder, node: TableBlock) {
        val table = holder.table
        table.removeAllViews()
        holder.show(node)
        // S8-A173, S8-A208: a table lifted out of a list or a quote sits under the text around it; any other
        // table gets the layout's look back.
        val widthPx = printFit?.pageWidthPx ?: context.resources.displayMetrics.widthPixels
        holder.placeIn(node.place(), markwon.configuration().theme(), colorScheme, widthPx)
        try {
            val build = { textScale: Float -> buildRows(markwon, node, holder.bindingAdapterPosition, textScale) }
            val padding = holder.itemView.paddingStart + holder.itemView.paddingEnd
            val (rows, columnWidths) =
                printFit?.fit(node, padding, build) ?: build(1f).let { it to naturalColumns(it) }
            if (rows.isEmpty()) return
            layoutRows(table, rows, columnWidths)
        } catch (e: Exception) {
            // Graceful-ignore: never crash on a malformed table (Safeguard 3).
            Log.e("TableBlockEntry", "render failed: ${e.message}", e)
            fallback.show(holder.table, node, ::plainText)
        } catch (e: OutOfMemoryError) {
            // An Error, so the catch above does not see it, and on the main thread it ends the process.
            // The partly built cells are unreachable once the try is left; the text below is small.
            Log.e("TableBlockEntry", "render ran out of memory: ${e.message}", e)
            fallback.show(holder.table, node, ::plainText)
        }
    }

    override fun onViewRecycled(holder: Holder) = holder.leave()

    /** Pass 1: build every cell as a TextView, grouped into rows (header flag per row). */
    private fun buildRows(
        markwon: Markwon,
        node: TableBlock,
        blockPosition: Int,
        textScale: Float,
    ): List<TableRowCells> {
        val rows = mutableListOf<TableRowCells>()
        // The cap protects the main thread. Off it (the PDF export binds on Dispatchers.IO) it
        // would only clip formulas in print, so every formula is built there.
        val capped = printFit == null && Looper.myLooper() == Looper.getMainLooper()
        val mathBudget = MathBudget(if (capped) MAX_SYNC_FORMULAS_PER_TABLE else Int.MAX_VALUE)
        val style = CellStyle(textScale, mathBudget)
        for (drawn in node.drawnRows()) {
            val cells = mutableListOf<TextView>()
            var cellNode: Node? = drawn.row.firstChild
            while (cellNode != null) {
                if (cellNode is TableCell) cells.add(buildCell(markwon, cellNode, drawn.header, style))
                cellNode = cellNode.next
            }
            // S8-A180: search counts no match in a repeated header, so Next must not count one there either
            // when it looks for the row of a match (PreviewScroll).
            if (drawn.repeated) cells.forEach { it.tag = SEARCH_EXCLUDED_TAG }
            rows.add(TableRowCells(cells, drawn.repeated))
        }
        highlightSearchMatches(rows, blockPosition)
        return rows
    }

    /**
     * Highlight search matches in every cell. Walking row-major (header row, then body rows
     * top-to-bottom, cells left-to-right) matches the source order the search use case counts
     * occurrences in, so the threaded occurrence base lands the focused colour on the right cell
     * when several matches share this table block. TextBoxSpans don't change metrics,
     * so this runs before the measure pass.
     */
    private fun highlightSearchMatches(rows: List<TableRowCells>, blockPosition: Int) {
        val blockFocused = blockPosition == searchHighlight.focusedPosition
        var occurrenceBase = 0
        for (r in rows) {
            // Search counts a header once, in the table's first piece; a repeat is drawn, never marked.
            if (r.repeatedHeader) continue
            for (tv in r.cells) {
                occurrenceBase += SearchHighlighter.highlight(tv, searchHighlight, blockFocused, occurrenceBase)
            }
        }
    }

    /** How many more formulas this bind may still build on the main thread. */
    private class MathBudget(var remaining: Int)

    /** What the cells of one bind share. [textScale] is below 1 only in a printed table that has to shrink. */
    private class CellStyle(val textScale: Float, val mathBudget: MathBudget)

    private fun buildCell(markwon: Markwon, cell: TableCell, header: Boolean, style: CellStyle): TextView {
        val serif = ResourcesCompat.getFont(context, fontSet.readingRegular)
        return TextView(context).apply {
            // As prose sets its text (ProseBlockEntry): through setParsedMarkdown, so a link gets its
            // movement method and the plugins' after-set hooks run, then the wider footnote hit area.
            markwon.setParsedMarkdown(this, renderCell(markwon, cell, style))
            enableGenerousFootnoteTaps()
            // That movement method consumes a drag, so a drag that starts on the cell would not pan a
            // wide table (the same cause as in code blocks). Only a cell with something to tap
            // keeps it. Clearing it also makes the cell not clickable or focusable again.
            val shown = text as? Spanned
            if (shown == null || shown.getSpans(0, shown.length, ClickableSpan::class.java).isEmpty()) {
                movementMethod = null
            }
            setTextColor(colorScheme.primaryText.toArgb())
            // Apply fontScale multiplier to table cell text (15sp base, body-like)
            val scaledTextSize = PilcrowTypography.TABLE_FONT_SIZE_SP * fontScale
            setTextSize(TypedValue.COMPLEX_UNIT_SP, scaledTextSize)
            if (style.textScale != 1f) setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize * style.textScale)
            setTypeface(serif, if (header) Typeface.BOLD else Typeface.NORMAL)
            val paddingX = dp(10f * style.textScale)
            val paddingY = dp(6f * style.textScale)
            setPadding(paddingX, paddingY, paddingX, paddingY)
            gravity = when (cell.alignment) {
                TableCell.Alignment.CENTER -> Gravity.CENTER
                TableCell.Alignment.RIGHT -> Gravity.END
                else -> Gravity.START
            }
            // Very wide cells (e.g. a "Notes" column) wrap instead of bloating the table.
            maxWidth = dp(240f * style.textScale)
            background = GradientDrawable().apply {
                setColor(
                    (
                        if (header) {
                            colorScheme.secondarySurface
                        } else {
                            colorScheme.primaryBackground
                        }
                        ).toArgb(),
                )
                setStroke(dp(1f), colorScheme.codeBlockBorder.toArgb())
            }
        }
    }

    /** Inline-rendered cell content, falling back to plain text if Markwon can't render it. */
    private fun renderCell(markwon: Markwon, cell: TableCell, style: CellStyle): Spanned = try {
        val spanned = markwon.render(cell)
        // Same accent treatment a marker gets in prose — a footnote in a table cell must not read
        // as a different thing from the identical footnote one paragraph above it.
        if (spanned.isNullOrEmpty()) {
            SpannableString(plainText(cell))
        } else {
            val cellText = imagesAsAltText(spanned)
            // M-32: the column is measured once and then fixed, so each formula is given its real
            // size now, at the size and colour the same formula has in a paragraph on screen.
            resolveCellMaths(cellText, style)
            tintFootnoteMarkers(cellText, colorScheme.footnoteMarker.toArgb())
        }
    } catch (e: Exception) {
        SpannableString(plainText(cell))
    }

    /**
     * Builds the cell's formulas now, on the main thread, while the table's budget lasts. Nothing is
     * cached between binds, so a table with very many formulas would stall every bind; past the
     * budget a cell's formulas are left to the plugin's background loader, as in a paragraph, and may
     * be clipped by a column measured before they arrived. A cell's formulas are resolved all or
     * none, so the budget is spent in reading order.
     */
    private fun resolveCellMaths(cellText: Spanned, style: CellStyle) {
        val mathBudget = style.mathBudget
        val pending = cellText.getSpans(0, cellText.length, JLatexAsyncDrawableSpan::class.java)
            .count { !it.drawable.hasResult() }
        if (pending == 0) return
        if (pending > mathBudget.remaining) {
            mathBudget.remaining = 0
            return
        }
        mathBudget.remaining -= pending
        resolveLatexSynchronously(
            cellText,
            PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * context.resources.displayMetrics.density * fontScale *
                style.textScale,
            colorScheme.primaryText.toArgb(),
        )
    }

    /**
     * M-250: a picture in a cell shows its alt text where a paragraph would show the picture. A
     * picture's size is known only once it has loaded, after the columns are measured and fixed, so
     * it could only be squeezed into a column as wide as its alt text. The image span and its
     * "Tap to show" target are removed, and the alt text stays as text
     * (`render_image_label_no_alt` when there is none, the placeholder's word).
     * [ImageAltTextSpan] marks it so search highlighting skips it, as search itself does
     * (`SearchMarkdownUseCase.appendVisible`), so painted and searched counts agree.
     */
    private fun imagesAsAltText(text: Spanned): Spanned {
        val editable = text as? Editable ?: return text
        val images = editable.getSpans(0, editable.length, AsyncDrawableSpan::class.java)
            .filterNot { it is JLatexAsyncDrawableSpan }
        for (span in images) {
            val start = editable.getSpanStart(span)
            var end = editable.getSpanEnd(span)
            editable.removeSpan(span)
            if (editable.subSequence(start, end).toString() == OBJECT_REPLACEMENT) {
                val label = context.getString(R.string.render_image_label_no_alt)
                editable.replace(start, end, label)
                end = start + label.length
            }
            editable.setSpan(ImageAltTextSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        editable.getSpans(0, editable.length, RelativeImageTapSpan::class.java).forEach(editable::removeSpan)
        return editable
    }

    /**
     * The cell's visible text, used when Markwon renders nothing for it.
     *
     * This walk mirrors `SearchMarkdownUseCase.appendVisible`, and must keep mirroring it. A node
     * whose text lives in a PROPERTY rather than in a [Text] child has to contribute that text here,
     * or two things break at once: the author's content is silently DELETED from the page
     * (Safeguard 1 — the same reason an unreferenced definition still renders), and search, which
     * models this exact string, targets offsets the cell never painted.
     *
     * Recursing in the `else` branch is what keeps it non-lossy by default: an unknown container
     * still yields its children instead of disappearing. An image's alt text is dropped here, matching
     * `appendVisible`'s early return; the rendered path shows it but keeps it out of search
     * ([imagesAsAltText]).
     */
    @VisibleForTesting
    internal fun plainText(node: Node): String {
        val sb = StringBuilder()
        fun walk(n: Node?) {
            var c = n
            while (c != null) {
                when (c) {
                    is Text -> sb.append(c.literal)
                    is Code -> sb.append(c.literal)
                    is HtmlInline -> sb.append(c.literal)
                    // A resolved marker paints its ordinal — the string search models for it.
                    is FootnoteReference -> sb.append(c.ordinal)
                    // M-247: a shortcode paints its emoji, the string search models for it.
                    is EmojiShortcode -> sb.append(c.emoji)
                    is SoftLineBreak -> sb.append(' ')
                    is HardLineBreak -> sb.append('\n')
                    is Image -> Unit
                    else -> walk(c.firstChild)
                }
                c = c.next
            }
        }
        walk(node.firstChild)
        return sb.toString()
    }

    /** ViewHolder holding the vertical LinearLayout (rows) inside the HorizontalScrollView. */
    class Holder(itemView: View) : MarkwonAdapter.Holder(itemView) {
        val table: LinearLayout = requireView(R.id.table_layout)

        private val padding = Rect(
            itemView.paddingStart,
            itemView.paddingTop,
            itemView.paddingEnd,
            itemView.paddingBottom,
        )
        private var shown: TableBlock? = null

        /**
         * This view shows [node] from now on. It still stands where its last table was panned to, so another
         * table goes back to its left edge (S8-A180). A table bound again while it stays on screen (a search,
         * another text size) comes back in its own view, since the adapter's ids are the nodes', and keeps
         * its place.
         */
        internal fun show(node: TableBlock) {
            if (shown !== node && itemView.scrollX != 0) itemView.scrollTo(0, 0)
            shown = node
        }

        /** The view goes back to the pool: its table, scrolled away, opens at its left edge the next time. */
        internal fun leave() {
            shown = null
        }

        /**
         * Pads the table in by a level for every item and quote in [place], as a lifted code block is, and draws
         * the quotes' bars, or the callout's box, beside it. However deep it sat, the indent stops growing at half
         * of [availableWidthPx], the screen's or the page's width, and no bar is drawn past it.
         */
        internal fun placeIn(
            place: TablePlace,
            theme: MarkwonTheme,
            colors: PilcrowColorScheme,
            availableWidthPx: Int,
        ) {
            itemView.background = null
            itemView.setPaddingRelative(padding.left, padding.top, padding.right, padding.bottom)
            if (place.levels.isEmpty()) return
            val callout = place.callout
            if (callout != null) {
                CalloutStyle.applyBox(
                    itemView,
                    CalloutStyle.color(callout, colors),
                    padding.left,
                    padding.top,
                    padding.bottom,
                    joinedAbove = true,
                    joinedBelow = place.levels.first().below,
                )
            }
            val textStart = itemView.paddingStart
            val levels = if (callout == null) place.levels else place.levels.drop(1)
            val indent = (levels.size * theme.blockMargin).coerceIn(
                0,
                availableWidthPx / 2,
            )
            itemView.setPaddingRelative(
                textStart + indent,
                itemView.paddingTop,
                itemView.paddingEnd,
                itemView.paddingBottom,
            )
            val bars = levels.withIndex()
                .filter { (i, level) -> level.isQuote && i * theme.blockMargin + theme.blockQuoteWidth <= indent }
                .map { (i, level) -> textStart + i * theme.blockMargin to level }
            if (bars.isNotEmpty()) {
                itemView.setBackgroundOver(NestedTableBars(theme, itemView, bars, colors.primaryText.toArgb()))
            }
        }
    }

    private companion object {
        /** What the image visitor writes for an image with no alt text, for its span to draw over. */
        const val OBJECT_REPLACEMENT = "\uFFFC"

        /** Formulas per table built during a bind on the main thread (see [resolveCellMaths]). */
        const val MAX_SYNC_FORMULAS_PER_TABLE = 24
    }
}

/**
 * Pass 3: lay out rows as horizontal LinearLayouts with explicit per-column widths, so the
 * table's total width is the sum of its content columns (wider than the viewport ⇒ the
 * HScrollView scrolls). MATCH_PARENT cell height makes every cell fill the row so the borders
 * line up across columns of differing line counts.
 */
private fun layoutRows(table: LinearLayout, rows: List<TableRowCells>, columnWidths: IntArray) {
    for (r in rows) {
        val row = LinearLayout(table.context).apply { orientation = LinearLayout.HORIZONTAL }
        r.cells.forEachIndexed { c, tv ->
            row.addView(tv, LinearLayout.LayoutParams(columnWidths[c], LinearLayout.LayoutParams.MATCH_PARENT))
        }
        table.addView(
            row,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
}

/**
 * Marks an image's alt text shown in a table cell (M-250). Search does not count alt text, so the
 * highlighter skips it too (`searchableMatchOffsets`).
 */
class ImageAltTextSpan
