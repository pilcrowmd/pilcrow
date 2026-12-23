// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableString
import android.text.style.ReplacementSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** S8-A171: which word a long-press beside the text picks. The gesture itself is in [BlockSelectionTest]. */
@RunWith(RobolectricTestRunner::class)
class NearestWordTest {

    private fun pick(text: SpannableString, offset: Int, line: IntRange = text.indices): String? =
        nearestWord(text, offset, line, Locale.ENGLISH)?.let { text.substring(it.first, it.last + 1) }

    private fun pick(text: String, offset: Int, line: IntRange = text.indices) =
        pick(SpannableString(text), offset, line)

    @Test
    fun punctuationIsNotAWord() {
        assertEquals("end", pick("The end...", 10))
        assertEquals("quoted", pick("\"quoted\" text", 0))
    }

    @Test
    fun thePressedLineWinsOverANearerWordOnTheNext() {
        // Offset at the end of line one; "x" of line two is 1 away, "far" is 5.
        assertEquals("far", pick("far ....\nx", 8, 0..8))
    }

    @Test
    fun aLineWithNoWordFallsBackToTheBlock() {
        assertEquals("one", pick("one\n\n\n\nsecond", 4, 4..4))
    }

    @Test
    fun textDrawnAsSomethingElseIsSkipped() {
        val text = SpannableString("Area is x2")
        text.setSpan(
            object : ReplacementSpan() {
                override fun getSize(p: Paint, t: CharSequence?, s: Int, e: Int, fm: Paint.FontMetricsInt?) = 10
                override fun draw(
                    c: Canvas,
                    t: CharSequence?,
                    s: Int,
                    e: Int,
                    x: Float,
                    top: Int,
                    y: Int,
                    bottom: Int,
                    p: Paint,
                ) = Unit
            },
            8,
            10,
            0,
        )
        assertEquals("is", pick(text, 10))
    }

    @Test
    fun aBlockWithNoWordGivesNone() = assertNull(pick("... !", 3))
}
