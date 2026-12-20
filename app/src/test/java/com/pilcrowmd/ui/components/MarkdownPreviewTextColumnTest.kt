// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.pilcrowmd.domain.folders.OpenFileLine
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * S8-A144 T10: on a wide screen the reader's text is a centred column, made with side padding on the list.
 * The list itself keeps the whole width (a swipe in the margins still scrolls), the padding is the same on
 * both sides, and the open-file line is moved in with it. With no limit given nothing changes.
 *
 * S8-A159: the column is a width in dp (Reading width), so the text size changes how many words fit on a
 * line, never the column; a new width applies to the open reader at once.
 *
 * The screen is 1280 dp wide at xhdpi (2560 px) and the column is 680 dp of text (1360 px, 1440 px with
 * its margins), so the padding is well over 0 and the width is what decides it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class MarkdownPreviewTextColumnTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val content = (1..10).joinToString("\n\n") { "Paragraph number $it." }
    private val noteLine = OpenFileLine("plan.md", listOf("Notes"))

    private var widthDp by mutableIntStateOf(1280)
    private var fontScale by mutableFloatStateOf(1f)
    private var textWidthDp by mutableStateOf<Int?>(null)

    private fun show(maxTextWidthDp: Int?): ReaderFrame {
        textWidthDp = maxTextWidthDp
        composeRule.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            Box(Modifier.width(widthDp.dp)) {
                MarkdownPreview(
                    model = remember { renderer.readerModelFor(content) },
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                    openFile = noteLine,
                    fontScale = fontScale,
                    maxTextWidthDp = textWidthDp,
                )
            }
        }
        settle()
        return checkNotNull(findFrame(composeRule.activity.window.decorView)) { "the reader never appeared" }
    }

    private fun settle() {
        repeat(DRAIN_PASSES) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun findFrame(view: View): ReaderFrame? = when (view) {
        is ReaderFrame -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findFrame(view.getChildAt(it)) }
        else -> null
    }

    @Test
    fun aLimitCentresTheTextAndTheListKeepsItsWholeWidth() {
        val frame = show(maxTextWidthDp = MEDIUM_DP)
        val list = frame.list

        assertTrue("the list was laid out", list.width > 0)
        assertEquals("the list keeps the whole width", frame.width, list.width)
        assertTrue("the text is narrower than the list", list.paddingLeft > 0)
        assertEquals("centred", list.paddingLeft, list.paddingRight)
        assertFalse("the margins still scroll", list.clipToPadding)
        // The block is as wide as the list less the padding on both sides.
        val block = list.findViewHolderForAdapterPosition(0)!!.itemView
        assertEquals(list.width - 2 * list.paddingLeft, block.width)
        // What is left for the text, once the block's own side padding is taken off, is the chosen width.
        val text = block as TextView
        assertEquals(MEDIUM_DP * 2, block.width - text.paddingStart - text.paddingEnd)
        // The open-file line starts where the text does.
        val params = frame.caption.layoutParams as FrameLayout.LayoutParams
        assertEquals(list.paddingLeft, params.marginStart)
        assertEquals(list.paddingRight, params.marginEnd)
    }

    @Test
    fun theColumnKeepsItsWidthWhenTheListIsResized() {
        val frame = show(maxTextWidthDp = MEDIUM_DP)
        val before = frame.list.findViewHolderForAdapterPosition(0)!!.itemView.width
        val paddingBefore = frame.list.paddingLeft

        // Only the list's width changes: nothing in the reader's own parameters does, so nothing
        // recomposes the reader, and the padding can follow only from the list being measured again.
        widthDp = 1000
        settle()

        assertEquals("the list was resized", 2000, frame.list.width)
        assertTrue("less room, less padding", frame.list.paddingLeft < paddingBefore)
        val after = frame.list.findViewHolderForAdapterPosition(0)!!.itemView.width
        assertEquals("the column is as wide as it was", before, after)
    }

    @Test
    fun aSmallerOrLargerTextKeepsTheColumnWidth() {
        // S8-A159: on main the column was 65 characters of the text's own width, so a smaller text narrowed it.
        val frame = show(maxTextWidthDp = MEDIUM_DP)
        val atDefault = frame.list.findViewHolderForAdapterPosition(0)!!.itemView.width
        assertEquals("680 dp of text + the 20 dp margins", (MEDIUM_DP + 40) * 2, atDefault)

        fontScale = 0.85f
        settle()
        assertEquals("85 %", atDefault, frame.list.findViewHolderForAdapterPosition(0)!!.itemView.width)

        fontScale = 1.6f
        settle()
        assertEquals("160 %", atDefault, frame.list.findViewHolderForAdapterPosition(0)!!.itemView.width)
    }

    @Test
    fun aNewReadingWidthAppliesToTheOpenReader() {
        // S8-A159: Settings writes the width while a document is open; the reader takes it without reopening.
        val frame = show(maxTextWidthDp = MEDIUM_DP)
        val atMedium = frame.list.paddingLeft

        textWidthDp = NARROW_DP
        settle()
        assertEquals("Narrow: wider margins", atMedium + (MEDIUM_DP - NARROW_DP), frame.list.paddingLeft)

        textWidthDp = null
        settle()
        assertEquals("Wide: no side padding", 0, frame.list.paddingLeft)
    }

    @Test
    fun noLimitLeavesTheListAsItWas() {
        val frame = show(maxTextWidthDp = null)

        assertEquals(0, frame.list.paddingLeft)
        assertEquals(0, frame.list.paddingRight)
        assertTrue(frame.list.clipToPadding)
        assertEquals(0, (frame.caption.layoutParams as FrameLayout.LayoutParams).marginStart)
    }

    private companion object {
        const val DRAIN_PASSES = 8
        const val MEDIUM_DP = 680
        const val NARROW_DP = 520
    }
}
