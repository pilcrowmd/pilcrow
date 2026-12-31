// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.ClipboardManager
import android.content.Context
import android.text.Spanned
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.ListContinuationItem
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ParagraphSplitter
import io.noties.markwon.Markwon
import io.noties.markwon.core.spans.OrderedListItemSpan
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A167: a fenced code block inside a list item is drawn like a top-level one (panel, Copy,
 * side-scroll, TextMate colours). The reader's cut lifts it out of its list into a block of its own,
 * cuts the list around it, and indents its panel under the item; the numbers run on across the cut and
 * no text is lost.
 */
@RunWith(RobolectricTestRunner::class)
class NestedFenceRenderingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val markwon: Markwon by lazy { buildPilcrowMarkwon(context) }

    private val ordered = """
        1. Install the tools:
           ```bash
           brew install node   # the runtime
           ```
           Then check the version.
        2. Run the script:
           ```python
           print("hello")
           ```
        3. Done.
    """.trimIndent()

    private val nestedBullet = """
        - Set up
          - Clone the repo:
            ```bash
            git clone https://example.com/repo.git
            ```
          - Open it.
        - Ship it
    """.trimIndent()

    /** The top-level blocks of [source] after the reader's cut, unlinked as the adapter does. */
    private fun cut(source: String): Pair<List<Node>, ParagraphSeams> {
        val document = markwon.parse(source)
        val seams = ParagraphSplitter.split(document)
        val blocks = generateSequence(document.firstChild) { it.next }.toList()
        blocks.forEach { it.unlink() }
        return blocks to seams
    }

    private fun children(node: Node) = generateSequence(node.firstChild) { it.next }.toList()

    private fun numbers(blocks: List<Node>): List<String> = blocks.filterIsInstance<ListBlock>()
        .map { markwon.render(it) }
        .flatMap { text ->
            val spanned = text as Spanned
            // getSpans does not answer in text order; the numbers are read top to bottom.
            spanned.getSpans(0, spanned.length, OrderedListItemSpan::class.java).sortedBy { spanned.getSpanStart(it) }
        }
        .filter { it.javaClass == OrderedListItemSpan::class.java }
        .map {
            OrderedListItemSpan::class.java.getDeclaredField("number").also { f -> f.isAccessible = true }
                .get(it) as String
        }
        .map { it.trim().replace(" ", "") }

    private fun squash(text: CharSequence) = text.toString().replace(Regex("\\s+"), "")

    @Test
    fun `a fence in an ordered item becomes a block of its own between the pieces of the list`() {
        val (blocks, seams) = cut(ordered)

        assertEquals(
            listOf("OrderedList", "FencedCodeBlock", "OrderedList", "FencedCodeBlock", "OrderedList"),
            blocks.map { it.javaClass.simpleName },
        )
        val fences = blocks.filterIsInstance<FencedCodeBlock>()
        assertEquals(listOf("bash", "python"), fences.map { it.info })
        assertEquals(listOf(1, 1), fences.map { seams.listDepth(it) })
        // The rest of item 1 comes back under it with no marker, and item 2 follows it in that piece.
        val middle = children(blocks[2])
        assertTrue(middle.first() is ListContinuationItem)
        assertEquals(2, middle.size)
    }

    @Test
    fun `the numbers run on across a lifted fence, once each`() {
        val (blocks, _) = cut(ordered)

        assertEquals(listOf("1.", "2.", "3."), numbers(blocks))
    }

    @Test
    fun `the numbers stay put when the same pieces are drawn again, as a re-bind does`() {
        val (blocks, _) = cut(ordered)

        assertEquals(numbers(blocks), numbers(blocks))
        assertEquals(listOf("1.", "2.", "3."), numbers(blocks))
    }

    @Test
    fun `the pieces keep the list's tightness and its delimiter`() {
        val (tight, _) = cut("1) a\n   ```bash\n   x\n   ```\n   rest\n2) b\n")
        val (loose, _) = cut("- a\n\n  ```bash\n  x\n  ```\n\n  rest\n\n- b\n")

        tight.filterIsInstance<OrderedList>().also { assertEquals(2, it.size) }.forEach {
            assertEquals(')', it.delimiter)
            assertTrue(it.isTight)
        }
        loose.filterIsInstance<BulletList>().also { assertEquals(2, it.size) }.forEach { assertTrue(!it.isTight) }
    }

    @Test
    fun `a fence in a task item is lifted and no text is lost`() {
        val source = "- [ ] task\n  ```bash\n  x\n  ```\n  more\n- [x] done\n"
        val whole = markwon.render(markwon.parse(source))
        val (blocks, _) = cut(source)

        assertEquals(listOf("BulletList", "FencedCodeBlock", "BulletList"), blocks.map { it.javaClass.simpleName })
        assertEquals(squash(whole), squash(blocks.joinToString("") { markwon.render(it) }))
    }

    @Test
    fun `a piece after a lifted fence that is over the budget is cut again, and the numbers still run on`() {
        val long = (0 until 450).joinToString(" ") { "w$it" }
        val source = "1. one\n   ```bash\n   x\n   ```\n   rest\n" + (2..6).joinToString("") { "$it. $long\n" }
        val (blocks, seams) = cut(source)

        val lists = blocks.filterIsInstance<OrderedList>()
        assertTrue("cut by the budget too: ${lists.size} lists", lists.size > 2)
        assertTrue("the budget's pieces meet at seams", lists.drop(1).any { seams.continuesPrevious(it) })
        assertEquals((1..6).map { "$it." }, numbers(blocks))
    }

    @Test
    fun `however deep the list, the panel keeps half the width of a top-level one`() {
        val holder = RecyclerAdapterEntries.buildMarkdownAdapter(context, markwon).let { adapter ->
            adapter.setParsedMarkdown(markwon, markwon.parse("```\nx\n```\n"))
            adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(0)) as FencedCodeBlockEntry.Holder
        }
        val params = holder.itemView.layoutParams as ViewGroup.MarginLayoutParams
        val topLevel = context.resources.displayMetrics.widthPixels - holder.defaultMarginStart - params.marginEnd

        holder.indent(30 * markwon.configuration().theme().blockMargin)

        assertEquals(holder.defaultMarginStart + topLevel / 2, params.marginStart)
    }

    @Test
    fun `two fences in a row in a list starting at 5 leave no empty item and keep 5, 6`() {
        val source = "5. five\n   ```bash\n   a\n   ```\n   ```bash\n   b\n   ```\n6. six\n"
        val (blocks, _) = cut(source)

        assertEquals(
            listOf("OrderedList", "FencedCodeBlock", "FencedCodeBlock", "OrderedList"),
            blocks.map { it.javaClass.simpleName },
        )
        assertTrue("no empty continuation", children(blocks.last()).none { it is ListContinuationItem })
        assertEquals(listOf("5.", "6."), numbers(blocks))
    }

    @Test
    fun `a fence two lists deep is lifted with depth 2 and the outer list goes on after it`() {
        val (blocks, seams) = cut(nestedBullet)

        assertEquals(listOf("BulletList", "FencedCodeBlock", "BulletList"), blocks.map { it.javaClass.simpleName })
        assertEquals(2, seams.listDepth(blocks[1]))
        // After the fence: the rest of "Set up" (holding the inner list's next item), then "Ship it".
        val after = children(blocks[2])
        assertTrue(after[0] is ListContinuationItem)
        assertTrue(children(after[0]).single() is BulletList)
        assertEquals(2, after.size)
    }

    @Test
    fun `no text is lost or doubled by the cut`() {
        listOf(ordered, nestedBullet).forEach { source ->
            val whole = markwon.render(markwon.parse(source))
            val (blocks, _) = cut(source)

            assertEquals(squash(whole), squash(blocks.joinToString("") { markwon.render(it) }))
        }
    }

    @Test
    fun `a list with no fence, a fence first in its item and a fence in a quote stay as they are`() {
        val plain = markwon.parse("1. one\n2. two\n")
        val list = plain.firstChild
        ParagraphSplitter.split(plain)
        assertSame(list, plain.firstChild)

        val first = cut("1. ```bash\n   ls\n   ```\n2. two\n").first
        assertEquals(listOf("OrderedList"), first.map { it.javaClass.simpleName })

        val (quoted, seams) = cut("- item\n  > ```bash\n  > ls\n  > ```\n")
        assertEquals(listOf("BulletList"), quoted.map { it.javaClass.simpleName })
        assertTrue(children(children(quoted.single()).single()).any { it is BlockQuote })
        assertEquals(0, seams.listDepth(quoted.single()))
    }

    @Test
    fun `a lifted fence is drawn by the code entry, indented under its item, and Copy copies only its code`() {
        val document = markwon.parse("$ordered\n\n```bash\ntop level\n```\n")
        val state = ParagraphSeamState().also { it.seams = ParagraphSplitter.split(document) }
        val adapter = RecyclerAdapterEntries.buildMarkdownAdapter(context, markwon, seams = state)
        adapter.setParsedMarkdown(markwon, document)
        val parent = FrameLayout(context)
        val step = markwon.configuration().theme().blockMargin
        assertTrue(step > 0)

        // One holder for every code block in turn, as a recycler would reuse it.
        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(1)) as FencedCodeBlockEntry.Holder
        val start = holder.defaultMarginStart
        fun marginStart() = (holder.itemView.layoutParams as ViewGroup.MarginLayoutParams).marginStart

        adapter.onBindViewHolder(holder, 1)
        assertEquals("indented one list level", start + step, marginStart())
        holder.copyButton.performClick()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("brew install node   # the runtime\n", clipboard.primaryClip!!.getItemAt(0).text.toString())

        adapter.onBindViewHolder(holder, 5)
        assertEquals("a top-level block gets the layout's margin back", start, marginStart())
        assertTrue(adapter.itemCount == 6)
    }

    @Test
    fun `the PDF tree lifts the fences too, with their depths, and the numbers run on`() {
        val seams = ParagraphSeams()
        val blocks = children(ReaderTree.build(markwon, "$ordered\n\n$nestedBullet", plain = false, seams))

        val fences = blocks.filterIsInstance<FencedCodeBlock>()
        assertEquals(listOf("bash", "python", "bash"), fences.map { it.info })
        assertEquals(listOf(1, 1, 2), fences.map { seams.listDepth(it) })
        assertEquals(listOf("1.", "2.", "3."), numbers(blocks))
    }

    @Test
    fun `the other parse sites that skip the reader's splits keep the list and its fences whole`() {
        val blocks = children(ReaderTree.build(markwon, ordered, plain = false))

        assertTrue(blocks.single() is OrderedList)
        assertEquals(3, children(blocks.single()).size)
    }
}
