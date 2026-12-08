// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.AdapterBlocks
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.PreviewLineHeightMultiplier
import io.noties.markwon.core.spans.CodeBlockSpan
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.node.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TreeMap

/**
 * S8-A103: a `==marked==` run and a search hit stand on a box that runs from the font's ascent to its
 * descent around the baseline, not on the whole line box. The reader's lines carry extra leading
 * (`setLineSpacing(0f, 1.35f)`), and the stock `BackgroundColorSpan` fills all of it, so colour showed
 * under the text.
 *
 * Every test draws a real TextView to a bitmap and reads back which rows hold an exact colour, so the
 * guarantee is a painted pixel, not "a span exists". The page colour is opaque and differs from every
 * colour under test, so a pixel that matches one of them can only have come from its box.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class HighlightBoxTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon = buildPilcrowMarkwon(context, DarkColorScheme)
    private val highlight = DarkColorScheme.highlight.toArgb()

    /** The painted extent of one colour on one layout line, in layout coordinates (rows) and pixels (columns). */
    private class Painted(val left: Int, val top: Int, val right: Int, val bottom: Int, val count: Int)

    private class Drawn(val tv: TextView, val bitmap: Bitmap) {
        private val pad get() = tv.totalPaddingTop

        /** Where [colour] is painted on [line]; null when it is not. [xFrom, xTo) limits the columns. */
        fun of(colour: Int, line: Int, xFrom: Int = 0, xTo: Int = bitmap.width): Painted? {
            val layout = tv.layout
            val rowFrom = (layout.getLineTop(line) + pad).coerceAtLeast(0)
            val rowTo = (layout.getLineBottom(line) + pad).coerceAtMost(bitmap.height)
            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var bottom = Int.MIN_VALUE
            var count = 0
            for (y in rowFrom until rowTo) {
                for (x in xFrom.coerceAtLeast(0) until xTo.coerceAtMost(bitmap.width)) {
                    if (bitmap.getPixel(x, y) != colour) continue
                    count++
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y - pad)
                    bottom = maxOf(bottom, y - pad)
                }
            }
            return if (count == 0) null else Painted(left, top, right, bottom, count)
        }
    }

    /**
     * How the TextView stores its text: [FLAT] is the default `SpannableString`, whose margins Layout draws
     * in the order they were set; [BUILDER] is the reader's prose (`KeepSpannableFactory`, M-322), a
     * `SpannableStringBuilder` whose margins Layout draws in the order of where they start.
     */
    private enum class Mode { FLAT, BUILDER }

    private object BuilderFactory : Spannable.Factory() {
        override fun newSpannable(source: CharSequence): Spannable = SpannableStringBuilder(source)
    }

    /** Runs [check] once per [Mode]; a failure message says which mode failed. */
    private fun inBothModes(check: (Mode) -> Unit) {
        for (mode in Mode.entries) {
            try {
                check(mode)
            } catch (e: AssertionError) {
                throw AssertionError("[$mode mode] ${e.message}", e)
            }
        }
    }

    private fun newView(mode: Mode = Mode.FLAT): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
        setLineSpacing(0f, PreviewLineHeightMultiplier)
        if (mode == Mode.BUILDER) setSpannableFactory(BuilderFactory)
    }

    private fun layOut(tv: TextView) {
        tv.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        tv.layout(0, 0, WIDTH, tv.measuredHeight)
    }

    /** The markdown as the reader draws prose: Markwon's text, reader line spacing, 600 px wide. */
    private fun view(markdown: String, search: SearchHighlight? = null, mode: Mode = Mode.FLAT): TextView {
        val tv = newView(mode)
        markwon.setParsedMarkdown(tv, markwon.toMarkdown(markdown))
        if (search != null) {
            SearchHighlighter.highlight(tv, search, blockIsFocused = true, occurrenceBase = 0)
        }
        layOut(tv)
        assertEquals(
            "fixture: the text is stored as the mode says",
            mode == Mode.BUILDER,
            tv.text is SpannableStringBuilder,
        )
        return tv
    }

    private fun draw(tv: TextView): Drawn {
        val bitmap = Bitmap.createBitmap(WIDTH, tv.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PAGE)
        tv.draw(canvas)
        return Drawn(tv, bitmap)
    }

    private fun search(query: String) = SearchHighlight(
        query = query,
        focusedPosition = 0,
        focusedOccurrence = 0,
        otherColor = OTHER,
        focusedColor = FOCUSED,
    )

    private fun assertBand(what: String, painted: Painted?, baseline: Int, ascent: Float, descent: Float) {
        assertNotNull("$what: nothing painted on the line", painted)
        val top = (baseline + ascent).toDouble()
        val bottom = (baseline + descent).toDouble()
        assertEquals("$what: top of the box, baseline $baseline", top, painted!!.top.toDouble(), 1.0)
        // The last painted row is inclusive; the box's edge is where that row ends.
        assertEquals("$what: bottom of the box, baseline $baseline", bottom, painted.bottom + 1.0, 1.0)
    }

    @Test
    fun `the highlight box runs from the font ascent to the font descent`() = inBothModes { mode ->
        val phrase = "a marked phrase that is long enough to wrap over several lines of this narrow view " +
            "and then some more"
        val tv = view("$FILLER\n\nbefore ==$phrase== after\n\n$FILLER", mode = mode)
        val text = tv.text.toString()
        val layout = tv.layout
        val first = layout.getLineForOffset(text.indexOf(phrase))
        val last = layout.getLineForOffset(text.indexOf(phrase) + phrase.length - 1)
        assertTrue("fixture: the phrase wraps over 3 lines or more, got ${last - first + 1}", last - first >= 2)
        val line = (first + last) / 2
        assertTrue("fixture: a middle line of the view", line > 0 && line < layout.lineCount - 1)
        val metrics = tv.paint.fontMetrics
        val baseline = layout.getLineBaseline(line)
        val extra = layout.getLineBottom(line) - (baseline + metrics.descent)
        assertTrue("fixture: the line has extra leading under the text, got $extra", extra >= MIN_LEADING)

        val painted = draw(tv).of(highlight, line)
        assertBand("highlight on line $line", painted, baseline, metrics.ascent, metrics.descent)
        val lineBottom = layout.getLineBottom(line)
        assertTrue(
            "the box must stop at least $MIN_LEADING px above the line bottom $lineBottom, ends at ${painted!!.bottom}",
            lineBottom - painted.bottom >= MIN_LEADING,
        )
    }

    @Test
    fun `a search hit gets the same box and its colour wins over the highlight`() = inBothModes { mode ->
        val tv = view("$FILLER\n\nfind ==zebra== now\n\n$FILLER", search("zebra"), mode)
        val text = tv.text.toString()
        val start = text.indexOf("zebra")
        val end = start + "zebra".length
        val layout = tv.layout
        val line = layout.getLineForOffset(start)
        assertEquals("fixture: the hit stays on one line", line, layout.getLineForOffset(end - 1))
        assertTrue("fixture: a middle line of the view", line > 0 && line < layout.lineCount - 1)
        val metrics = tv.paint.fontMetrics
        val drawn = draw(tv)

        val baseline = layout.getLineBaseline(line)
        assertBand("hit on line $line", drawn.of(FOCUSED, line), baseline, metrics.ascent, metrics.descent)
        val pad = tv.totalPaddingLeft
        val from = (layout.getPrimaryHorizontal(start) + pad).toInt() + 1
        val to = (layout.getPrimaryHorizontal(end) + pad).toInt() - 1
        assertEquals(
            "the highlight colour must not show inside the hit's columns $from..$to",
            0,
            drawn.of(highlight, line, from, to)?.count ?: 0,
        )
    }

    @Test
    fun `the box does not move the text`() {
        val longRun = "and a longer marked run that wraps on to a second line"
        val markdown = "$FILLER\n\nfind ==zebra== now ==$longRun==\n\n$FILLER"
        val marked = view(markdown, search("zebra"))
        val text = marked.text as Spanned
        val boxes = text.getSpans(0, text.length, Any::class.java).filter { it.javaClass.simpleName in BOX_SPANS }
        assertTrue("fixture: the text carries box spans to strip", boxes.isNotEmpty())

        val plain = SpannableStringBuilder(text)
        boxes.forEach(plain::removeSpan)
        assertTrue(
            "fixture: every box span was stripped",
            plain.getSpans(0, plain.length, Any::class.java).none { it.javaClass.simpleName in BOX_SPANS },
        )
        val bare = newView()
        markwon.setParsedMarkdown(bare, plain)
        layOut(bare)

        val a = marked.layout
        val b = bare.layout
        assertEquals("lineCount", b.lineCount, a.lineCount)
        for (n in 0 until a.lineCount) {
            assertEquals("line $n top", b.getLineTop(n), a.getLineTop(n))
            assertEquals("line $n baseline", b.getLineBaseline(n), a.getLineBaseline(n))
            assertEquals("line $n bottom", b.getLineBottom(n), a.getLineBottom(n))
            assertEquals("line $n left", b.getLineLeft(n), a.getLineLeft(n), 0f)
            assertEquals("line $n right", b.getLineRight(n), a.getLineRight(n), 0f)
        }
        assertEquals("view height", bare.measuredHeight, marked.measuredHeight)
    }

    @Test
    fun `a search hit inside inline code and inside a fenced-code-style background is visible`() = inBothModes { mode ->
        val cases = listOf("inline code" to "run `some code here` now", "fenced code" to "```\nsome code here\n```")
        for ((what, markdown) in cases) {
            val tv = view(markdown, search("code"), mode)
            val line = tv.layout.getLineForOffset(tv.text.toString().indexOf("code"))
            val painted = draw(tv).of(FOCUSED, line)?.count ?: 0
            assertTrue("$what: the hit colour must be painted on line $line, got $painted pixels", painted > MIN_PIXELS)
        }
    }

    @Test
    fun `a search hit inside an inline code chip recolours the chip's rows`() = inBothModes { mode ->
        val chip = DarkColorScheme.inlineCodeBg.toArgb()
        val markdown = "$FILLER\n\nrun `some code here` now\n\n$FILLER"
        val plain = view(markdown, mode = mode)
        val start = plain.text.toString().indexOf("code")
        val line = plain.layout.getLineForOffset(start)
        assertTrue("fixture: a middle line", line > 0 && line < plain.layout.lineCount - 1)
        // The chip's own rows on that line, read at the columns of "some", left of the hit.
        val padLeft = plain.totalPaddingLeft
        val someFrom = (plain.layout.getPrimaryHorizontal(start - 5) + padLeft).toInt() + 1
        val someTo = (plain.layout.getPrimaryHorizontal(start - 1) + padLeft).toInt() - 1
        val chipRows = draw(plain).of(chip, line, someFrom, someTo)
        assertNotNull("fixture: the chip is painted on line $line", chipRows)

        val tv = view(markdown, search("code"), mode)
        val hit = draw(tv).of(FOCUSED, line)
        assertNotNull("the hit colour must be painted on line $line", hit)
        val lineTop = tv.layout.getLineTop(line)
        val chipTop = chipRows!!.top.toDouble()
        assertEquals("hit top equals the chip's top, line top $lineTop", chipTop, hit!!.top.toDouble(), 1.0)
        assertEquals("hit bottom equals the chip's bottom", chipRows.bottom.toDouble(), hit.bottom.toDouble(), 1.0)
    }

    @Test
    fun `right-to-left text gets a box inside the line`() = inBothModes { mode ->
        val phrase = "وهذه العبارة المميزة طويلة بما يكفي لتلتف على أكثر من سطر واحد داخل العرض الضيق"
        val tv = view("هذه فقرة عربية قصيرة ==$phrase== وبعدها نص عادي إضافي للنهاية والخاتمة", mode = mode)
        val text = tv.text.toString()
        val layout = tv.layout
        val first = layout.getLineForOffset(text.indexOf(phrase))
        val last = layout.getLineForOffset(text.indexOf(phrase) + phrase.length - 1)
        assertTrue("fixture: the phrase wraps over 2 lines or more, got ${last - first + 1}", last - first >= 1)
        val metrics = tv.paint.fontMetrics
        val drawn = draw(tv)
        val pad = tv.totalPaddingLeft
        for (line in first..last) {
            val painted = drawn.of(highlight, line)
            assertBand("rtl line $line", painted, layout.getLineBaseline(line), metrics.ascent, metrics.descent)
            val lineLeft = layout.getLineLeft(line) + pad
            val lineRight = layout.getLineRight(line) + pad
            assertTrue(
                "rtl line $line: columns ${painted!!.left}..${painted.right} must stay inside $lineLeft..$lineRight",
                painted.left >= lineLeft - 1 && painted.right <= lineRight + 1,
            )
        }
    }

    @Test
    fun `a heading's box follows the heading font`() = inBothModes { mode ->
        val tv = view("# Marked ==heading== text", mode = mode)
        val text = tv.text as Spanned
        val start = text.toString().indexOf("heading")
        val paint = TextPaint(tv.paint)
        text.getSpans(start, start + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(paint) }
        val heading = paint.fontMetrics
        val body = tv.paint.fontMetrics
        val headingHeight = heading.descent - heading.ascent
        val bodyHeight = body.descent - body.ascent
        assertTrue(
            "fixture: the heading font is taller than the body font, $headingHeight vs $bodyHeight",
            headingHeight > bodyHeight + MIN_LEADING,
        )
        val line = tv.layout.getLineForOffset(start)
        val baseline = tv.layout.getLineBaseline(line)
        assertBand("heading line $line", draw(tv).of(highlight, line), baseline, heading.ascent, heading.descent)
    }

    @Test
    fun `a search hit on a footnote marker still shows its box`() {
        val text = SpannableString("See1 here.").apply {
            setSpan(FootnoteMarkerSpan(density = 2f), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(TextBoxSpan(FOCUSED), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            TextBoxPainterSpan.cover(this)
        }
        val tv = newView()
        tv.setText(text, TextView.BufferType.SPANNABLE)
        layOut(tv)
        assertTrue(
            "the box colour must show beside the marker's own box",
            (draw(tv).of(FOCUSED, 0)?.count ?: 0) > MIN_PIXELS,
        )
    }

    /** A mark on nothing but a replacement takes the band of the font around it, here a doubled one. */
    @Test
    fun `a box on a footnote marker alone follows the font of the text around it`() {
        val text = SpannableString("See1 here.").apply {
            setSpan(RelativeSizeSpan(2f), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(FootnoteMarkerSpan(density = 2f), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(TextBoxSpan(FOCUSED), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            TextBoxPainterSpan.cover(this)
        }
        val tv = newView()
        tv.setText(text, TextView.BufferType.SPANNABLE)
        layOut(tv)
        val doubled = TextPaint(tv.paint).apply { textSize *= 2 }.fontMetrics
        val body = tv.paint.fontMetrics
        assertTrue("fixture: the doubled font is clearly taller", body.ascent - doubled.ascent >= MIN_LEADING)
        // The marker's own box covers the middle of the column; the band's top and bottom rows show.
        assertBand("marker", draw(tv).of(FOCUSED, 0), tv.layout.getLineBaseline(0), doubled.ascent, doubled.descent)
    }

    private fun painterStarts(text: CharSequence): List<Int> = (text as Spanned)
        .getSpans(0, text.length, TextBoxPainterSpan::class.java)
        .map { text.getSpanStart(it) }
        .sorted()

    /** The start of the paragraph (text between line breaks) that holds [offset]. */
    private fun paragraphStart(text: CharSequence, offset: Int): Int = text.lastIndexOf('\n', offset - 1) + 1

    @Test
    fun `each paragraph with a mark has one painter, from the paragraph's start`() {
        val marked = markwon.toMarkdown("a ==b== c")
        val one = (marked as Spanned).getSpans(0, marked.length, TextBoxPainterSpan::class.java).single()
        assertEquals("one paragraph: starts at 0", 0, marked.getSpanStart(one))
        assertEquals("one paragraph: ends at the text's end", marked.length, marked.getSpanEnd(one))

        val two = markwon.toMarkdown("first paragraph\n\nsecond ==marked== here")
        val second = two.toString().indexOf("second")
        assertTrue("fixture: the paragraphs are on separate lines", two.toString().substring(0, second).contains('\n'))
        assertEquals("only the paragraph with a mark has a painter", listOf(second), painterStarts(two))

        val plain = painterStarts(markwon.toMarkdown("some plain words"))
        assertEquals("no mark, no hit: no painter", emptyList<Int>(), plain)
    }

    @Test
    fun `a mark that crosses a hard line break has a painter on each of its paragraphs`() {
        val text = markwon.toMarkdown("==a  \nb==")
        val lineBreak = text.toString().indexOf('\n')
        assertTrue(
            "fixture: the rendered text holds a line break inside the mark, got <$text>",
            lineBreak in 1 until text.length - 1,
        )
        assertEquals("a painter per paragraph of the mark", listOf(0, lineBreak + 1), painterStarts(text))
    }

    @Test
    fun `search hits in three lines of a code block get a painter from each line's start`() = inBothModes { mode ->
        val tv = view("```\nzebra one\nzebra two\nzebra three\n```", search("zebra"), mode)
        val text = tv.text.toString()
        val hits = Regex("zebra").findAll(text).map { it.range.first }.toList()
        assertEquals("fixture: three hits", 3, hits.size)
        val lineStarts = hits.map { paragraphStart(text, it) }
        assertEquals("fixture: the hits are on three different lines", 3, lineStarts.toSet().size)
        assertEquals("a painter from the start of each hit's line", lineStarts, painterStarts(tv.text))
    }

    @Test
    fun `a search over marked text leaves one painter per paragraph with a mark or a hit`() = inBothModes { mode ->
        val markdown = "a ==zebra== b\n\nsecond ==zebra== line\n\nthird zebra line\n\nfourth line"
        val tv = view(markdown, search("zebra"), mode)
        val text = tv.text.toString()
        val starts = painterStarts(tv.text)
        assertEquals("no two painters start together: $starts", starts.size, starts.toSet().size)
        assertEquals(
            "a painter for each of the three paragraphs with a mark or a hit",
            listOf("a ", "second", "third").map { text.indexOf(it) },
            starts,
        )

        val same = view("a ==b== c", search("b"), mode)
        assertEquals("a search on marked text adds no second painter", listOf(0), painterStarts(same.text))
        val plainHit = view("some plain words", search("plain"), mode)
        assertEquals("a hit on unmarked text gets one", listOf(0), painterStarts(plainHit.text))
        val noHit = view("some plain words", search("zzz"), mode)
        assertEquals("a search with no hit, no painter", emptyList<Int>(), painterStarts(noHit.text))
    }

    @Test
    fun `addParagraphs lists each paragraph the range touches, line break included`() {
        fun paragraphs(text: String, start: Int, end: Int): Map<Int, Int> =
            TreeMap<Int, Int>().also { TextBoxPainterSpan.addParagraphs(text, start, end, it) }

        assertEquals(mapOf(3 to 6), paragraphs("ab\ncd\nef", 4, 5))
        assertEquals(mapOf(0 to 3, 3 to 6, 6 to 8), paragraphs("ab\ncd\nef", 1, 7))
        assertEquals(emptyMap<Int, Int>(), paragraphs("ab\ncd\nef", 0, 0))
        assertEquals(mapOf(0 to 5), paragraphs("abcde", 1, 3))
    }

    @Test
    fun `a search hit in quoted code is painted by the real prose entry`() {
        val markdown =
            "> A quote with ==a marked part== and code:\n>\n> ```\n> zebra in quoted code\n> second line\n> ```"
        val blocks = AdapterBlocks.of(ReaderTree.build(markwon, markdown, plain = false))
        // The adapter binds each block on its own, detached from the document.
        blocks.forEach { it.unlink() }
        assertEquals("fixture: the quote is one block, got ${blocks.map { it.javaClass.simpleName }}", 1, blocks.size)

        val hit = SearchHighlight(query = "zebra", focusedPosition = -1, otherColor = FOCUSED, focusedColor = FOCUSED)
        val entry = ProseBlockEntry(context, ReaderWords.ENGLISH, searchHighlight = hit)
        val holder = entry.createHolder(LayoutInflater.from(context), FrameLayout(context))
        entry.bindHolder(markwon, holder, blocks.single())
        val tv = holder.textView
        assertTrue("fixture: the reader's prose view stores a builder", tv.text is SpannableStringBuilder)
        val text = tv.text as Spanned
        assertTrue("fixture: a code-block fill", text.getSpans(0, text.length, CodeBlockSpan::class.java).isNotEmpty())
        layOut(tv)
        val line = tv.layout.getLineForOffset(text.toString().indexOf("zebra"))
        val painted = draw(tv).of(FOCUSED, line)?.count ?: 0
        assertTrue("the hit colour must be painted on line $line, got $painted pixels", painted > MIN_PIXELS)
    }

    @Test
    fun `a marked run in a table cell carries a painter`() {
        fun cells(node: Node): List<TableCell> = buildList {
            var child = node.firstChild
            while (child != null) {
                if (child is TableCell) add(child) else addAll(cells(child))
                child = child.next
            }
        }

        // Cells in reading order: the two header cells, then the marked one.
        val cell = cells(markwon.parse("| h | i |\n|---|---|\n| ==x== | y |\n"))[2]
        val rendered = markwon.render(cell)
        assertEquals(1, rendered.getSpans(0, rendered.length, TextBoxSpan::class.java).size)
        assertEquals(1, rendered.getSpans(0, rendered.length, TextBoxPainterSpan::class.java).size)
    }

    /** What a layout reports for line 0 and the view around it, to compare two renderings of one text. */
    private fun geometry(tv: TextView): List<String> {
        val l = tv.layout
        return listOf(
            "measuredHeight=${tv.measuredHeight}",
            "layout.height=${l.height}",
            "lineCount=${l.lineCount}",
            "top=${l.getLineTop(0)}",
            "baseline=${l.getLineBaseline(0)}",
            "bottom=${l.getLineBottom(0)}",
            "left=${l.getLineLeft(0)}",
            "right=${l.getLineRight(0)}",
        )
    }

    @Test
    fun `a single line keeps its place with a box`() {
        val cases = listOf(
            "marked paragraph" to Pair("one ==marked== line", null),
            "marked heading" to Pair("# one ==marked== heading", null),
            "search hit" to Pair("one zebra line", search("zebra")),
            "search hit on a mark" to Pair("one ==zebra== line", search("zebra")),
        )
        for ((what, case) in cases) {
            val (markdown, search) = case
            val marked = view(markdown, search)
            val text = marked.text as Spanned
            val boxes = text.getSpans(0, text.length, Any::class.java).filter { it.javaClass.simpleName in BOX_SPANS }
            assertTrue("$what: fixture: the text carries box spans", boxes.isNotEmpty())
            assertEquals("$what: fixture: one line", 1, marked.layout.lineCount)

            val plain = SpannableStringBuilder(text)
            boxes.forEach(plain::removeSpan)
            val bare = newView()
            markwon.setParsedMarkdown(bare, plain)
            layOut(bare)

            val withBox = geometry(marked)
            val without = geometry(bare)
            val classes = "marked=${marked.layout.javaClass.simpleName} bare=${bare.layout.javaClass.simpleName}"
            assertEquals("$what ($classes)", without, withBox)
        }
    }

    @Test
    fun `a search hit in a code block inside a quote that also holds a mark is visible`() = inBothModes { mode ->
        val tv = view("> a ==marked== line\n>\n> ```\n> zebra code\n> ```", search("zebra"), mode)
        val text = tv.text as Spanned
        assertTrue("fixture: a code-block fill", text.getSpans(0, text.length, CodeBlockSpan::class.java).isNotEmpty())
        assertTrue("fixture: a mark", text.getSpans(0, text.length, TextBoxSpan::class.java).size >= 2)
        val line = tv.layout.getLineForOffset(text.toString().indexOf("zebra"))
        val painted = draw(tv).of(FOCUSED, line)?.count ?: 0
        assertTrue("the hit colour must be painted on line $line, got $painted pixels", painted > MIN_PIXELS)
    }

    @Test
    fun `the box starts and ends at the marked words in a list item and a quote`() = inBothModes { mode ->
        val cases = listOf(
            "list item" to "- item with ==marked part== here",
            "quote" to "> quote with ==marked part== here",
        )
        for ((what, markdown) in cases) {
            val tv = view(markdown, mode = mode)
            val start = tv.text.toString().indexOf("marked part")
            val end = start + "marked part".length
            val layout = tv.layout
            val line = layout.getLineForOffset(start)
            assertEquals("$what: fixture: the words stay on one line", line, layout.getLineForOffset(end - 1))
            val painted = draw(tv).of(highlight, line)
            assertNotNull("$what: nothing painted on line $line", painted)
            val pad = tv.totalPaddingLeft
            assertEquals("$what: left edge", layout.getPrimaryHorizontal(start) + pad, painted!!.left.toFloat(), 1.5f)
            assertEquals("$what: right edge", layout.getPrimaryHorizontal(end) + pad, painted.right + 1f, 1.5f)
        }
    }

    private companion object {
        const val WIDTH = 600
        const val TEXT_SP = 18f
        const val MIN_LEADING = 3
        const val MIN_PIXELS = 20

        // Opaque and distinct from each other and from the dark scheme's highlight, so an exact match is a box.
        const val PAGE = 0xFF102030.toInt()
        const val OTHER = 0xFF3366CC.toInt()
        const val FOCUSED = 0xFFCC3366.toInt()

        const val FILLER = "Some plain filler words that run on across a few lines of the view so that " +
            "the part under test sits on a line with neighbours above and below it."
        val BOX_SPANS = setOf("BackgroundColorSpan", "TextBoxSpan", "TextBoxPainterSpan")
    }
}
