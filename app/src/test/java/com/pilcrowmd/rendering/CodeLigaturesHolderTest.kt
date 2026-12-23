// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.NO_CODE_LIGATURES
import io.mockk.mockk
import io.noties.markwon.Markwon
import org.commonmark.node.FencedCodeBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * GitHub #53: the fenced-code holder is shared with the front matter, which draws the READING font, and is
 * recycled. Ligatures off set on the code view must not follow it to a card, or the reading font would lose
 * its own ligatures ("fi") for as long as the holder lives.
 */
@RunWith(RobolectricTestRunner::class)
class CodeLigaturesHolderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun frontmatter() = FencedCodeBlock().apply { literal = "title: A Note\nauthor: someone\n" }

    private fun code() = FencedCodeBlock().apply {
        info = "kotlin"
        literal = "val x = a -> b\n"
    }

    private fun holder() = FrontmatterBlockEntry(context)
        .createHolder(LayoutInflater.from(context), FrameLayout(context))

    private fun bindCode(holder: FencedCodeBlockEntry.Holder, ligatures: Boolean) =
        FencedCodeBlockEntry(context, codeLigatures = ligatures)
            .bindHolder(mockk<Markwon>(relaxed = true), holder, code())

    @Test
    fun `a code block with ligatures off sets the off features on its view, and one with them on clears them`() {
        val holder = holder()
        bindCode(holder, ligatures = false)
        assertEquals(NO_CODE_LIGATURES, holder.codeView.fontFeatureSettings)
        bindCode(holder, ligatures = true)
        assertNull(holder.codeView.fontFeatureSettings)
    }

    @Test
    fun `front matter bound on a holder a ligature-free code block left has no feature settings`() {
        val holder = holder()
        bindCode(holder, ligatures = false)
        assertEquals("precondition: the code block set them", NO_CODE_LIGATURES, holder.codeView.fontFeatureSettings)

        FrontmatterBlockEntry(context).bindHolder(mockk<Markwon>(relaxed = true), holder, frontmatter())

        assertNull(holder.codeView.fontFeatureSettings)
    }

    @Test
    fun `degraded front matter also leaves no feature settings`() {
        val holder = holder()
        bindCode(holder, ligatures = false)
        assertEquals("precondition: the code block set them", NO_CODE_LIGATURES, holder.codeView.fontFeatureSettings)

        // A reading font that does not resolve: the card takes its catch path.
        FrontmatterBlockEntry(context, fontSet = FontSets.DEFAULT.copy(readingRegular = 0))
            .bindHolder(mockk<Markwon>(relaxed = true), holder, frontmatter())

        assertEquals("precondition: the catch ran", frontmatter().literal, holder.codeView.text.toString())
        assertNull(holder.codeView.fontFeatureSettings)
    }
}
