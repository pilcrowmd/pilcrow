// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.SearchMatch
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A180 item 6: the list draws a table in a view another table was drawn in before. A wide table still
 * opens at its left edge, and one the user panned stays put while it is on screen, also when a search or
 * a new text size binds every block again.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths, or no table is wider than the screen
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MarkdownPreviewTablePanTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var matches by mutableStateOf<List<SearchMatch>>(emptyList())
    private var fontScale by mutableStateOf(1f)
    private lateinit var model: ReaderModel

    private fun wideTable(name: String) = buildString {
        append((0 until COLUMNS).joinToString(" | ", "| ", " |\n") { "$name column number $it" })
        append((0 until COLUMNS).joinToString(" | ", "| ", " |\n") { "---" })
        append((0 until COLUMNS).joinToString(" | ", "| ", " |\n") { "$name cell $it" })
    }

    private fun show(content: String) {
        compose.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            model = remember { renderer.readerModelFor(content) }
            Box(Modifier.height(BOX_DP.dp)) {
                MarkdownPreview(
                    model = model,
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                    searchMatches = matches,
                    currentMatchIndex = 0,
                    fontScale = fontScale,
                )
            }
        }
        settle()
    }

    private fun settle() = repeat(SETTLE_PASSES) {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T : View> find(view: View, type: Class<T>): T? = when {
        type.isInstance(view) -> type.cast(view)
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), type) }
        else -> null
    }

    private val list: RecyclerView
        get() = find(compose.activity.window.decorView, RecyclerView::class.java)!!

    private fun tableAt(position: Int): HorizontalScrollView? =
        list.findViewHolderForAdapterPosition(position)?.itemView as? HorizontalScrollView

    private fun pan(position: Int, x: Int) {
        compose.runOnUiThread { tableAt(position)!!.scrollTo(x, 0) }
        settle()
        assertEquals("precondition: the table pans that far", x, tableAt(position)!!.scrollX)
    }

    private fun scrollTo(position: Int) {
        compose.runOnUiThread {
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(position, 0)
        }
        settle()
    }

    /** The first cell drawn for the table at [position]: another one after a bind. */
    private fun firstCell(position: Int): TextView = find(tableAt(position)!!, TextView::class.java)!!

    /** Two tables with [GAP] paragraphs between them: never on screen together, so they share a view. */
    private val farApart = wideTable("one") + "\n" + (0 until GAP).joinToString("") { "Paragraph $it.\n\n" } +
        wideTable("two") + "\n" + (0 until GAP).joinToString("") { "More $it.\n\n" }

    @Test
    fun `a wide table opens at its left edge after another one was panned`() {
        show(farApart)
        pan(0, PANNED)
        val firstView = tableAt(0)!!

        scrollTo(GAP / 2) // the first table leaves the screen
        assertNull("precondition: it is gone", tableAt(0))
        scrollTo(GAP + 1)

        val second = tableAt(GAP + 1)!!
        assertTrue("precondition: the second table is drawn in the first one's view", second === firstView)
        assertEquals("the second table's left edge", 0, second.scrollX)
    }

    @Test
    fun `a table scrolled away and back opens at its left edge`() {
        show(farApart)
        pan(0, PANNED)

        scrollTo(GAP + 1) // the other table takes its view
        pan(GAP + 1, PANNED / 2)
        scrollTo(0)

        assertEquals(0, tableAt(0)!!.scrollX)
    }

    @Test
    fun `two tables on screen keep their own places when a search binds them again`() {
        show(wideTable("one") + "\nBetween.\n\n" + wideTable("two") + "\nneedle\n")
        pan(0, PANNED)
        pan(2, PANNED / 2)

        val drawn = listOf(firstCell(0), firstCell(2))

        val content = (model as ReaderModel.Markdown).content
        matches = SearchMarkdownUseCase(ParseMarkdownHeadingsUseCase())
            .findSearchMatches(content, model.blocks, "Between")
        settle()

        assertNotSame("precondition: the first table was bound again", drawn[0], firstCell(0))
        assertNotSame("precondition: the second table was bound again", drawn[1], firstCell(2))
        assertEquals("the first table", PANNED, tableAt(0)!!.scrollX)
        assertEquals("the second table", PANNED / 2, tableAt(2)!!.scrollX)
    }

    @Test
    fun `a panned table keeps its place when the text size changes`() {
        show(wideTable("one") + "\nBelow.\n")
        pan(0, PANNED)

        val drawn = firstCell(0)

        fontScale = 1.2f
        settle()

        assertNotSame("precondition: the table was bound again", drawn, firstCell(0))
        assertEquals(PANNED, tableAt(0)!!.scrollX)
    }

    private companion object {
        const val COLUMNS = 12
        const val GAP = 60
        const val PANNED = 600
        const val BOX_DP = 400
        const val SETTLE_PASSES = 5
    }
}
