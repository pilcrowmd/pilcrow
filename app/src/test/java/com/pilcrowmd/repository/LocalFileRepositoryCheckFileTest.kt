// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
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

    // S8-A173 (#55): a note of an added folder, and the top of that folder, as the provider names them.
    private val folder: Uri = DocumentsContract.buildTreeDocumentUri(STORAGE, "primary:Documents/Workshop")
    private val note: Uri = DocumentsContract.buildDocumentUriUsingTree(folder, "primary:Documents/Workshop/n.md")
    private val top: Uri = DocumentsContract.buildDocumentUriUsingTree(folder, "primary:Documents/Workshop")

    private fun checkNote(): FileCheck = runBlocking { repo.checkFile(note) }

    private fun noteGone() {
        // What ExternalStorageProvider threw on API 36 for a deleted note of an added folder (measured).
        every { resolver.query(note, any(), null, null, null) } throws IllegalArgumentException(
            "Failed to determine if primary:Documents/Workshop/n.md is child of primary:Documents/Workshop",
        )
    }

    private fun topAnswers(block: () -> android.database.Cursor?) {
        every { resolver.query(top, any(), null, null, null) } answers { block() }
    }

    @Test
    fun `S8-A173 #55 - a note gone from a folder that still answers is missing`() {
        noteGone()
        topAnswers { MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID)).apply { addRow(arrayOf("x")) } }
        assertEquals(FileCheck.Missing, checkNote())
    }

    @Test
    fun `S8-A173 #55 - when the folder does not answer either, it stays unknown`() {
        noteGone()
        topAnswers { throw IllegalStateException("offline") }
        assertEquals(FileCheck.Unknown, checkNote())
        topAnswers { throw SecurityException("grant gone") }
        assertEquals(FileCheck.Unknown, checkNote())
        topAnswers { null }
        assertEquals(FileCheck.Unknown, checkNote())
        topAnswers { MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID)) }
        assertEquals(FileCheck.Unknown, checkNote())
    }

    @Test
    fun `S8-A173 #55 - any other failure of a folder note stays unknown, even when the folder answers`() {
        topAnswers { MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID)).apply { addRow(arrayOf("x")) } }
        every { resolver.query(note, any(), null, null, null) } throws IllegalStateException("slow provider")
        assertEquals(FileCheck.Unknown, checkNote())
        every { resolver.query(note, any(), null, null, null) } throws SecurityException("refused")
        assertEquals(FileCheck.Unknown, checkNote())
    }

    @Test
    fun `S8-A173 #55 - the top of the folder itself rejected is unknown, never missing`() {
        every { resolver.query(top, any(), null, null, null) } throws IllegalArgumentException("gone")
        assertEquals(FileCheck.Unknown, runBlocking { repo.checkFile(top) })
    }

    @Test
    fun `S8-A173 #55 - a rejected file outside any folder tree is unknown`() {
        val picked = DocumentsContract.buildDocumentUri(STORAGE, "primary:Download/p.md")
        every { resolver.query(picked, any(), null, null, null) } throws IllegalArgumentException("gone")
        // Any answer from the provider's root must not matter: a picked file has no folder to ask.
        every { resolver.query(match { it != picked }, any(), null, null, null) } answers {
            MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID)).apply { addRow(arrayOf("x")) }
        }
        assertEquals(FileCheck.Unknown, runBlocking { repo.checkFile(picked) })
    }

    private companion object {
        const val STORAGE = "com.android.externalstorage.documents"
    }
}
