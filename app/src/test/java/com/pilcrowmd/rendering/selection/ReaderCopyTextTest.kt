// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.app.Activity
import com.pilcrowmd.domain.markdown.CodeBlockPiece
import com.pilcrowmd.domain.markdown.TablePiece
import com.pilcrowmd.domain.model.RenderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** M-163: what a copy holds, for every kind of block. The text as the reader shows it, not its Markdown. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderCopyTextTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun reader(markdown: String) = SelectionTestReader(activity, markdown)

    private fun copyAll(markdown: String) = reader(markdown).copyOfAll()

    @Test
    fun `headings and paragraphs are their words, a blank line apart`() {
        val markdown = "# Title\n\nSome **bold**, *slanted* and [linked](https://example.com) words.\n\nLast.\n"
        assertEquals("Title\n\nSome bold, slanted and linked words.\n\nLast.", copyAll(markdown))
    }

    @Test
    fun `inline code has no padding around it`() {
        assertEquals("Run ls -l now.", copyAll("Run `ls -l` now.\n"))
    }

    @Test
    fun `lists keep their markers, numbers and boxes, and nested items their place`() {
        val markdown = "- one\n    - inner\n- two\n\ntext\n\n3. three\n4. four\n\ntext\n\n- [ ] open\n- [x] done\n"
        assertEquals(
            "- one\n  - inner\n- two\n\ntext\n\n3. three\n4. four\n\ntext\n\n- [ ] open\n- [x] done",
            copyAll(markdown),
        )
    }

    @Test
    fun `part of a list has the markers of the items it runs over, and a word of an item has none`() {
        val r = reader("- Milk\n- Fresh eggs\n- Bread\n")
        val text = r.text(0).text.toString()
        fun copy(from: String, to: String) = r.copyOf(
            SelectedText(TextPlace(0, text.indexOf(from)), TextPlace(0, text.indexOf(to) + to.length)),
        )
        assertEquals("Milk", copy("Milk", "Milk"))
        assertEquals("eggs\n- Bread", copy("eggs", "Bread"))
        assertEquals("- Milk\n- Fresh eggs", copy("Milk", "eggs"))
    }

    @Test
    fun `a code block is its code, also one the reader cut into pieces, once`() {
        assertEquals("a -> b\n\n  c", copyAll("```kotlin\na -> b\n\n  c\n```\n"))
        val code = (1..2500).joinToString("\n") { "line $it" }
        val r = reader("Before.\n\n```\n$code\n```\n\nAfter.\n")
        assertTrue("control: the block is in pieces", r.model.blocks.count { it is CodeBlockPiece } > 1)
        assertEquals("Before.\n\n$code\n\nAfter.", r.copyOfAll())
    }

    @Test
    fun `indented code has no padding line`() {
        assertEquals("Text.\n\nx = 1\ny = 2", copyAll("Text.\n\n    x = 1\n    y = 2\n"))
    }

    @Test
    fun `a table is rows with tabs, also one the reader cut into pieces, with one header`() {
        assertEquals("Name\tQty\nEgg\t6", copyAll("| Name | Qty |\n|---|---|\n| **Egg** | 6 |\n"))
        val rows = (1..400).map { "| r$it | $it |" }
        val r = reader("| Name | Qty |\n|---|---|\n${rows.joinToString("\n")}\n")
        assertTrue("control: the table is in pieces", r.model.blocks.count { it is TablePiece } > 1)
        assertEquals("Name\tQty\n" + (1..400).joinToString("\n") { "r$it\t$it" }, r.copyOfAll())
    }

    @Test
    fun `a table in a quote is rows with tabs too`() {
        assertEquals("Look:\n\nA\tB\n1\t2", copyAll("> Look:\n>\n> | A | B |\n> |---|---|\n> | 1 | 2 |\n"))
    }

    @Test
    fun `a table in a callout or first in its item is copied in its place, the item with its marker`() {
        val table = "> | A | B |\n> |---|---|\n> | 1 | 2 |\n"
        assertEquals("Note\n\nA\tB\n1\t2\n\nEnd.", copyAll("> [!NOTE]\n>\n$table>\n> End.\n"))
        assertEquals("- \n\nA\tB\n1\t2\n\n- next", copyAll("- | A | B |\n  |---|---|\n  | 1 | 2 |\n- next\n"))
    }

    @Test
    fun `a very long quote, callout and list item the reader cut read on without a break in a sentence`() {
        val words = (1..3000).joinToString(" ") { "word$it" }
        fun check(markdown: String, copied: String) {
            val r = reader(markdown)
            assertTrue("control: the reader cut it into ${r.model.blocks.size}", r.model.blocks.size > 1)
            assertEquals(copied, r.copyOfAll())
        }
        check("> $words\n>\n> Next.\n", "$words\n\nNext.")
        check("> [!NOTE]\n> $words\n", "Note\n$words")
        check("- one\n- $words\n- three\n", "- one\n- $words\n- three")
        val items = (1..3000).joinToString("\n") { "- item$it" }
        check(items, items)
        for (quote in listOf("> ", "> > ")) check(items.lines().joinToString("\n") { quote + it }, items)
    }

    @Test
    fun `a formula is its source, as it was written`() {
        assertEquals("So \$E = mc^2\$ holds.", copyAll("So \$E = mc^2\$ holds.\n"))
        assertEquals("$$\nx^2 + y^2\n$$", copyAll("$$\nx^2 + y^2\n$$\n"))
        // The reader rewrites this one to be able to draw it.
        val r = reader("Water is \$\\ce{H2O}\$ here.\n")
        r.copyOfAll()
        assertEquals("a second render reads the rewritten node", "Water is \$\\ce{H2O}\$ here.", r.copyOfAll())
    }

    @Test
    fun `a selection that touches a formula has all of it`() {
        val r = reader("So \$abcdef\$ holds.\n")
        val at = r.text(0).text.indexOf("abcdef")
        val inside = SelectedText(TextPlace(0, 0), TextPlace(0, at + 2))
        assertEquals("So \$abcdef\$", r.copyOf(inside))
    }

    @Test
    fun `a diagram is its source`() {
        assertEquals("graph TD\n  A --> B", copyAll("```mermaid\ngraph TD\n  A --> B\n```\n"))
    }

    @Test
    fun `a picture is its description, or the word for a picture`() {
        assertEquals("See A red barn here.", copyAll("See ![A red barn](https://example.com/a.png) here.\n"))
        assertEquals("See Image here.", copyAll("See ![](https://example.com/a.png) here.\n"))
    }

    @Test
    fun `a closed section is its title, an open one has its text`() {
        val r = reader("Before.\n\n<details>\n<summary>More</summary>\n\nHidden text.\n\n</details>\n\nAfter.\n")
        assertEquals("Before.\n\nMore\n\nAfter.", r.copyOfAll())
        r.details.toggle(1)
        assertEquals("Before.\n\nMore\n\nHidden text.\n\nAfter.", r.copyOfAll())
    }

    @Test
    fun `footnotes have their numbers in brackets, in the text and at the note`() {
        assertEquals("A claim[1].\n\n[1] The proof.", copyAll("A claim[^p].\n\n[^p]: The proof.\n"))
    }

    @Test
    fun `quotes, callouts, rules, html and front matter are all there`() {
        val markdown = "---\ntitle: T\n---\n\n> Quoted.\n\n> [!NOTE]\n> Mind this.\n\n---\n\nA<br>B H<sub>2</sub>O\n"
        assertEquals("title: T\n\nQuoted.\n\nNote\nMind this.\n\nA\nB H2O", copyAll(markdown))
    }

    @Test
    fun `a paragraph the reader cut is one paragraph again`() {
        val words = (1..3000).joinToString(" ") { "word$it" }
        val r = reader("$words\n")
        assertTrue("control: the paragraph is in pieces", r.model.blocks.size > 1)
        assertEquals(words, r.copyOfAll())
    }

    @Test
    fun `a plain text is the file's own characters`() {
        val content = (1..900).joinToString("\n") { "# line *$it*" } + "\n\n- end\n"
        val r = reader("x")
        r.show(r.prepared(content, RenderMode.PLAIN))
        assertTrue("control: the text is in chunks", r.model.blocks.size > 1)
        assertEquals(content, r.copyOfAll())
        val part = SelectedText(TextPlace(0, 2), TextPlace(1, 6))
        val secondChunk = r.model.blocks.size.let { content.indexOf("# line *401*") }
        assertEquals(content.substring(2, secondChunk + 6), r.copyOf(part))
    }

    @Test
    fun `right-to-left text keeps the order it is written in`() {
        val hebrew = "\u05e9\u05dc\u05d5\u05dd \u05e2\u05d5\u05dc\u05dd"
        assertEquals("$hebrew\n\nabc", copyAll("$hebrew\n\nabc\n"))
    }
}
