// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.storage.ScrollAnchor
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
 * S8-A219: at a start the granted folders, or the note's bare links, can arrive after the saved place was asked
 * for and before the list has laid out a block. The rebuild they cause goes to the place asked for, not to the
 * place of the empty list. Here the list has no height until then, so it holds no block, however the posts run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MarkdownPreviewRestoreTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var heightDp by mutableIntStateOf(0)
    private var accessKey by mutableStateOf("")
    private var bareLinks by mutableStateOf(emptySet<String>())
    private var prepared by mutableStateOf(true)
    private var jumpSeq by mutableIntStateOf(0)
    private val reported = mutableListOf<ScrollAnchor>()

    private var secondNote by mutableStateOf(false)

    private val text = (0 until BLOCKS).joinToString("\n\n") {
        if (it == BLOCKS - 1) "See [two](Note 2.md)." else "Text $it."
    }

    private fun show() {
        composeRule.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            val model = remember(bareLinks, secondNote) {
                renderer.readerModelFor(if (secondNote) "Second.\n\n$text" else text, bareLinks = bareLinks)
            }
            Box(Modifier.height(heightDp.dp)) {
                MarkdownPreview(
                    model = model.takeIf { prepared },
                    renderer = renderer,
                    mermaidRenderer = NullMermaidRenderer,
                    scrollPosition = ScrollAnchor(if (secondNote) SECOND_AT else SAVED_AT, 0),
                    documentUri = Uri.parse(if (secondNote) "content://t/b.md" else "content://t/a.md"),
                    onScrollChanged = { reported += it },
                    imageAccessKey = accessKey,
                    jumpPosition = HEADING_AT,
                    jumpSeq = jumpSeq,
                )
            }
        }
        drain()
        assertEquals("precondition: no block laid out", 0, list().childCount)
    }

    private fun drain() {
        repeat(DRAIN_PASSES) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun change(block: () -> Unit) {
        composeRule.runOnIdle(block)
        drain()
    }

    private fun list(): RecyclerView = checkNotNull(findList(composeRule.activity.window.decorView))

    private fun findList(view: View): RecyclerView? = when (view) {
        is ReaderFrame -> view.list
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findList(view.getChildAt(it)) }
        else -> null
    }

    private fun firstVisible() = (list().layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()

    private fun assertReaderAt(block: Int) {
        assertEquals("the block at the top", block, firstVisible())
        assertEquals("every place reported, to be stored", setOf(block), reported.map { it.index }.toSet())
    }

    @Test
    fun `the granted folders arriving before the first layout keep the saved place`() {
        show()
        change {
            accessKey = FOLDER
            heightDp = BOX_DP
        }
        assertReaderAt(SAVED_AT)
    }

    @Test
    fun `the bare links arriving before the first layout keep the saved place`() {
        show()
        change {
            bareLinks = setOf("Note 2.md")
            heightDp = BOX_DP
        }
        assertReaderAt(SAVED_AT)
    }

    @Test
    fun `the note and the granted folders arriving together open at the saved place`() {
        prepared = false
        heightDp = BOX_DP
        show()
        change {
            prepared = true
            accessKey = FOLDER
        }
        assertReaderAt(SAVED_AT)
    }

    @Test
    fun `another note arriving with other folders opens at its own place`() {
        heightDp = BOX_DP
        prepared = false
        show()
        change { prepared = true }
        reported.clear()

        change {
            secondNote = true
            accessKey = FOLDER
        }

        assertReaderAt(SECOND_AT)
    }

    @Test
    fun `another note opened before the first one is ready does not get the place of the first`() {
        heightDp = BOX_DP
        prepared = false
        show()

        change {
            secondNote = true
            accessKey = FOLDER
        }
        assertEquals("the place asked for", SECOND_AT, list().currentScrollAnchor().index)
        change { prepared = true }

        assertReaderAt(SECOND_AT)
    }

    @Test
    fun `a jump asked for before the first layout wins over the saved place`() {
        show()
        change { jumpSeq = 1 }
        change {
            accessKey = FOLDER
            heightDp = BOX_DP
        }
        assertReaderAt(HEADING_AT)
    }

    @Test
    fun `a rebuild of a list that is laid out keeps where the reader is`() {
        heightDp = BOX_DP
        prepared = false
        show()
        change { prepared = true }
        change { list().scrollBy(0, SCROLL_PX) }
        val at = list().currentScrollAnchor()
        assertTrue("precondition: scrolled on, to ${at.index}", at.index > SAVED_AT)
        assertEquals("the place is the one on screen", firstVisible(), at.index)

        change { accessKey = FOLDER }

        assertEquals("the block at the top", at.index, firstVisible())
        assertEquals(at, list().currentScrollAnchor())
    }

    @Test
    fun `a list whose text is taken away reports no place`() {
        heightDp = BOX_DP
        prepared = false
        show()
        change { prepared = true }
        reported.clear()

        change { prepared = false }

        assertEquals("precondition: empty again", 0, list().childCount)
        assertEquals("nothing to store", emptyList<ScrollAnchor>(), reported)
    }

    @Test
    fun `a list squeezed to no height reports no place`() {
        heightDp = BOX_DP
        prepared = false
        show()
        change { prepared = true }
        reported.clear()

        change { heightDp = 0 }

        assertEquals("precondition: no block left", 0, list().childCount)
        assertEquals("nothing to store", emptyList<ScrollAnchor>(), reported)
    }

    private companion object {
        const val BLOCKS = 80
        const val HEADING_AT = 50
        const val SAVED_AT = 30
        const val SECOND_AT = 12
        const val BOX_DP = 300
        const val SCROLL_PX = 700
        const val DRAIN_PASSES = 5
        const val FOLDER = "content://t/tree/notes"
    }
}
