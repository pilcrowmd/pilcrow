// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Typeface
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.res.ResourcesCompat
import com.pilcrowmd.export.PdfContentLayoutBuilder
import com.pilcrowmd.export.parseTopLevelBlocks
import com.pilcrowmd.testing.readerModelFor
import com.pilcrowmd.ui.components.MarkdownPreview
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.FontSet
import com.pilcrowmd.ui.theme.FontSets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** pilcrow#52: Read mode draws code in the font set's code font, the PDF in the default set's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeFontTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun face(set: FontSet): Typeface = ResourcesCompat.getFont(compose.activity, set.monoRegular)!!

    /** The paint [word] is measured and drawn with, from a text of 100 px in the default face. */
    private fun paints(text: CharSequence, word: String): List<TextPaint> {
        val spanned = text as Spanned
        val at = spanned.indexOf(word).also { check(it >= 0) { "'$word' not in '$spanned'" } }
        val spans = spanned.getSpans(at, at + 1, MetricAffectingSpan::class.java)
        fun paint(apply: MetricAffectingSpan.(TextPaint) -> Unit) =
            TextPaint().apply { textSize = BASE_PX }.also { p -> spans.forEach { it.apply(p) } }
        return listOf(paint { updateMeasureState(it) }, paint { updateDrawState(it) })
    }

    @Test
    fun `every kind of code is in the set's code font, at the size it had`() {
        val renderer = warmedMarkwonRenderer(compose.activity)
        for (set in FontSets.ALL) {
            val markwon = renderer.markwonFor(DarkColorScheme, codeFont = set.monoRegular)
            for ((kind, source) in KINDS) {
                for (paint in paints(markwon.render(markwon.parse(source)), "code")) {
                    assertEquals("${set.id}: $kind", face(set), paint.typeface)
                    assertEquals("${set.id}: $kind size", BASE_PX * MARKWON_CODE_SCALE, paint.textSize, 0.01f)
                }
            }
        }
    }

    @Test
    fun `each code font has its own instance, and the default one keeps the shared one`() {
        val renderer = warmedMarkwonRenderer(compose.activity)
        val book = renderer.markwonFor(DarkColorScheme, codeFont = FontSets.BOOK.monoRegular)
        assertSame(renderer.markwon, renderer.markwonFor(DarkColorScheme, codeFont = FontSets.MODERN.monoRegular))
        assertNotSame(renderer.markwon, book)
        assertSame(book, renderer.markwonFor(DarkColorScheme, codeFont = FontSets.BOOK.monoRegular))
    }

    @Test
    fun `the PDF draws code in the default set's code font`() {
        val renderer = warmedMarkwonRenderer(compose.activity)
        val builder = PdfContentLayoutBuilder(compose.activity, renderer.words)
        for (scale in listOf(1f, 1.5f)) {
            val markwon = renderer.printMarkwonFor(scale)
            for ((kind, source) in KINDS) {
                val node = parseTopLevelBlocks(markwon, source).first()
                val view = builder
                    .inflateMeasuredBlock(markwon, node, LayoutInflater.from(compose.activity), PAGE_PX, scale)
                val text = texts(view).first { "code" in it }
                paints(text, "code").forEach { assertEquals("$kind at $scale", face(FontSets.DEFAULT), it.typeface) }
            }
        }
    }

    @Test
    fun `picking another font set changes the code of the open document`() {
        assertNotEquals("the two sets have different code fonts", face(FontSets.CLASSIC), face(FontSets.BOOK))
        val set = mutableStateOf(FontSets.CLASSIC)
        compose.setContent {
            val renderer = remember { warmedMarkwonRenderer(compose.activity) }
            MarkdownPreview(
                model = remember { renderer.readerModelFor("Some `inline` text.\n\n```\nfenced\n```\n") },
                renderer = renderer,
                mermaidRenderer = NullMermaidRenderer,
                fontSet = set.value,
            )
        }
        fun assertCodeIn(expected: FontSet) {
            compose.waitForIdle()
            val shown = texts(compose.activity.window.decorView).toList()
            for (word in listOf("inline", "fenced")) {
                val text = shown.first { word in it }
                paints(text, word).forEach { assertEquals("$word, ${expected.id}", face(expected), it.typeface) }
            }
        }
        assertCodeIn(FontSets.CLASSIC)
        compose.runOnIdle { set.value = FontSets.BOOK }
        assertCodeIn(FontSets.BOOK)
    }

    private fun texts(view: View): Sequence<CharSequence> = sequence {
        if (view is TextView) yield(view.text)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(texts(view.getChildAt(i)))
    }

    private companion object {
        const val BASE_PX = 100f
        const val PAGE_PX = 1000

        /** Markwon's own size for code, inline and block, against the text around it. */
        const val MARKWON_CODE_SCALE = 0.87f

        val KINDS = mapOf(
            "fenced" to "```\ncode\n```",
            "indented" to "    code",
            "inline" to "a `code` b",
            "html code" to "a <code>code</code> b",
            "html kbd" to "a <kbd>code</kbd> b",
            "fenced in a quote" to "> ```\n> code\n> ```",
        )
    }
}
