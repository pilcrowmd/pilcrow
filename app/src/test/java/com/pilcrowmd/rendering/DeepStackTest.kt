// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.DeepStack
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.CountRelativeImagesUseCase
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.export.PdfExporter
import com.pilcrowmd.testing.failureOnStack
import io.mockk.every
import io.mockk.spyk
import org.commonmark.node.CustomBlock
import org.commonmark.node.Visitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A169: the work that walks a whole tree runs on [DeepStack]'s thread, and that thread has room. How deep
 * a document each path holds is a device question (an ART frame is not a JVM one): measured on an API 34
 * emulator, see [DeepStack].
 */
@RunWith(RobolectricTestRunner::class)
class DeepStackTest {

    private val headings = ParseMarkdownHeadingsUseCase()

    private fun threadName() = Thread.currentThread().name

    @Suppress("SwallowedException") // The overflow is the measurement.
    @Test
    fun `the thread holds a much deeper recursion than a small one`() {
        fun depth(calls: Int = 0): Int = try {
            depth(calls + 1)
        } catch (e: StackOverflowError) {
            calls
        }
        var small = 0
        var deep = 0
        // The last round counts: by then the recursion is compiled for both.
        repeat(ROUNDS) {
            assertNull(failureOnStack(SMALL_KB) { small = depth() })
            deep = DeepStack.run { depth() }
        }
        assertTrue("the small stack was measured", small > 0)
        assertTrue("$deep calls against $small on $SMALL_KB KB", deep > 2 * small)
    }

    @Test
    fun `the reader's parse runs on it`() {
        var ranOn = ""
        val prepare = PrepareReaderModelUseCase({
            ranOn = threadName()
            headings.parseTree(it)
        }, headings)
        assertTrue(prepare.prepare("text", RenderMode.MARKDOWN) is ReaderModel.Markdown)
        assertEquals(DEEP, ranOn)
    }

    @Test
    fun `the count of the note's pictures runs on it`() {
        var ranOn = ""
        val block = object : CustomBlock() {
            override fun accept(visitor: Visitor) {
                ranOn = threadName()
            }
        }
        CountRelativeImagesUseCase()(ReaderModel.Markdown("", listOf(block), emptyList(), emptyMap(), emptyList()))
        assertEquals(DEEP, ranOn)
    }

    /** Pass 2 needs a real PdfDocument, which Robolectric refuses, so the export is stopped where it starts. */
    @Test
    fun `the PDF export runs on it`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val renderer = spyk(warmedMarkwonRenderer(context))
        var ranOn = ""
        every { renderer.printMarkwonFor(any(), any()) } answers {
            ranOn = threadName()
            error("stop here")
        }
        val exporter = PdfExporter(context, renderer, NullMermaidRenderer)
        assertThrows(IllegalStateException::class.java) {
            exporter.exportToUri("text", 1f, Uri.parse("content://t/a.pdf"))
        }
        assertEquals(DEEP, ranOn)
    }

    @Test
    fun `what the work throws reaches the caller`() {
        val thrown = OutOfMemoryError("test")
        assertSame(thrown, runCatching { DeepStack.run { throw thrown } }.exceptionOrNull())
        assertEquals("a result", DeepStack.run { "a result" })
    }

    private companion object {
        const val DEEP = "deep-stack"

        // Not 512: glibc may give a new thread the stack of one that just ended, if that is at most four times
        // what was asked for. Then the small thread ran on [DeepStack]'s old 2 MB, and was as deep (S8-A187).
        const val SMALL_KB = 448
        const val ROUNDS = 20
    }
}
