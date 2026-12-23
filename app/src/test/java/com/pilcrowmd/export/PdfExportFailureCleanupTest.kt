// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.export

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * S8-A165 (F-09): an export whose render throws (a block that fails to measure or draw, or out of
 * memory) closes its PdfDocument and deletes the empty file the picker made. The render is made to
 * fail AFTER the document exists (the print Markwon is fetched after it), so each test reaches the
 * cleanup it is about; before the fix the document stayed open and the file stayed behind.
 */
@RunWith(RobolectricTestRunner::class)
class PdfExportFailureCleanupTest {
    private lateinit var context: Context
    private lateinit var exporter: PdfExporter
    private val target = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Anote.pdf")

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val renderer: MarkwonRenderer = spyk(warmedMarkwonRenderer(context))
        every { renderer.printMarkwonFor(any(), any()) } throws IllegalStateException("render failed")
        exporter = PdfExporter(context, renderer, NullMermaidRenderer)
    }

    @After
    fun tearDown() = unmockkAll()

    /**
     * The document records its own close. (Not "a closed document refuses a page": under Robolectric
     * the native document is never made, so every document reads as closed and that check cannot fail.)
     */
    @Test
    fun aFailedRenderClosesItsPdfDocument() {
        var closes = 0
        val document = object : PdfDocument() {
            override fun close() {
                closes++
                super.close()
            }
        }
        assertThrows(IllegalStateException::class.java) {
            exporter.paginateAndRenderStreaming("# Title\n\nText", pdfDocument = document)
        }
        assertEquals("closed once", 1, closes)
    }

    @Test
    fun aFailedRenderDeletesTheFileThePickerMade() {
        var deleted: Uri? = null
        mockkStatic(DocumentsContract::class)
        every { DocumentsContract.deleteDocument(any(), any()) } answers {
            deleted = secondArg()
            true
        }
        assertThrows(IllegalStateException::class.java) { exporter.exportToUri("# Title\n\nText", 1f, target) }
        assertEquals(target, deleted)
    }
}
