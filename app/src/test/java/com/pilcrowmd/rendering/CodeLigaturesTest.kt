// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.export.PdfContentLayoutBuilder
import com.pilcrowmd.export.parseTopLevelBlocks
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.NO_CODE_LIGATURES
import org.commonmark.node.FencedCodeBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * GitHub #53: "Code ligatures". ON draws as it always has (nothing is set on the paint); OFF sets the font's
 * ligature features to none, in the reader (inline code, fenced and indented blocks), and in the PDF.
 *
 * The pixel tests draw real glyphs (NATIVE graphics) so the claim is about what is seen, not only about the
 * property: JetBrains Mono joins `->` and `!=` through `calt`, so the same text drawn with ligatures on and off
 * must differ, while text with no ligature in it must not.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeLigaturesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private val renderer by lazy { warmedMarkwonRenderer(context) }

    /** The paints the first character of [word] is measured and drawn with, from a plain one. */
    private fun paints(text: CharSequence, word: String): List<TextPaint> {
        val spanned = text as Spanned
        val at = spanned.indexOf(word).also { check(it >= 0) { "'$word' not in '$spanned'" } }
        val spans = spanned.getSpans(at, at + 1, MetricAffectingSpan::class.java)
        fun paint(apply: MetricAffectingSpan.(TextPaint) -> Unit) =
            TextPaint().also { p -> spans.forEach { it.apply(p) } }
        return listOf(paint { updateMeasureState(it) }, paint { updateDrawState(it) })
    }

    private fun markwon(ligatures: Boolean) =
        renderer.markwonFor(DarkColorScheme, codeFont = FontSets.CLASSIC.monoRegular, codeLigatures = ligatures)

    /** [source] drawn as the reader draws it, in the reading font and the code font, onto a bitmap. */
    private fun drawn(source: String, ligatures: Boolean): Bitmap {
        val markwon = markwon(ligatures)
        val view = TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
            text = markwon.render(markwon.parse(source))
        }
        return view.drawToBitmap()
    }

    private fun View.drawToBitmap(): Bitmap {
        measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        layout(0, 0, measuredWidth, measuredHeight)
        return Bitmap.createBitmap(measuredWidth, measuredHeight, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
    }

    @Test
    fun `every kind of code sets the off features on its paint when ligatures are off, and none when on`() {
        for ((kind, source) in KINDS) {
            val on = markwon(true)
            for (paint in paints(on.render(on.parse(source)), "code")) {
                assertNull("$kind, on", paint.fontFeatureSettings)
            }
            val off = markwon(false)
            for (paint in paints(off.render(off.parse(source)), "code")) {
                assertEquals("$kind, off", NO_CODE_LIGATURES, paint.fontFeatureSettings)
            }
        }
    }

    @Test
    fun `inline code with a ligature draws differently with ligatures on and off`() {
        val source = "Text `a -> b != c` text"
        assertFalse(drawn(source, ligatures = true).sameAs(drawn(source, ligatures = false)))
    }

    @Test
    fun `a fenced block with a ligature draws differently with ligatures on and off`() {
        val source = "```\na -> b != c\n```"
        assertFalse(drawn(source, ligatures = true).sameAs(drawn(source, ligatures = false)))
    }

    @Test
    fun `code with no ligature in it draws the same with ligatures on and off`() {
        for (source in listOf("Text `ab` text", "```\nab\n```")) {
            assertTrue(source, drawn(source, ligatures = true).sameAs(drawn(source, ligatures = false)))
        }
    }

    @Test
    fun `ligatures on is the shared instance as before, and off has an instance of its own`() {
        val off = renderer.markwonFor(DarkColorScheme, codeLigatures = false)
        assertSame(renderer.markwon, renderer.markwonFor(DarkColorScheme, codeLigatures = true))
        assertNotSame(renderer.markwon, off)
        assertSame(off, renderer.markwonFor(DarkColorScheme, codeLigatures = false))
        assertNotSame(off, renderer.markwonFor(DarkColorScheme, codeFont = FontSets.BOOK.monoRegular))
    }

    // The fenced block's own TextView is what draws a block in the reader, and is written on every bind.
    private fun holderWith(ligatures: Boolean, source: String): FencedCodeBlockEntry.Holder {
        val entry = FencedCodeBlockEntry(context, codeLigatures = ligatures)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
        // The ON instance, so the spans leave the paint alone and only the view can switch ligatures off.
        val markwon = renderer.markwonFor(DarkColorScheme, codeFont = FontSets.CLASSIC.monoRegular)
        entry.bindHolder(markwon, holder, parseTopLevelBlocks(markwon, source).first() as FencedCodeBlock)
        return holder
    }

    @Test
    fun `a fenced block's view draws without ligatures when off, whatever the spans say`() {
        val source = "```\na -> b != c\n```"
        val on = holderWith(true, source)
        val off = holderWith(false, source)
        assertNull(on.codeView.fontFeatureSettings)
        assertEquals(NO_CODE_LIGATURES, off.codeView.fontFeatureSettings)
        assertFalse(on.codeView.drawToBitmap().sameAs(off.codeView.drawToBitmap()))
    }

    @Test
    fun `the print Markwon sets the off features only when asked`() {
        for (scale in listOf(1f, 1.5f)) {
            val on = renderer.printMarkwonFor(scale)
            val off = renderer.printMarkwonFor(scale, codeLigatures = false)
            assertNotSame(on, off)
            for ((kind, source) in KINDS) {
                paints(on.render(on.parse(source)), "code").forEach { assertNull("$kind, on", it.fontFeatureSettings) }
                paints(off.render(off.parse(source)), "code").forEach {
                    assertEquals("$kind, off, at $scale", NO_CODE_LIGATURES, it.fontFeatureSettings)
                }
            }
        }
    }

    @Test
    fun `the PDF's code block view takes the off features from the export`() {
        val source = "```\ncode\n```"
        for (ligatures in listOf(true, false)) {
            val builder = PdfContentLayoutBuilder(context, renderer.words).also { it.codeLigatures = ligatures }
            val markwon = renderer.printMarkwonFor(1f, codeLigatures = ligatures)
            val node = parseTopLevelBlocks(markwon, source).first()
            val view = builder.inflateMeasuredBlock(markwon, node, LayoutInflater.from(context), PAGE_PX, 1f)
            val codeView = textViews(view).first { "code" in it.text }
            assertEquals(
                "ligatures $ligatures",
                if (ligatures) null else NO_CODE_LIGATURES,
                codeView.fontFeatureSettings,
            )
        }
    }

    @Test
    fun `a pooled code block from a ligature export is not reused by the next without them`() {
        val source = "```\ncode\n```"
        val builder = PdfContentLayoutBuilder(context, renderer.words)
        fun bind(ligatures: Boolean): String? {
            builder.codeLigatures = ligatures
            val markwon = renderer.printMarkwonFor(1f, codeLigatures = ligatures)
            val node = parseTopLevelBlocks(markwon, source).first()
            val view = builder.inflateMeasuredBlock(markwon, node, LayoutInflater.from(context), PAGE_PX, 1f)
            return textViews(view).first { "code" in it.text }.fontFeatureSettings
        }
        assertNull(bind(true))
        assertEquals(NO_CODE_LIGATURES, bind(false))
        assertNull(bind(true))
    }

    private fun textViews(view: View): Sequence<TextView> = sequence {
        if (view is TextView) yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(textViews(view.getChildAt(i)))
    }

    private companion object {
        const val TEXT_SP = 18f
        const val WIDTH_PX = 900
        const val PAGE_PX = 1000

        val KINDS = mapOf(
            "fenced" to "```\ncode\n```",
            "indented" to "    code",
            "inline" to "a `code` b",
            "html code" to "a <code>code</code> b",
            "html kbd" to "a <kbd>code</kbd> b",
        )
    }
}
