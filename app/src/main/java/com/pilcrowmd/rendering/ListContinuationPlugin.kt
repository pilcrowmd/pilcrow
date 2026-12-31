// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import com.pilcrowmd.domain.markdown.ListContinuationItem
import com.pilcrowmd.domain.markdown.MarkerLine
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.core.CoreProps
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.core.spans.BulletListItemSpan
import io.noties.markwon.core.spans.OrderedListItemSpan
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList

/** S8-A208: marks what [MarkerLine] is drawn as, which is no text of the note: a copy leaves it out. */
internal class MarkerLineSpan

private const val NO_WIDTH = '\u200B'

/** Whether [text] is a [MarkerLine] and nothing else. */
internal fun isMarkerOnly(text: CharSequence): Boolean =
    NO_WIDTH in text && text.all { it == NO_WIDTH || it.isWhitespace() }

/**
 * Draws a [ListContinuationItem] (S8-A106): the rest of a list item that the reader cut across two
 * blocks. It has the indent of its item, and the width of the item's number, but draws no bullet
 * and no number, which the item shows once, in the block before the cut.
 *
 * Markwon builds the marker as a leading-margin span that paints at its own start; the two spans
 * here are the library's own with the painting left out, so the margin arithmetic (including the
 * widest number in the block, [OrderedListItemSpan.measure]) stays the library's. The visitor
 * repeats `CorePlugin`'s `ListItem` visitor, which only dispatches on the exact node class.
 *
 * Must be registered after [OrderedListDelimiterPlugin], whose delimiter prop it reads.
 */
internal class ListContinuationPlugin : AbstractMarkwonPlugin() {

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        // S8-A208: a character with no width, so an item that starts with a table has a line for its marker.
        builder.on(MarkerLine::class.java) { visitor, _ ->
            val start = visitor.length()
            visitor.builder().append(NO_WIDTH)
            visitor.setSpans(start, MarkerLineSpan())
        }
        builder.on(ListContinuationItem::class.java) { visitor, item ->
            val length = visitor.length()
            visitor.visitChildren(item)
            val parent = item.parent
            val props = visitor.renderProps()
            if (parent is OrderedList) {
                CoreProps.LIST_ITEM_TYPE.set(props, CoreProps.ListItemType.ORDERED)
                // The number of the item this continues, for the indent only: nothing is drawn. The counter
                // then moves on as after a real item (CorePlugin's visitor does the same), so an item after
                // the continuation in this piece takes the next number (S8-A167). The renderer's
                // [OrderedListRebindPlugin] puts the start number back after the render.
                CoreProps.ORDERED_LIST_ITEM_NUMBER.set(props, parent.startNumber)
                parent.startNumber = parent.startNumber + 1
            } else {
                CoreProps.LIST_ITEM_TYPE.set(props, CoreProps.ListItemType.BULLET)
                CoreProps.BULLET_LIST_ITEM_LEVEL.set(props, listLevel(item))
            }
            visitor.setSpansForNodeOptional(item, length)
            if (visitor.hasNext(item)) visitor.ensureNewLine()
        }
    }

    override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
        builder.setFactory(ListContinuationItem::class.java) { configuration, props ->
            val theme = configuration.theme()
            if (CoreProps.LIST_ITEM_TYPE.require(props) == CoreProps.ListItemType.ORDERED) {
                val number = CoreProps.ORDERED_LIST_ITEM_NUMBER.require(props)
                UnmarkedOrderedSpan(theme, "$number${OrderedListDelimiterPlugin.DELIMITER.get(props, '.')}\u00A0")
            } else {
                UnmarkedBulletSpan(theme, CoreProps.BULLET_LIST_ITEM_LEVEL.require(props))
            }
        }
    }

    /** How many list items [node] sits inside, as `CorePlugin` counts the level of a bullet. */
    private fun listLevel(node: Node): Int = generateSequence(node.parent) { it.parent }.count { it is ListItem }

    private class UnmarkedBulletSpan(theme: MarkwonTheme, level: Int) : BulletListItemSpan(theme, level) {
        override fun drawLeadingMargin(
            c: Canvas,
            p: Paint,
            x: Int,
            dir: Int,
            top: Int,
            baseline: Int,
            bottom: Int,
            text: CharSequence,
            start: Int,
            end: Int,
            first: Boolean,
            layout: Layout,
        ) = Unit
    }

    private class UnmarkedOrderedSpan(theme: MarkwonTheme, number: String) : OrderedListItemSpan(theme, number) {
        override fun drawLeadingMargin(
            c: Canvas,
            p: Paint,
            x: Int,
            dir: Int,
            top: Int,
            baseline: Int,
            bottom: Int,
            text: CharSequence,
            start: Int,
            end: Int,
            first: Boolean,
            layout: Layout,
        ) = Unit
    }
}
