// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.Layout
import android.view.View
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withTranslation
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.R
import com.pilcrowmd.rendering.clickableSpanAt
import com.pilcrowmd.rendering.footnoteMarkerNear
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Where one end of the selection is on the list: [x], and the [top] and [bottom] of its line. */
internal class EndPoint(val x: Float, val top: Float, val bottom: Float, val rightToLeft: Boolean)

/**
 * Draws the selection over the blocks on screen, with its two handles, and answers where a finger is in the
 * text. A layer on the list: it changes no view and no text, so showing a selection binds nothing again.
 * With nothing selected it returns at once.
 */
@Suppress("TooManyFunctions") // drawing and hit-testing read the same geometry, so they agree
internal class ReaderSelectionLayer(private val list: RecyclerView, private val selection: ReaderSelection) :
    RecyclerView.ItemDecoration() {

    /** Set by the reader on every theme change. */
    var scheme: PilcrowColorScheme? = null
        set(value) {
            if (field === value) return
            field = value
            val accent = value?.accent?.toArgb() ?: return
            fill.color = accent
            fill.alpha = FILL_ALPHA
            leftHandle?.setTint(accent)
            rightHandle?.setTint(accent)
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val leftHandle = handle(android.R.attr.textSelectHandleLeft)
    private val rightHandle = handle(android.R.attr.textSelectHandleRight)
    private val touchSize = TOUCH_DP * list.resources.displayMetrics.density

    /** Android's own handle, so it looks as in every other app of this phone. */
    private fun handle(@AttrRes attribute: Int): Drawable? {
        val values = list.context.obtainStyledAttributes(intArrayOf(attribute))
        return try {
            values.getDrawable(0)?.mutate()
        } finally {
            values.recycle()
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val selected = selection.selected ?: return
        for (child in parent.children) {
            val offsets = selected.offsetsIn(parent.getChildAdapterPosition(child)) ?: continue
            if (child.height > 0) drawOn(canvas, child, offsets)
        }
        drawHandle(canvas, isStart = true)
        drawHandle(canvas, isStart = false)
    }

    private fun drawHandle(canvas: Canvas, isStart: Boolean) {
        val end = endPoint(isStart) ?: return
        val drawable = drawableFor(isStart, end) ?: return
        drawable.bounds = handleBounds(isStart, end, drawable)
        drawable.draw(canvas)
    }

    private fun drawOn(canvas: Canvas, child: View, offsets: IntRange) {
        val textView = child.blockText()
        if (textView == null) {
            canvas.drawRect(panelOf(child), fill)
            return
        }
        val layout = textView.layout ?: return
        val origin = textOrigin(textView)
        // Only the lines on screen: a block can be many screens long, and this runs on every frame.
        val firstLine = layout.getLineForVertical(-origin.y.roundToInt())
        val lastLine = layout.getLineForVertical(list.height - origin.y.roundToInt())
        val from = maxOf(offsets.first, layout.getLineStart(firstLine))
        val to = minOf(offsets.last.toLong() + 1, layout.getLineEnd(lastLine).toLong()).toInt()
        if (from >= to) return
        path.reset()
        layout.getSelectionPath(from, to, path)
        canvas.withTranslation(origin.x, origin.y) { drawPath(path, fill) }
    }

    /** The end of the selection nearest to a touch at ([x], [y]), if the touch is on its handle: true for the start. */
    fun handleAt(x: Float, y: Float): Boolean? = listOf(true, false)
        .mapNotNull { isStart ->
            val end = endPoint(isStart) ?: return@mapNotNull null
            val drawable = drawableFor(isStart, end) ?: return@mapNotNull null
            val bounds = handleBounds(isStart, end, drawable)
            val growX = ((touchSize - bounds.width()) / 2).coerceAtLeast(0f)
            val growY = ((touchSize - bounds.height()) / 2).coerceAtLeast(0f)
            // Down and to the sides, not up: a touch on the text itself is not on the handle under it.
            val hit = x >= bounds.left - growX &&
                x <= bounds.right + growX &&
                y >= bounds.top &&
                y <= bounds.bottom + 2 * growY
            if (hit) isStart to hypot(x - bounds.exactCenterX(), y - bounds.exactCenterY()) else null
        }
        .minByOrNull { it.second }?.first

    /** Where an end of the selection is, or null while its block is not on screen. */
    fun endPoint(isStart: Boolean): EndPoint? {
        val selected = selection.selected ?: return null
        val place = if (isStart) selected.start else selected.end
        val child = list.childAt(place.block) ?: return null
        val textView = child.blockText()
        if (textView != null) return textView.layout?.let { endInText(textView, it, place, isStart) }
        val panel = panelOf(child)
        // Its corners: a handle that stood for the middle of a tall table would have to cross half of it first.
        val x = if (isStart) panel.left else panel.right
        val y = (if (isStart) panel.top else panel.bottom).toFloat()
        return EndPoint(x.toFloat(), y, y, rightToLeft = false)
    }

    private fun endInText(textView: TextView, layout: Layout, place: TextPlace, isStart: Boolean): EndPoint {
        val offset = place.offset.coerceAtMost(layout.text.length)
        var line = layout.getLineForOffset(offset)
        // The end of a wrapped line is also the start of the next one; an end belongs to the line it ends.
        val endsLineAbove = !isStart && line > 0 && offset == layout.getLineStart(line) && offset < layout.text.length
        if (endsLineAbove) line--
        val rightToLeft = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
        val x = if (endsLineAbove) {
            if (rightToLeft) layout.getLineLeft(line) else layout.getLineRight(line)
        } else {
            layout.getPrimaryHorizontal(offset)
        }
        val origin = textOrigin(textView)
        return EndPoint(
            origin.x + x,
            origin.y + layout.getLineTop(line),
            origin.y + layout.getLineBottom(line),
            rightToLeft,
        )
    }

    /**
     * The place in the text nearest to ([x], [y]), or null when the list shows no block, or that block's text
     * has no layout: after a change of its size or font there is none until the next layout pass.
     */
    fun placeAt(x: Float, y: Float): TextPlace? {
        val child = list.children
            .filter { it.height > 0 && list.getChildAdapterPosition(it) != RecyclerView.NO_POSITION }
            .minByOrNull { maxOf(it.top - y, y - it.bottom, 0f) } ?: return null
        val block = list.getChildAdapterPosition(child)
        val textView = child.blockText()?.takeUnless { selection.isWhole(block) } ?: return TextPlace(block, 0)
        if (textView.layout == null) return null
        val origin = viewOrigin(textView)
        return TextPlace(block, textView.getOffsetForPosition(x - origin.x, y - origin.y))
    }

    /** The text view of [block], while it is on screen and is not selected whole. */
    fun textOf(block: Int): TextView? = if (selection.isWhole(block)) null else list.childAt(block)?.blockText()

    /** The block text exactly under ([x], [y]) that a hold may start in, with the point in its own coordinates. */
    fun textUnder(x: Float, y: Float): Triple<Int, TextView, PointF>? {
        val child = list.findChildViewUnder(x, y) ?: return null
        // Between a change of the blocks and the next layout a view belongs to no block.
        val block = list.getChildAdapterPosition(child).takeIf { it != RecyclerView.NO_POSITION } ?: return null
        val textView = textOf(block)?.takeUnless { it.hasOnClickListeners() } ?: return null
        val origin = viewOrigin(textView)
        val at = PointF(x - origin.x, y - origin.y)
        val inside = at.x >= 0 && at.x < textView.width && at.y >= 0 && at.y < textView.height
        return if (inside) Triple(block, textView, at) else null
    }

    /** Whether a tap at ([x], [y]) opens something: a link, a picture, a footnote marker on or near it. */
    fun opensAt(x: Float, y: Float): Boolean = textUnder(x, y)?.let { (_, textView, at) ->
        textView.clickableSpanAt(at.x, at.y) ?: textView.footnoteMarkerNear(at.x, at.y)
    } != null

    /** What the menu must not cover: the part of the selection on screen, or null when none of it is. */
    fun boundsOnScreen(): Rect? {
        val selected = selection.selected ?: return null
        val shown = list.children.filter {
            it.height > 0 && selected.offsetsIn(list.getChildAdapterPosition(it)) != null
        }.toList()
        if (shown.isEmpty()) return null
        val start = endPoint(isStart = true)
        val end = endPoint(isStart = false)
        val oneLine = start != null && end != null && start.top == end.top
        val bounds = Rect(
            if (oneLine) minOf(start!!.x, end!!.x).toInt() else 0,
            (start?.top ?: shown.minOf { it.top }.toFloat()).toInt(),
            if (oneLine) maxOf(start!!.x, end!!.x).toInt() else list.width,
            (end?.bottom?.plus(rightHandle?.intrinsicHeight ?: 0) ?: shown.maxOf { it.bottom }.toFloat()).toInt(),
        )
        return bounds.takeIf { it.intersect(0, 0, list.width, list.height) }
    }

    private fun drawableFor(isStart: Boolean, end: EndPoint) =
        if (isStart != end.rightToLeft) leftHandle else rightHandle

    /** Android's handles point at the text from a quarter in from their inner side. */
    private fun handleBounds(isStart: Boolean, end: EndPoint, drawable: Drawable): Rect {
        val width = drawable.intrinsicWidth
        val inset = width / HANDLE_TIP_PART
        val tip = if (isStart != end.rightToLeft) width - inset else inset
        val left = end.x.roundToInt() - tip
        val top = end.bottom.roundToInt()
        return Rect(left, top, left + width, top + drawable.intrinsicHeight)
    }

    /** The panel of a code block, diagram or table: the part of it that is on the page. */
    private fun panelOf(child: View): Rect {
        val panel = PANELS.firstNotNullOfOrNull { id -> child.findViewById<View>(id)?.takeIf { it.isShown } } ?: child
        val bounds = Rect(0, 0, panel.width, panel.height)
        list.offsetDescendantRectToMyCoords(panel, bounds)
        // A wide table is wider than the page and pans inside it.
        bounds.intersect(child.left, child.top, child.right, child.bottom)
        return bounds
    }

    private fun viewOrigin(view: View): PointF {
        val corner = Rect()
        list.offsetDescendantRectToMyCoords(view, corner)
        return PointF(corner.left.toFloat(), corner.top.toFloat())
    }

    private fun textOrigin(textView: TextView): PointF = viewOrigin(textView).apply {
        offset(textView.totalPaddingLeft.toFloat(), textView.totalPaddingTop.toFloat())
    }

    private companion object {
        const val FILL_ALPHA = 0x59
        const val HANDLE_TIP_PART = 4
        const val TOUCH_DP = 48f
        val PANELS = listOf(R.id.code_scroll, R.id.mermaid_image, R.id.table_layout)
    }
}

/** The block's text as one view; null for a code block, a diagram or a table, which are selected whole. */
internal fun View.blockText(): TextView? = findViewById(R.id.text_view) ?: findViewById(R.id.footnote_body)

private fun RecyclerView.childAt(block: Int): View? =
    children.firstOrNull { getChildAdapterPosition(it) == block && it.height > 0 }
