// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pilcrowmd.testing.readerModelFor
import com.pilcrowmd.ui.components.MarkdownPreview
import com.pilcrowmd.ui.theme.NO_CODE_LIGATURES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** GitHub #53: switching "Code ligatures" changes the code of the document that is open in the reader. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeLigaturesPreviewTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun texts(view: View): Sequence<TextView> = sequence {
        if (view is TextView) yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(texts(view.getChildAt(i)))
    }

    /** The features the paint of [word] ends with, from its spans and, for a block, from its own view. */
    private fun featuresOf(word: String): Pair<String?, String?> {
        val view = texts(compose.activity.window.decorView).first { word in it.text }
        val spanned = view.text as Spanned
        val at = spanned.indexOf(word)
        val paint = TextPaint()
        spanned.getSpans(at, at + 1, MetricAffectingSpan::class.java).forEach { it.updateDrawState(paint) }
        return paint.fontFeatureSettings to view.fontFeatureSettings
    }

    @Test
    fun `switching ligatures off redraws the open document's inline code and fenced blocks, and on restores them`() {
        val ligatures = mutableStateOf(true)
        compose.setContent {
            val renderer = remember { warmedMarkwonRenderer(compose.activity) }
            MarkdownPreview(
                model = remember { renderer.readerModelFor("Some `inline` text.\n\n```\nfenced\n```\n") },
                renderer = renderer,
                mermaidRenderer = NullMermaidRenderer,
                codeLigatures = ligatures.value,
            )
        }
        compose.waitForIdle()
        assertEquals(null to null, featuresOf("inline"))
        assertEquals(null to null, featuresOf("fenced"))

        compose.runOnIdle { ligatures.value = false }
        compose.waitForIdle()
        assertEquals(NO_CODE_LIGATURES, featuresOf("inline").first)
        assertEquals(NO_CODE_LIGATURES, featuresOf("fenced").first)
        assertEquals(NO_CODE_LIGATURES, featuresOf("fenced").second)

        compose.runOnIdle { ligatures.value = true }
        compose.waitForIdle()
        assertNull(featuresOf("inline").first)
        assertEquals(null to null, featuresOf("fenced"))
    }
}
