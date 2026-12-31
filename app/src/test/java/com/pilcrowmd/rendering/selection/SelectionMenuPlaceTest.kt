// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.app.Activity
import android.graphics.Rect
import android.view.ActionMode
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * S8-A214: hiding the file panel gives the reader another width and the text another margin. Nothing is scrolled
 * and nothing is selected anew, so the menu over the selected words has to be told that they moved.
 */
@RunWith(RobolectricTestRunner::class)
class SelectionMenuPlaceTest {

    /** Stands in for Android's floating menu: asks where the words are when it opens and when it is told to. */
    private class Around(activity: Activity) : FrameLayout(activity) {
        val asked = mutableListOf<Rect>()

        override fun startActionModeForChild(child: View, callback: ActionMode.Callback, type: Int): ActionMode {
            val mode = mockk<ActionMode>(relaxed = true)
            val ask = { (callback as ActionMode.Callback2).onGetContentRect(mode, child, Rect().also(asked::add)) }
            every { mode.invalidateContentRect() } answers { ask() }
            ask()
            return mode
        }
    }

    @Test
    fun `the menu follows the words when only the margin beside them changes`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val reader = SelectionTestReader(activity, "one two three")
        val around = Around(activity)
        (reader.list.parent as ViewGroup).removeView(reader.list)
        around.addView(reader.list)
        activity.setContentView(around)
        reader.settle()
        reader.holdAndLift(reader.at(0, "two"))
        assertTrue("precondition: the menu is open", around.asked.isNotEmpty())
        val before = around.asked.last()

        reader.list.setPadding(MARGIN, 0, MARGIN, 0)
        val width = reader.list.width + 2 * MARGIN
        reader.list.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(reader.list.height, View.MeasureSpec.EXACTLY),
        )
        reader.list.layout(0, 0, width, reader.list.height)
        reader.idle()

        assertEquals(before.left + MARGIN, around.asked.last().left)
        assertEquals("the words themselves did not move down", before.top, around.asked.last().top)
    }

    private companion object {
        const val MARGIN = 180
    }
}
