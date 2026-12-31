// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * S8-A204: only two fingers change the text size in Read mode. Android's scale detector also zooms for one
 * finger that taps twice and drags, and a tap that stops the moving page counts as the first of the two.
 *
 * The touches go to the reader's real list. A double tap on a word is taken by the selection before the
 * detector sees it, so the double tap here is on a code block, which cannot be selected.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MarkdownPreviewZoomFingersTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val newSizes = mutableListOf<Float>()
    private var downTime = 0L

    @Before
    fun show() {
        val code = (0 until CODE_LINES).joinToString("\n", "```\n", "\n```\n\n") { "code line $it" }
        val note = code + (0 until PARAGRAPHS).joinToString("") { "Paragraph $it has some words in it.\n\n" }
        compose.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            Box(Modifier.height(BOX_DP.dp)) {
                MarkdownPreview(
                    model = remember { renderer.readerModelFor(note) },
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                    onFontScaleChange = { newSizes += it },
                )
            }
        }
        repeat(SETTLE_PASSES) {
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
        // Or a moving page runs to its end inside the call that starts it.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS))
    }

    private fun <T : View> find(view: View, type: Class<T>): T? = when {
        type.isInstance(view) -> type.cast(view)
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), type) }
        else -> null
    }

    private val list: RecyclerView
        get() = find(compose.activity.window.decorView, RecyclerView::class.java)!!

    /** The size of the first paragraph on screen; the code block has a size of its own. */
    private fun textSize(): Float = (0 until list.childCount).map { list.getChildAt(it) }
        .firstNotNullOf { block -> find(block, TextView::class.java)?.takeIf { it.text.startsWith("Paragraph") } }
        .textSize

    private fun letPass(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    /** One touch event with a pointer at each of [ys]. */
    private fun send(action: Int, x: Float, vararg ys: Float, pen: Boolean = false) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val pointers = Array(ys.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = i
                toolType = if (pen) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val places = Array(ys.size) { i ->
            MotionEvent.PointerCoords().apply {
                this.x = x
                y = ys[i]
            }
        }
        val button = if (pen) MotionEvent.BUTTON_STYLUS_PRIMARY else 0
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, ys.size, pointers, places, 0, button, 1f, 1f, 0, 0, 0, 0,
        )
        compose.runOnUiThread { list.dispatchTouchEvent(event) }
        event.recycle()
    }

    /** A tap, and a wait after it: long enough that the next touch can be the second tap, and not too long. */
    private fun tap(x: Float, y: Float) {
        send(MotionEvent.ACTION_DOWN, x, y)
        letPass(FRAME_MS)
        send(MotionEvent.ACTION_UP, x, y)
        letPass(PAUSE_MS)
    }

    /** No time passes after the lift, so the page is still moving when the next touch comes. */
    private fun swipe(x: Float, from: Float, to: Float, pen: Boolean = false) {
        send(MotionEvent.ACTION_DOWN, x, from, pen = pen)
        for (step in 1..STEPS) {
            letPass(FRAME_MS)
            send(MotionEvent.ACTION_MOVE, x, from + (to - from) * step / STEPS, pen = pen)
        }
        send(MotionEvent.ACTION_UP, x, to, pen = pen)
    }

    private fun assertSizeIsKept(before: Float) {
        assertEquals("sizes stored", emptyList<Float>(), newSizes)
        assertEquals("the size on screen", before, textSize(), 0f)
    }

    @Test
    fun `quick swipes and a tap that stops the page leave the text size`() {
        val before = textSize()
        repeat(3) {
            swipe(MIDDLE, LOW, HIGH)
            assertEquals("precondition: the page moves", RecyclerView.SCROLL_STATE_SETTLING, list.scrollState)
            tap(MIDDLE, LOW)
            swipe(MIDDLE, LOW, HIGH)
        }
        assertSizeIsKept(before)
    }

    @Test
    fun `a double tap with a drag leaves the text size`() {
        val before = textSize()
        tap(MIDDLE, HIGH)
        swipe(MIDDLE, HIGH, LOW)
        assertSizeIsKept(before)
    }

    @Test
    fun `a pen dragged with its button down leaves the text size`() {
        val before = textSize()
        swipe(MIDDLE, HIGH, LOW, pen = true)
        assertSizeIsKept(before)
    }

    @Test
    fun `two fingers moving apart make the text larger, while they move and after`() {
        val before = textSize()
        val second = MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, MIDDLE, CENTER - NEAR)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl second), MIDDLE, CENTER - NEAR, CENTER + NEAR)
        for (step in 1..STEPS) {
            letPass(FRAME_MS)
            val apart = NEAR + (FAR - NEAR) * step / STEPS
            send(MotionEvent.ACTION_MOVE, MIDDLE, CENTER - apart, CENTER + apart)
        }
        assertTrue("larger while the fingers are down", textSize() > before)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl second), MIDDLE, CENTER - FAR, CENTER + FAR)
        send(MotionEvent.ACTION_UP, MIDDLE, CENTER - FAR)
        assertEquals("one new size is stored", 1, newSizes.size)
        assertTrue("and it is larger: $newSizes", newSizes.single() > 1f)
    }

    private companion object {
        const val PARAGRAPHS = 200
        const val CODE_LINES = 12
        const val BOX_DP = 600
        const val SETTLE_PASSES = 5
        const val STEPS = 5
        const val FRAME_MS = 10L
        const val PAUSE_MS = 80L
        const val MIDDLE = 500f
        const val HIGH = 400f
        const val LOW = 1400f
        const val CENTER = 900f
        const val NEAR = 150f
        const val FAR = 500f
    }
}
