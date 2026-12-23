// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.domain.markdown.NestingLimit
import com.pilcrowmd.domain.markdown.PlainTextChunks
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.model.SearchMatch
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.domain.usecase.findSearchMatches
import com.pilcrowmd.export.PdfExporter
import com.pilcrowmd.export.topLevelBlocksForMode
import com.pilcrowmd.testing.failureOnStack
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * NEW-11, end to end: a document nested deeper than the stack can walk is shown as plain text — no
 * throw anywhere a user can reach it, and every character of it on screen — while ordinary nesting
 * still renders as Markdown.
 *
 * Drives the reader the way the renderer fuzz harness does: the production Markwon chain and adapter,
 * the list populated exactly as `Preview.kt` populates it (the ViewModel's [PrepareReaderModelUseCase]
 * → its `<details>` sections → `setParsedMarkdown`), every item bound, measured, laid out and drawn;
 * then the TOC parse and search, and the PDF export. The test thread's stack is ~1 MB, far below the
 * app's main thread, so an overflow shows up here at a smaller depth than on a device — 400 nested `>`
 * was the fuzz suite's first one.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeepNestingReaderTest {

    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    /** One reader item as painted: its holder, its text, and how many search highlights it carries. */
    private class PaintedItem(val holder: Any, val text: String, val highlights: Int)

    /** Every item, bound and drawn with [query] highlighted, in adapter order. */
    private fun renderInReader(markdown: String, query: String = ""): List<PaintedItem> {
        val items = bindEveryItem(markdown, query)
        shadowOf(Looper.getMainLooper()).idle()
        parseTocAndSearch(markdown)
        return items
    }

    /** [renderInReader] without idling the main looper, so it can run on a thread of its own. */
    private fun bindEveryItem(markdown: String, query: String = ""): List<PaintedItem> {
        val markwon = buildPilcrowMarkwon(activity)
        val details = DetailsState()
        val adapter = RecyclerAdapterEntries.buildMarkdownAdapter(
            activity,
            markwon,
            searchHighlight = SearchHighlight(query = query),
            details = details,
        )
        // The reader model, prepared as the ViewModel prepares it (M-172): the depth fallback lives there now.
        val model = PrepareReaderModelUseCase(markwon::parse, ParseMarkdownHeadingsUseCase())
            .prepare(markdown, RenderMode.MARKDOWN)
        details.load(markdown, (model as? ReaderModel.Markdown)?.details.orEmpty())
        adapter.setParsedMarkdown(markwon, model.blocks)

        val parent = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
        val canvas = Canvas(Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888))
        val items = (0 until adapter.itemCount).map { position ->
            val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(position))
            adapter.onBindViewHolder(holder, position)
            val view = holder.itemView
            view.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            view.draw(canvas)
            PaintedItem(holder, StringBuilder().also { collect(view, it) }.toString(), highlights(view))
        }
        return items
    }

    private fun parseTocAndSearch(markdown: String) {
        val headings = ParseMarkdownHeadingsUseCase()
        headings.extractHeadings(markdown)
        SearchMarkdownUseCase(headings).findSearchMatches(markdown, "deep")
    }

    private fun collect(view: View, out: StringBuilder) {
        when (view) {
            is TextView -> out.append(view.text)
            is ViewGroup -> for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
        }
    }

    private fun highlights(view: View): Int = when (view) {
        is TextView -> (view.text as? Spanned)?.getSpans(0, view.text.length, TextBoxSpan::class.java)
            ?.size ?: 0
        is ViewGroup -> (0 until view.childCount).sumOf { highlights(view.getChildAt(it)) }
        else -> 0
    }

    private fun assertShownAsPlainText(markdown: String) {
        val items = renderInReader(markdown)
        assertTrue("every item is a plain-text chunk", items.all { it.holder is PlainTextBlockEntry.Holder })
        assertEquals("the source, verbatim", markdown, joinedLikeTheSource(markdown, items.map { it.text }))
    }

    /**
     * [texts], the painted chunks of [markdown], joined as the source has them: a chunk cut at a line end
     * dropped that '\n', one cut inside a long line (S8-A61) dropped nothing.
     */
    private fun joinedLikeTheSource(markdown: String, texts: List<String>): String {
        val starts = PlainTextChunks.chunkStarts(markdown)
        return buildString {
            texts.forEachIndexed { i, text ->
                if (i > 0 && markdown[starts[i] - 1] == '\n') append('\n')
                append(text)
            }
        }
    }

    @Test
    fun `400 nested quotes - the fuzz suite's first overflow - are shown as plain text`() {
        assertShownAsPlainText(">".repeat(400) + " deep")
    }

    @Test
    fun `100,000 nested quotes are shown as plain text`() {
        assertShownAsPlainText(">".repeat(100_000) + " deep")
    }

    @Test
    fun `deep lists and mixed containers are shown as plain text`() {
        assertShownAsPlainText("- ".repeat(50_000) + "deep")
        assertShownAsPlainText("> - ".repeat(25_000) + "deep")
        assertShownAsPlainText("Intro paragraph.\n\n" + "> ".repeat(20_000) + "<details>\ndeep\n\nOutro.")
    }

    @Test
    fun `ordinary nesting still renders as Markdown`() {
        val items = renderInReader(">".repeat(10) + " formatted\n\n- a\n  - b\n    - **c**")
        assertFalse("rendered, not plain", items.any { it.holder is PlainTextBlockEntry.Holder })
        val painted = items.joinToString("\n") { it.text }
        assertEquals("the quote's markers are formatting, not text", "formatted", items.first().text.trim())
        assertFalse("no markdown syntax painted", painted.contains('>') || painted.contains("**"))
    }

    /**
     * M-210: the limit is only safe if a tree at exactly [NestingLimit.MAX_DEPTH] renders on a small
     * stack. The reader's own parse has a deep stack since S8-A169 (`DeepStack`), but the heading parse
     * and the search scan still run on a background thread with about 1 MB (on an API 34 emulator they
     * first overflowed at depth 450), and the main thread binds every block. A JVM frame is smaller than
     * an ART one, so the JVM budget is smaller too: 320 KB, the smallest size that rendered depth 200 on
     * both the Mac and CI's runner plus one step (S8-A166; lists and task lists need 288 KB on the Mac, as
     * quotes did). The other tests here run on the ~1 MB test thread, which would let through a walker
     * that uses several times the stack per level. Built from MAX_DEPTH, so
     * raising the limit is tested here first.
     */
    @Test
    fun `quotes at exactly the nesting limit render as Markdown on a 320 KB stack`() {
        // Quotes at depths 1 to MAX_DEPTH - 3, then the paragraph, the strong and its text. The footnote
        // definition makes the TOC parse's footnote pass walk every block, the deep one too.
        val items = assertRendersAtTheLimit(">".repeat(NestingLimit.MAX_DEPTH - 3) + " **deep**\n\n[^1]: note\n")
        assertEquals("the quotes' markers are formatting, not text", "deep", items.first().text.trim())
        assertFalse("no quote marker painted", items.joinToString("\n") { it.text }.contains('>'))
    }

    // A list costs two tree levels per nesting level, the list and its item; the paragraph and its text are
    // the last two.
    @Test
    fun `a list at exactly the nesting limit renders as Markdown on a 320 KB stack`() {
        assertRendersAtTheLimit("- ".repeat((NestingLimit.MAX_DEPTH - 2) / 2) + "deep\n\n[^1]: note\n")
    }

    @Test
    fun `a task list at exactly the nesting limit renders as Markdown on a 320 KB stack`() {
        val tasks = (0 until (NestingLimit.MAX_DEPTH - 2) / 2).joinToString("") { "  ".repeat(it) + "- [ ] deep\n" }
        assertRendersAtTheLimit("$tasks\n[^1]: note\n")
    }

    private fun assertRendersAtTheLimit(markdown: String): List<PaintedItem> {
        assertEquals(NestingLimit.MAX_DEPTH, NestingLimit.depth(Parser.builder().build().parse(markdown)))
        var items: List<PaintedItem> = emptyList()
        // The views are bound off the main looper on purpose: the stack under test is a background
        // thread's. They are detached and nothing on this path checks the looper; the main looper is
        // idled once the thread is done.
        val failure = failureOnStack(SMALL_STACK_KB) {
            items = bindEveryItem(markdown)
            parseTocAndSearch(markdown)
        }
        failure?.let { throw AssertionError("rendering threw on a $SMALL_STACK_KB KB stack", it) }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("rendered, not plain", items.any { it.holder is PlainTextBlockEntry.Holder })
        assertTrue("the deep text is painted", items.any { "deep" in it.text })
        return items
    }

    @Test
    fun `the TOC of a too-deep document is empty and its search finds the words on screen`() {
        // A footnote definition makes the TOC parse's footnote pass walk every block, the deep one too.
        val markdown = "# Title\n\n" + ">".repeat(100_000) + " deep[^1]\n\n[^1]: note\n"
        val headings = ParseMarkdownHeadingsUseCase()
        assertEquals(emptyList<Any>(), headings.extractHeadings(markdown))
        // Shown as plain-text chunks; the 100,000-char line is cut inside itself (S8-A61), so its one "deep"
        // is in the chunk that holds it, at its exact source offset.
        val deep = markdown.indexOf("deep")
        val chunk = PlainTextChunks.chunkStarts(markdown).indexOfLast { it <= deep }
        assertTrue("the long line was cut, so the word is past the first chunk", chunk > 0)
        assertEquals(
            listOf(SearchMatch("deep", startIndex = deep, adapterPosition = chunk)),
            SearchMarkdownUseCase(headings).findSearchMatches(markdown, "deep"),
        )
    }

    @Test
    fun `a too-deep document paints exactly the search matches, item by item`() {
        // Two plain-text chunks: the deep line and 100 "x" paragraphs, then a line with "deep" twice.
        val markdown = ">".repeat(400) + " deep\n" + "x\n\n".repeat(100) + "deep deep"
        val matches = SearchMarkdownUseCase(ParseMarkdownHeadingsUseCase()).findSearchMatches(markdown, "deep")

        val painted = renderInReader(markdown, query = "deep").map { it.highlights }
        assertEquals("highlights painted per item", listOf(1, 2), painted)
        assertEquals(
            "the model counts what each item paints",
            painted,
            painted.indices.map { position -> matches.count { it.adapterPosition == position } },
        )
        assertEquals(listOf(0, 0, 1), matches.map { it.occurrenceInBlock })
    }

    @Test
    fun `the PDF export prints a too-deep document as plain text`() {
        val renderer = warmedMarkwonRenderer(activity)
        val exporter = PdfExporter(activity, renderer, NullMermaidRenderer)
        val markdown = ">".repeat(100_000) + " deep"

        val blocks = topLevelBlocksForMode(renderer.printMarkwonFor(1f), markdown, RenderMode.MARKDOWN)
        assertTrue(blocks.all { it is PlainTextChunk })
        assertEquals(markdown, blocks.joinToString("\n") { (it as PlainTextChunk).literal })

        // Pass 1 of the export binds, measures and lays out every block through the print path. (Pass 2
        // needs a real PdfDocument, which Robolectric's shadow refuses — see PdfExporterTest.)
        assertEquals(blocks.size, exporter.measureBlockBounds(markdown).size)

        val ordinary = topLevelBlocksForMode(renderer.printMarkwonFor(1f), "> > quoted", RenderMode.MARKDOWN)
        assertFalse("ordinary nesting still prints as Markdown", ordinary.any { it is PlainTextChunk })
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 2400
        const val SMALL_STACK_KB = 320
    }
}
