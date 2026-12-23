// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.domain.markdown.TableSplitter
import com.pilcrowmd.domain.model.SearchMatches
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * S8-A180 item 7: a long table is drawn in pieces, each under the header again. Next in a later piece goes to
 * the match's own row, though the repeated header holds the searched word too and search counts none there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PreviewScrollTablePieceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Header "name"; the word again in two rows far down the second piece. */
    private val content = buildString {
        append("| name | status |\n| --- | --- |\n")
        for (row in 0 until TableSplitter.PIECE_ROWS * 2) {
            append(if (row in MATCH_ROWS) "| name of $row | x |\n" else "| row $row | x |\n")
        }
    }

    private fun settle() = repeat(6) {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun cells(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { cells(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun list(view: View): RecyclerView? = when (view) {
        is RecyclerView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { list(view.getChildAt(it)) }
        else -> null
    }

    @Test
    fun `a match in a later piece is looked for in its own row, not in the header drawn again`() {
        lateinit var matches: SearchMatches
        compose.setContent {
            val context = LocalContext.current
            val renderer: MarkwonRenderer = remember { warmedMarkwonRenderer(context) }
            val model = remember {
                renderer.readerModelFor(content).also {
                    matches = SearchMarkdownUseCase(ParseMarkdownHeadingsUseCase())
                        .findSearchMatches(content, it.blocks, "name")
                }
            }
            Box(Modifier.height(BOX_DP.dp)) {
                MarkdownPreview(
                    model = model,
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                )
            }
        }
        settle()
        assertEquals("precondition: one match in the header, one in each of the rows", 3, matches.size)
        assertTrue("precondition: the rows are in a later piece", matches[1].adapterPosition > 0)

        val list = list(compose.activity.window.decorView)!!
        compose.runOnUiThread {
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(matches[1].adapterPosition, 0)
        }
        settle()

        // What the reader scrolls by once the piece is at the top of the screen.
        val scrolls = matches.drop(1).map {
            list.intraBlockMatchDelta(it.adapterPosition, "name", it.occurrenceInBlock)
        }
        val rowTops = MATCH_ROWS.map { row ->
            val cell = cells(list).first { it.text.toString() == "name of $row" }
            IntArray(2).also(cell::getLocationInWindow)[1] - IntArray(2).also(list::getLocationInWindow)[1]
        }
        rowTops.zip(scrolls).forEachIndexed { i, (top, scroll) ->
            assertTrue("match ${i + 1}: row $top px down, scrolled by $scroll", top - scroll in 0..ROOM_PX)
        }
    }

    private companion object {
        const val BOX_DP = 400

        /** The room left above the match's line, and the cell's own padding. */
        const val ROOM_PX = 100
        val MATCH_ROWS = listOf(TableSplitter.PIECE_ROWS + 60, TableSplitter.PIECE_ROWS + 160)
    }
}
