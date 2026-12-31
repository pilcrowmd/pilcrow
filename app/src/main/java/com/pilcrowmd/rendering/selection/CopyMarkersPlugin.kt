// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import com.pilcrowmd.rendering.OrderedListDelimiterPlugin
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.core.CoreProps
import io.noties.markwon.ext.tasklist.TaskListItem
import io.noties.markwon.ext.tasklist.TaskListProps
import org.commonmark.node.ListItem

/** The marker a list item shows, as text: Markwon draws it and never writes it. This span draws nothing. */
internal class ListMarkerSpan(val marker: String)

/**
 * M-163: puts a [ListMarkerSpan] on every list item, so a copy can write the "-", "1." or "[ ]" the reader
 * sees. Must be registered after the list and task-list plugins, whose own spans it adds to.
 */
internal class CopyMarkersPlugin : AbstractMarkwonPlugin() {
    override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
        builder.appendFactory(ListItem::class.java) { _, props ->
            if (CoreProps.LIST_ITEM_TYPE.require(props) == CoreProps.ListItemType.ORDERED) {
                val number = CoreProps.ORDERED_LIST_ITEM_NUMBER.require(props)
                ListMarkerSpan("$number${OrderedListDelimiterPlugin.DELIMITER.get(props, '.')} ")
            } else {
                ListMarkerSpan("- ")
            }
        }
        builder.appendFactory(TaskListItem::class.java) { _, props ->
            ListMarkerSpan(if (TaskListProps.DONE.get(props, false)) "- [x] " else "- [ ] ")
        }
    }
}
