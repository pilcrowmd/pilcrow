// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.rendering.mermaid.MermaidDiagramRenderer
import com.pilcrowmd.rendering.mermaid.MermaidStyle
import com.pilcrowmd.rendering.mermaid.WebViewMermaidRenderer
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.commonmark.node.FencedCodeBlock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * S8-A201: a diagram drawn before has its final height from the bind on, and one that cannot be drawn shows
 * its source at once.
 *
 * The renderer is the real one. Its page never answers in Robolectric, so once a picture has left the cache
 * ([WebViewMermaidRenderer.trim]) the panel can only show what the renderer still knows.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MermaidHeightTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val renderer = WebViewMermaidRenderer(context)
    private val diagram = FencedCodeBlock().apply {
        info = "mermaid"
        literal = "flowchart TD\n  A --> B\n"
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `a diagram that left the cache keeps the height of its picture`() {
        finished(picture())
        val drawn = bind()
        assertTrue("precondition: the picture shows", drawn.mermaidImage.drawable is BitmapDrawable)

        renderer.trim()
        val again = bind()

        assertFalse("not drawn yet", again.mermaidImage.drawable is BitmapDrawable)
        assertEquals(heightOf(drawn), heightOf(again))
        assertNotEquals("precondition: not the height of an empty panel", heightOf(bind(other())), heightOf(drawn))
    }

    @Test
    fun `it keeps the height when the theme changes`() {
        finished(picture())
        val drawn = bind()

        val light = bind(colors = LightColorScheme)

        assertFalse("not drawn yet in these colours", light.mermaidImage.drawable is BitmapDrawable)
        assertEquals(heightOf(drawn), heightOf(light))
    }

    @Test
    fun `a diagram that could not be drawn shows its source at once the next time`() {
        finished(null)
        renderer.trim()

        val again = bind()

        assertEquals(View.VISIBLE, again.codeScroll.visibility)
        assertEquals(View.VISIBLE, again.mermaidCaption.visibility)
        assertEquals(View.GONE, again.mermaidImage.visibility)
        val height = heightOf(again)
        finished(null) // the answer of a render: the same source
        assertEquals(height, heightOf(bind()))
    }

    @Test
    fun `when the engine does not answer, the source shows at once the next time and the render is tried again`() {
        val slow = WebViewMermaidRenderer(context, timeoutMs = 100)
        val style = MermaidStyle.from(DarkColorScheme)
        assertEquals("precondition: empty at first", View.GONE, bind(with = slow).codeScroll.visibility)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

        val again = bind(with = slow)

        assertEquals(View.VISIBLE, again.codeScroll.visibility)
        assertEquals(View.VISIBLE, again.mermaidCaption.visibility)
        assertTrue("tried again, not taken as broken", again.mermaidJob!!.isActive)

        // A diagram that was drawn once keeps its room, whatever the engine does later.
        slow.finishedForTest(diagram.literal, WIDTH, style, picture())
        slow.trim()
        bind(with = slow)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(KnownPicture.Shown(PICTURE_WIDTH, PICTURE_HEIGHT), slow.known(diagram.literal, WIDTH, style))
    }

    @Test
    fun `a diagram that can be drawn after all takes the place of its source`() {
        val late = LateRenderer()
        val entry = entry(MermaidDiagrams(late, scope))
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
        entry.bindMermaid(markwon, holder, diagram)
        assertEquals("the source first", View.VISIBLE, holder.codeScroll.visibility)
        late.answer.complete(picture())
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(holder.mermaidImage.drawable is BitmapDrawable)
        assertEquals(View.VISIBLE, holder.mermaidImage.visibility)
        assertEquals(View.GONE, holder.codeScroll.visibility)
        assertEquals(View.GONE, holder.copyButton.visibility)
        assertEquals(View.GONE, holder.mermaidCaption.visibility)
    }

    @Test
    fun `nothing is known for another width`() {
        finished(picture())
        val style = MermaidStyle.from(DarkColorScheme)

        assertEquals(KnownPicture.Shown(PICTURE_WIDTH, PICTURE_HEIGHT), renderer.known(diagram.literal, WIDTH, style))
        assertNull(renderer.known(diagram.literal, WIDTH + 100, style))
    }

    /** Knows the diagram as one that could not be drawn, and then draws it when told. */
    private class LateRenderer : MermaidDiagramRenderer {
        val answer = CompletableDeferred<Bitmap?>()

        override fun known(source: String, widthPx: Int, style: MermaidStyle) = KnownPicture.Placeholder(false)

        override suspend fun render(source: String, widthPx: Int, style: MermaidStyle): Bitmap? = answer.await()
    }

    private val markwon by lazy { buildPilcrowMarkwon(context, DarkColorScheme) }

    private fun entry(mermaid: MermaidDiagrams, colors: PilcrowColorScheme = DarkColorScheme) =
        FencedCodeBlockEntry(context, colorScheme = colors, mermaid = mermaid)

    private fun bind(
        node: FencedCodeBlock = diagram,
        colors: PilcrowColorScheme = DarkColorScheme,
        with: WebViewMermaidRenderer = renderer,
    ) = entry(MermaidDiagrams(with, scope), colors).let { entry ->
        entry.createHolder(LayoutInflater.from(context), FrameLayout(context)).also {
            entry.bindMermaid(markwon, it, node)
        }
    }

    /** A render of [diagram] in the Dark colours came to [bitmap]. */
    private fun finished(bitmap: Bitmap?) =
        renderer.finishedForTest(diagram.literal, WIDTH, MermaidStyle.from(DarkColorScheme), bitmap)

    private fun other() = FencedCodeBlock().apply {
        info = "mermaid"
        literal = "flowchart TD\n  C --> D\n"
    }

    private fun picture() = Bitmap.createBitmap(PICTURE_WIDTH, PICTURE_HEIGHT, Bitmap.Config.ARGB_8888)

    private fun heightOf(holder: FencedCodeBlockEntry.Holder): Int {
        holder.itemView.measure(
            MeasureSpec.makeMeasureSpec(SCREEN, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return holder.itemView.measuredHeight
    }

    private companion object {
        /** What the entry asks for on Robolectric's 320 px wide screen: the renderer's smallest width. */
        const val WIDTH = 320
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 777
        const val SCREEN = 320
    }
}
