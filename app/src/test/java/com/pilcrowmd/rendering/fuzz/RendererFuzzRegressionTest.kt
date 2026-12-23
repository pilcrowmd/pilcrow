// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import com.pilcrowmd.domain.markdown.PlainReason
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.rendering.ReaderTree
import com.pilcrowmd.rendering.buildPilcrowMarkwon
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Minimised findings of the renderer fuzz suite, one named test each, driven through the same
 * [ReaderFuzzHarness] path the campaign uses. A test that is `@Ignore`d documents a finding that is
 * still open in production code; the reason names its row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class RendererFuzzRegressionTest {

    private val harness by lazy {
        ReaderFuzzHarness(Robolectric.buildActivity(Activity::class.java).setup().get(), FORMULA_TIMEOUT_MS)
    }

    /** Renders [markdown] in Markdown mode and checks why (or whether) the reader showed it as plain text. */
    private fun assertRenders(markdown: String, expectedPlain: PlainReason?) {
        FuzzCampaign.haltIfStuck(HANG_LIMIT_MS, "regression input \"${FuzzCampaign.escape(markdown).take(80)}\"") {
            harness.render(markdown, "", ReaderFuzzHarness.Mode(reader = 0, plain = false))
        }
        assertEquals(expectedPlain, harness.lastPlainReason)
    }

    /**
     * Found by seed 20260927, case 739 (M-350). The macro's body invokes the macro, and the math
     * engine's parser expanded it with no depth limit: the build never returned. On screen that
     * pinned a math loader thread (and grew its buffer until the heap ran out); in the PDF export it
     * blocked the export. Fixed by `MacroExpansionLimit` (NEW-10). Minimal form below.
     */
    @Test(timeout = 60_000)
    fun `a self-referential newcommand does not hang the math engine`() =
        assertRenders("\$\\newcommand{\\a}{\\a}\\a\$", expectedPlain = null)

    /**
     * The shape of the fuzz slice's overflows (NEW-11): quotes nested far past the reader's limit.
     * Every walker over the parsed tree recurses once per level. The reader's parse hands back an
     * empty tree past `NestingLimit`, so the model is plain text for [PlainReason.TOO_DEEP]. The
     * assertion fails if the nesting guard is removed from the reader's parse: the model would then
     * not be TOO_DEEP (it would overflow, or render).
     */
    @Test(timeout = 60_000)
    fun `quotes nested thousands deep render as plain text instead of overflowing`() =
        assertRenders(">".repeat(DEEP) + " deep", expectedPlain = PlainReason.TOO_DEEP)

    /**
     * The nesting guard as the only thing that can decide the outcome. A test thread's stack is
     * big enough to walk 5,000 levels, so the test above passes with the guard removed from a walker
     * alone. On a small stack (an Android background thread has about 1 MB; this one has 256 KB) any
     * walker that recurses once per level overflows, so the tree must reach none of them. The thread
     * builds the reader's own model the way production does ([PrepareReaderModelUseCase] over
     * `MarkwonRenderer.parseForReader`) and must get [PlainReason.TOO_DEEP]; it then builds the PDF
     * export's tree (`ReaderTree.build`) too. Either path throwing, or the model not being TOO_DEEP,
     * fails the test.
     */
    @Test(timeout = 60_000)
    fun `a tree nested past the limit is never walked, even on a small stack`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val renderer = warmedMarkwonRenderer(activity)
        val markwon = buildPilcrowMarkwon(activity)
        var modelFailure: Throwable? = null
        var reason: PlainReason? = null
        var pdfFailure: Throwable? = null
        val thread = Thread(
            null,
            {
                modelFailure = runCatching {
                    val model = PrepareReaderModelUseCase(
                        renderer::parseForReader,
                        ParseMarkdownHeadingsUseCase(),
                        inlineText = renderer::readerInlineText,
                    ).prepare(">".repeat(DEEP) + " deep", RenderMode.MARKDOWN)
                    reason = (model as? ReaderModel.Plain)?.reason
                }.exceptionOrNull()
                pdfFailure = runCatching { ReaderTree.build(markwon, ">".repeat(DEEP) + " deep", plain = false) }
                    .exceptionOrNull()
            },
            "small-stack",
            SMALL_STACK_BYTES,
        )
        thread.start()
        thread.join(JOIN_LIMIT_MS)
        assertFalse("the small-stack thread did not finish", thread.isAlive)
        assertNull("building the reader's model threw: $modelFailure", modelFailure)
        assertEquals(PlainReason.TOO_DEEP, reason)
        assertNull("building the reader tree threw: $pdfFailure", pdfFailure)
    }

    private companion object {
        const val FORMULA_TIMEOUT_MS = 5_000L
        const val HANG_LIMIT_MS = 30_000L
        const val DEEP = 5_000
        const val SMALL_STACK_BYTES = 256L * 1024
        const val JOIN_LIMIT_MS = 60_000L
    }
}
