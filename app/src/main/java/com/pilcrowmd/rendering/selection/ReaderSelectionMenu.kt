// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.annotation.StringRes
import com.pilcrowmd.R

/** What the menu over a selection offers, in this order, before the entries of other apps. */
internal enum class SelectionCommand(@StringRes val title: Int) {
    COPY(R.string.render_code_copy),
    SELECT_ALL(android.R.string.selectAll),
    SHARE(R.string.selection_share),
}

/**
 * Android's floating menu over the selection. It only shows and hides: closing it, by us or by the system,
 * never ends the selection. [bounds] is what it must not cover, or null when nothing selected is on screen.
 * The apps are asked for each time it opens, so one that was installed or removed meanwhile is right.
 */
internal class ReaderSelectionMenu(
    private val view: View,
    private val bounds: () -> Rect?,
    private val onCommand: (SelectionCommand) -> Unit,
    private val onOtherApp: (OtherAppEntry) -> Unit,
) {
    private var mode: ActionMode? = null

    fun show() {
        if (bounds() == null) return hide()
        val open = mode
        if (open == null) {
            mode = view.startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            open.invalidateContentRect()
        }
    }

    fun hide() {
        val open = mode
        mode = null
        open?.finish()
    }

    private val callback = object : ActionMode.Callback2() {
        private var otherApps = emptyList<OtherAppEntry>()

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            SelectionCommand.entries.forEach { menu.add(Menu.NONE, it.ordinal, it.ordinal, it.title) }
            otherApps = view.context.otherAppEntries()
            otherApps.forEachIndexed { i, app -> (OWN + i).let { menu.add(Menu.NONE, it, it, app.title) } }
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val id = item.itemId
            if (id < OWN) onCommand(SelectionCommand.entries[id]) else onOtherApp(otherApps[id - OWN])
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            if (this@ReaderSelectionMenu.mode === mode) this@ReaderSelectionMenu.mode = null
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            bounds()?.let(outRect::set)
        }
    }

    private companion object {
        /** How many entries are ours: the ids and places after them belong to the other apps. */
        val OWN = SelectionCommand.entries.size
    }
}
