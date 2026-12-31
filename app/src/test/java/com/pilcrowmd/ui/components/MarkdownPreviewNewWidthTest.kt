// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A214: the reader gets another width when the file panel beside it is hidden or shown. The word at the top
 * stays at the top, also deep inside one long paragraph, where the same pixels are other lines once the text
 * is wrapped again.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real letter widths, or the paragraph is too short to scroll in
@Config(qualifiers = "w1280dp-h800dp-xhdpi")
class MarkdownPreviewNewWidthTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val content = "First.\n\n" + (1..3000).joinToString(" ") { "word$it" } +
        (1..60).joinToString("") { "\n\nLater $it." }
    private var widthDp by mutableIntStateOf(WITH_PANEL)
    private var fontScale by mutableFloatStateOf(1f)

    private fun show(): RecyclerView {
        composeRule.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            Box(Modifier.width(widthDp.dp)) {
                MarkdownPreview(
                    model = remember { renderer.readerModelFor(content) },
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                    fontScale = fontScale,
                )
            }
        }
        settle()
        return checkNotNull(findList(composeRule.activity.window.decorView)) { "the reader never appeared" }
    }

    private fun settle() {
        repeat(DRAIN_PASSES) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun findList(view: View): RecyclerView? = when (view) {
        is ReaderFrame -> view.list
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findList(view.getChildAt(it)) }
        else -> null
    }

    /** The first and the last character of the long paragraph's top line, and that line's top in the list. */
    private fun topLine(list: RecyclerView): Triple<Int, Int, Int> {
        val block = list.layoutManager!!.findViewByPosition(1) as TextView
        val textTop = block.top + block.totalPaddingTop
        val line = block.layout.getLineForVertical(-textTop)
        val layout = block.layout
        return Triple(layout.getLineStart(line), layout.getLineEnd(line), textTop + layout.getLineTop(line))
    }

    private fun RecyclerView.scrollTo(block: Int, y: Int) {
        composeRule.runOnUiThread { (layoutManager as LinearLayoutManager).scrollToPositionWithOffset(block, y) }
        settle()
    }

    private fun resizeTo(width: Int) {
        widthDp = width
        settle()
    }

    @Test
    fun theWordAtTheTopStaysAndThereAndBackIsTheSamePlace() {
        val list = show()
        list.scrollTo(block = 1, y = DEEP_PX)
        val before = topLine(list)
        assertTrue("precondition: deep in the paragraph, at ${before.first}", before.first > 2000)

        repeat(TIMES) {
            resizeTo(WITHOUT_PANEL)
            val (start, end, top) = topLine(list)
            assertTrue("the word at ${before.first} is in $start to $end", before.first in start until end)
            assertEquals("the line stands where it stood", before.third, top)
            resizeTo(WITH_PANEL)
            assertEquals("and back", before, topLine(list))
        }
    }

    @Test
    fun aScrollInBetweenIsANewPlace() {
        val list = show()
        list.scrollTo(block = 1, y = DEEP_PX)
        resizeTo(WITHOUT_PANEL)
        composeRule.runOnUiThread { list.scrollBy(0, SCROLL_PX) }
        settle()
        val scrolledTo = topLine(list)

        resizeTo(WITH_PANEL)

        val (start, end, _) = topLine(list)
        assertTrue("${scrolledTo.first} is in $start to $end", scrolledTo.first in start until end)
    }

    /** Only the space under the long paragraph is left at the top; its new height must not move what follows. */
    @Test
    fun theTextUnderTheEndOfALongParagraphStays() {
        val list = show()
        list.scrollTo(block = 2, y = SPACE_PX)
        val long = list.layoutManager!!.findViewByPosition(1) as TextView
        assertTrue("precondition: its end is in sight", long.bottom > 0)
        assertTrue("precondition: but no line of it", long.bottom - long.totalPaddingBottom <= 0)

        for (width in listOf(WITHOUT_PANEL, WITH_PANEL, WITHOUT_PANEL)) {
            resizeTo(width)
            assertEquals("at $width dp", SPACE_PX, list.layoutManager!!.findViewByPosition(2)?.top)
        }
    }

    /** A zoom keeps the block and the pixels, so the list stands where it stood, over other words. */
    @Test
    fun aZoomInBetweenIsANewPlace() {
        val list = show()
        list.scrollTo(block = 1, y = DEEP_PX)
        val before = topLine(list)
        resizeTo(WITHOUT_PANEL)
        fontScale = 1.3f
        settle()
        val zoomedTo = topLine(list)
        assertTrue("precondition: other words at the top", before.first !in zoomedTo.first until zoomedTo.second)

        resizeTo(WITH_PANEL)

        val (start, end, _) = topLine(list)
        assertTrue("${zoomedTo.first} is in $start to $end", zoomedTo.first in start until end)
    }

    private companion object {
        const val WITH_PANEL = 640
        const val WITHOUT_PANEL = 1000
        const val DEEP_PX = -6000
        const val SPACE_PX = 6
        const val SCROLL_PX = -1500
        const val TIMES = 3
        const val DRAIN_PASSES = 8
    }
}
