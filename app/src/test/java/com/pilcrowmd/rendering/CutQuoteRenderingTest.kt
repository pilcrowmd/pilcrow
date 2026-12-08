// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.text.Spanned
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.CalloutBlock
import com.pilcrowmd.domain.markdown.CalloutContinuation
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.ReaderWords
import io.noties.markwon.Markwon
import org.commonmark.node.BlockQuote
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A107: a quote or callout cut by [ParagraphSplitter] is drawn as one. Through the real Markwon:
 * the title is painted once, the pieces meet with no gap, and the PDF tree keeps the block whole.
 */
@RunWith(RobolectricTestRunner::class)
class CutQuoteRenderingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon: Markwon by lazy { buildPilcrowMarkwon(context) }

    private fun words(tag: String, chars: Int): String = buildString {
        var i = 0
        while (length < chars) append("$tag${i++} ")
    }.trimEnd()

    private fun quote(body: String) = body.lines().joinToString("\n") { "> $it" }

    /** The blocks of [source] as the reader has them (cut, then callouts made), unlinked, with their seams. */
    private fun cut(source: String): Pair<List<Node>, ParagraphSeams> {
        val document = markwon.parse(source)
        val seams = ParagraphSplitter.split(document, ::calloutTitleSource)
        ReaderDocument.transform(
            document,
            splitLongParagraphs = false,
            inlineSource = ::calloutTitleSource,
            seams = seams,
        )
        val blocks = generateSequence(document.firstChild) { it.next }.toList()
        blocks.forEach { it.unlink() }
        return blocks to seams
    }

    private fun squash(text: CharSequence) = text.toString().replace(Regex("\\s+"), "")

    @Test
    fun `the text of a cut quote adds up to the whole quote, and the pieces are quotes`() {
        val source = quote(words("q", 34_000))
        val whole = markwon.render(markwon.parse(source))
        val (blocks, _) = cut(source)

        assertTrue("cut into ${blocks.size}", blocks.size > 1)
        assertTrue(blocks.all { it is BlockQuote })
        assertEquals(squash(whole), squash(blocks.joinToString("") { markwon.render(it) }))
    }

    @Test
    fun `a cut callout paints its title once and the continuations paint none`() {
        val (blocks, _) = cut(quote("[!NOTE] Mine\n" + words("c", 34_000)))
        val rendered = blocks.map { markwon.render(it) }

        assertTrue(blocks.size > 1)
        assertTrue(blocks.first() is CalloutBlock && blocks.first() !is CalloutContinuation)
        assertTrue(blocks.drop(1).all { it is CalloutContinuation })
        assertEquals(1, rendered.count { it.toString().contains("Mine") })
        rendered.drop(1).forEach {
            val titles = (it as Spanned).getSpans(0, it.length, CalloutTitleSpan::class.java)
            assertEquals(0, titles.size)
        }
    }

    @Test
    fun `the pieces of a cut quote and a cut callout meet with no block gap and keep the outer one`() {
        listOf(quote(words("q", 20_000)), quote("[!TIP]\n" + words("t", 20_000))).forEach { source ->
            val (blocks, seams) = cut(source)
            val state = ParagraphSeamState().also { it.seams = seams }
            val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
            val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
            val tv = holder.textView

            assertTrue(blocks.size >= 3)
            entry.bindHolder(markwon, holder, blocks[1])
            assertEquals("a middle piece has no top gap, not even the box's", 0, tv.paddingTop)
            assertFalse(tv.includeFontPadding)

            entry.bindHolder(markwon, holder, blocks.first())
            val gap = (ProseBlockEntry.PROSE_VERTICAL_PADDING_DP * context.resources.displayMetrics.density).toInt()
            assertTrue("the first piece keeps its top gap", tv.paddingTop >= gap)
        }
    }

    @Test
    fun `the PDF tree keeps the long quote and the long callout whole`() {
        listOf(quote(words("q", 34_000)), quote("[!NOTE]\n" + words("c", 34_000))).forEach { source ->
            val document = ReaderTree.build(markwon, source, plain = false)
            val blocks = generateSequence(document.firstChild) { it.next }.toList()
            assertEquals(1, blocks.size)
            assertFalse(blocks.single() is CalloutContinuation)
        }
    }

    @Test
    fun `every piece of a cut quote has the quote bar, and a seam gets the bar through its padding`() {
        val (blocks, seams) = cut(quote(words("q", 34_000)))
        val state = ParagraphSeamState().also { it.seams = seams }
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))

        assertTrue(blocks.size > 2)
        blocks.forEach {
            val rendered = markwon.render(it) as Spanned
            assertEquals(
                "a quote bar on every piece",
                1,
                rendered.getSpans(0, rendered.length, io.noties.markwon.core.spans.BlockQuoteSpan::class.java).size,
            )
        }
        entry.bindHolder(markwon, holder, blocks.first())
        assertTrue("first piece: bar only below", holder.textView.background is QuoteSeamBar)
        entry.bindHolder(markwon, holder, blocks[1])
        assertTrue("a middle piece: bar above and below", holder.textView.background is QuoteSeamBar)
        entry.bindHolder(markwon, holder, blocks.last())
        assertTrue("the last piece: bar above", holder.textView.background is QuoteSeamBar)
    }

    @Test
    fun `a nested quote that is cut keeps a quote bar on every piece`() {
        val (blocks, _) = cut(quote(quote(words("n", 20_000))))
        val bars = blocks.sumOf {
            val rendered = markwon.render(it) as Spanned
            rendered.getSpans(0, rendered.length, io.noties.markwon.core.spans.BlockQuoteSpan::class.java).size
        }
        assertTrue(blocks.size > 1)
        // Two bars on every piece: the outer quote's and the nested one's.
        assertEquals(blocks.size * 2, bars)
    }

    @Test
    fun `a seam in a loose list takes no more top padding than one in a tight list`() {
        fun topAtSeam(source: String): Int {
            val (blocks, seams) = cut(source)
            val state = ParagraphSeamState().also { it.seams = seams }
            val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
            val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
            assertTrue(blocks.all { it is ListBlock })
            entry.bindHolder(markwon, holder, blocks[1])
            return holder.textView.paddingTop
        }
        // Markwon draws a loose list as it draws a tight one (one line break between items), so the
        // seam has no gap of its own to keep (S8-A107).
        val loose = (0 until 6).joinToString("\n\n") { "- ${words("i$it" + "w", 5_000)}" }
        val tight = (0 until 6).joinToString("\n") { "- ${words("i$it" + "w", 5_000)}" }

        assertEquals(0, topAtSeam(tight))
        assertEquals(0, topAtSeam(loose))
    }

    @Test
    fun `a callout that is only a title above a long paragraph has no blank line under the title`() {
        val (blocks, seams) = cut(quote("[!NOTE]\n\n" + words("t", 9_000)))
        val state = ParagraphSeamState().also { it.seams = seams }
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))

        assertTrue("got ${blocks.size} pieces", blocks.size >= 3)
        assertTrue(blocks.drop(1).all { it is CalloutContinuation })
        entry.bindHolder(markwon, holder, blocks[1])
        assertEquals("nothing but the title above, so no gap", 0, holder.textView.paddingTop)
    }

    @Test
    fun `a callout cut between two paragraphs keeps the blank line at the seam`() {
        val (blocks, seams) = cut(quote("[!NOTE]\n" + words("a", 5_000) + "\n\n" + words("b", 5_000)))
        val state = ParagraphSeamState().also { it.seams = seams }
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))

        assertEquals(2, blocks.size)
        entry.bindHolder(markwon, holder, blocks[1])
        assertTrue("the paragraph break keeps its line", holder.textView.paddingTop > 0)
    }
}
