// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import com.pilcrowmd.domain.markdown.ReaderWords
import io.noties.markwon.Markwon
import io.noties.markwon.core.spans.BulletListItemSpan
import io.noties.markwon.core.spans.OrderedListItemSpan
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A106: a list cut by [ParagraphSplitter] is drawn as one list. Through the real Markwon: every
 * item has its bullet or number once, the numbers run on across the cut, the rest of a cut item is
 * indented like it and has no marker, the gap at a seam is the item gap, and the PDF tree keeps the
 * list whole.
 */
@RunWith(RobolectricTestRunner::class)
class CutListRenderingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon: Markwon by lazy { buildPilcrowMarkwon(context) }

    private fun words(tag: String, chars: Int): String = buildString {
        var i = 0
        while (length < chars) append("$tag${i++} ")
    }.trimEnd()

    private fun bulletSource(items: Int, chars: Int) =
        (0 until items).joinToString("\n") { "- ${words("b$it", chars)}" }

    private fun orderedSource(items: Int, chars: Int, start: Int) =
        (0 until items).joinToString("\n") { "${start + it}. ${words("o$it", chars)}" }

    /** The blocks of [source] after the reader's cut, unlinked as the adapter does, with their seams. */
    private fun cut(source: String): Pair<List<Node>, com.pilcrowmd.domain.markdown.ParagraphSeams> {
        val document = markwon.parse(source)
        val seams = ParagraphSplitter.split(document)
        val blocks = generateSequence(document.firstChild) { it.next }.toList()
        blocks.forEach { it.unlink() }
        return blocks to seams
    }

    private fun spans(rendered: CharSequence): List<Any> =
        (rendered as Spanned).getSpans(0, rendered.length, Any::class.java).toList()

    private fun numberOf(span: OrderedListItemSpan): String =
        OrderedListItemSpan::class.java.getDeclaredField("number").also { it.isAccessible = true }.get(span) as String

    private fun squash(text: CharSequence) = text.toString().replace(Regex("\\s+"), "")

    @Test
    fun `every item of a cut bullet list has its bullet once, and the text adds up to the whole list`() {
        val source = bulletSource(4, 17_000)
        val whole = markwon.render(markwon.parse(source))
        val (blocks, _) = cut(source)
        val rendered = blocks.map { markwon.render(it) }

        assertTrue("cut into ${blocks.size} blocks", blocks.size > 4)
        val all = rendered.flatMap { spans(it) }
        assertEquals("one bullet per item", 4, all.count { it.javaClass == BulletListItemSpan::class.java })
        assertTrue("the rest of a cut item has an indent", all.any { it.javaClass.simpleName == "UnmarkedBulletSpan" })
        assertEquals(squash(whole), squash(rendered.joinToString("")))
    }

    @Test
    fun `the rest of a cut item is indented as far as its item`() {
        val (blocks, _) = cut(bulletSource(1, 20_000))
        val all = blocks.map { markwon.render(it) }.flatMap { spans(it) }.filterIsInstance<LeadingMarginSpan>()

        val marked = all.single { it.javaClass == BulletListItemSpan::class.java }
        val rest = all.filter { it.javaClass.simpleName == "UnmarkedBulletSpan" }
        assertTrue(rest.isNotEmpty())
        rest.forEach { assertEquals(marked.getLeadingMargin(true), it.getLeadingMargin(true)) }
    }

    @Test
    fun `an ordered list that is cut still reads 5 to 14 once each`() {
        val (blocks, _) = cut(orderedSource(10, 17_000, 5))
        val numbers = blocks.map { markwon.render(it) }.flatMap { spans(it) }
            .filter { it.javaClass == OrderedListItemSpan::class.java }
            .map { numberOf(it as OrderedListItemSpan) }

        assertTrue(blocks.size > 10)
        assertEquals((5..14).map { "$it. " }, numbers.map { it.replace(' ', ' ') })
    }

    @Test
    fun `the pieces of a cut list meet with no block gap and keep the outer one`() {
        val (blocks, seams) = cut(bulletSource(3, 17_000))
        assertTrue(blocks.all { it is ListBlock })
        val state = ParagraphSeamState().also { it.seams = seams }
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, seams = state)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
        val tv = holder.textView
        val gap = (ProseBlockEntry.PROSE_VERTICAL_PADDING_DP * context.resources.displayMetrics.density).toInt()
        assertTrue(gap > 0)

        entry.bindHolder(markwon, holder, blocks.first())
        assertEquals("the first piece keeps the top gap", gap, tv.paddingTop)
        assertTrue(tv.includeFontPadding)
        assertEquals(
            "the first piece ends flush with the next",
            seamBottomPadding(tv.paint.fontMetricsInt, tv.lineSpacingMultiplier, false, true),
            tv.paddingBottom,
        )

        entry.bindHolder(markwon, holder, blocks[1])
        assertEquals("a middle piece has no top gap", 0, tv.paddingTop)
        assertFalse(tv.includeFontPadding)
        assertEquals(
            seamBottomPadding(tv.paint.fontMetricsInt, tv.lineSpacingMultiplier, true, true),
            tv.paddingBottom,
        )

        entry.bindHolder(markwon, holder, blocks.last())
        assertEquals(0, tv.paddingTop)
        val fm = tv.paint.fontMetricsInt
        assertEquals("the last piece keeps the bottom gap", gap + (fm.bottom - fm.descent), tv.paddingBottom)
    }

    @Test
    fun `the PDF tree keeps the long list whole`() {
        val source = bulletSource(20, 17_000)
        val document = ReaderTree.build(markwon, source, plain = false)

        val blocks = generateSequence(document.firstChild) { it.next }.toList()
        assertEquals(1, blocks.size)
        assertEquals(20, generateSequence(blocks.single().firstChild) { it.next }.count())
    }

    @Test
    fun `a task list item over the budget is cut, keeps one checkbox, and does not crash the cut`() {
        // The task-list plugin turns the item into a TaskListItem, which is not a ListItem.
        val source = "- [x] ${words("t", 20_000)}\n- [ ] second\n"
        val (blocks, _) = cut(source)
        val rendered = blocks.map { markwon.render(it) }

        assertTrue("cut into ${blocks.size} blocks", blocks.size > 2)
        val all = rendered.flatMap { spans(it) }
        assertEquals("one checkbox per item", 2, all.count { it.javaClass.simpleName == "TaskListSpan" })
        assertTrue(all.any { it.javaClass.simpleName == "UnmarkedBulletSpan" })
    }

    @Test
    fun `the rest of a wide numbered item is indented as far as its number`() {
        val (blocks, _) = cut("10000) ${words("w", 20_000)}\n")
        val views = blocks.map { block ->
            android.widget.TextView(context).also { markwon.setParsedMarkdown(it, markwon.render(block)) }
        }

        val margins = views.flatMap { tv ->
            spans(tv.text).filterIsInstance<OrderedListItemSpan>().map {
                it.javaClass.simpleName to
                    it.getLeadingMargin(true)
            }
        }
        val marked = margins.single { it.first == "OrderedListItemSpan" }.second
        val rest = margins.filter { it.first == "UnmarkedOrderedSpan" }
        assertTrue(rest.isNotEmpty())
        rest.forEach { assertEquals(marked, it.second) }
    }
}
