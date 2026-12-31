// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd

import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.MainActivityRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A200: the real activity's inflater makes every plain `TextView` of a layout AppCompat's own, which brings
 * its emoji support. The reader's text view is named in its layouts, so it has to be one itself.
 */
@RunWith(RobolectricTestRunner::class)
class ReaderTextViewClassTest {

    @get:Rule
    val mainActivity = MainActivityRule()

    @Test
    fun `the reader's prose and footnotes are AppCompat text views in the real activity`() {
        val activity = mainActivity.build().setup().get()
        val blocks = listOf(
            R.layout.adapter_default_prose to R.id.text_view,
            R.layout.adapter_footnote to R.id.footnote_body,
        )
        for ((layout, id) in blocks) {
            val block = activity.layoutInflater.inflate(layout, FrameLayout(activity), false)
            val view = block.findViewById<TextView>(id)
            assertTrue(view.javaClass.name, view is AppCompatTextView)
            assertTrue("emoji support", (view as AppCompatTextView).isEmojiCompatEnabled)
        }
    }

    @Test
    fun `the PDF's blocks, inflated without an activity, get no emoji support`() {
        val app = ApplicationProvider.getApplicationContext<PilcrowApplication>()
        val view = LayoutInflater.from(app).inflate(R.layout.adapter_default_prose, FrameLayout(app), false)

        assertFalse((view as AppCompatTextView).isEmojiCompatEnabled)
        assertNull("as a plain TextView", view.transformationMethod)
    }
}
