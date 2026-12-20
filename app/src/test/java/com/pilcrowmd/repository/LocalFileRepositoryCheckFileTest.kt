// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract.Document
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.FileNotFoundException

/**
 * S8-A142 T5: asking the provider whether a file is still there. "Missing" must be the provider's own
 * answer (no cursor, an empty one, FileNotFoundException); a refusal or any other failure is
 * "Unknown", never "Missing", so the lost-grant state keeps its own text.
 */
@RunWith(RobolectricTestRunner::class)
class LocalFileRepositoryCheckFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val uri: Uri = Uri.parse("content://test/doc/trip.md")
    private val resolver: ContentResolver = mockk()

    private val repo by lazy { LocalFileRepository(resolver, tempFolder.newFolder("nobackup")) }

    private fun check(): FileCheck = runBlocking { repo.checkFile(uri) }

    private fun answer(block: () -> android.database.Cursor?) {
        every { resolver.query(uri, any(), null, null, null) } answers { block() }
    }

    @Test
    fun aRowIsPresentWithItsLastModified() {
        answer { MatrixCursor(arrayOf(Document.COLUMN_LAST_MODIFIED)).apply { addRow(arrayOf(1_234L)) } }
        assertEquals(FileCheck.Present(1_234L), check())
    }

    @Test
    fun aProviderThatGivesNoTimeIsStillPresent() {
        answer { MatrixCursor(arrayOf(Document.COLUMN_LAST_MODIFIED)).apply { addRow(arrayOf<Any?>(null)) } }
        assertEquals(FileCheck.Present(null), check())
    }

    @Test
    fun noCursorAnEmptyOneOrFileNotFoundAreMissing() {
        answer { null }
        assertEquals(FileCheck.Missing, check())
        answer { MatrixCursor(arrayOf(Document.COLUMN_LAST_MODIFIED)) }
        assertEquals(FileCheck.Missing, check())
        answer { throw FileNotFoundException("gone") }
        assertEquals(FileCheck.Missing, check())
    }

    @Test
    fun aRefusalOrABadUriIsUnknownNotMissing() {
        answer { throw SecurityException("no grant") }
        assertEquals(FileCheck.Unknown, check())
        answer { throw IllegalArgumentException("bad uri") }
        assertEquals(FileCheck.Unknown, check())
    }

    @Test
    fun anyOtherProviderFailureIsUnknownAndNeverThrows() {
        answer { throw UnsupportedOperationException("provider says no") }
        assertEquals(FileCheck.Unknown, check())
        answer { throw IllegalStateException("provider not ready") }
        assertEquals(FileCheck.Unknown, check())
    }
}
