// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.repository.ByteFingerprint
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.storage.FileMove
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A197 (#58): kept unsaved text goes along with a moved file only onto the text it was typed on. */
@RunWith(RobolectricTestRunner::class)
class KeptTextMoverTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val old = Uri.parse("content://p/document/old")
    private val new = Uri.parse("content://p/document/new")
    private val moves = listOf(FileMove(old, new, "new.md"))
    private val draft = Draft(old, "typed text", "CRLF", ByteFingerprint.of("one\ntwo\n"), 5L)

    private val drafts by lazy { LocalDraftRepository(temp.root) }
    private var onDisk: Result<FileText> = Result.success(FileText("one\r\ntwo\r\n", isUtf8 = true))
    private var open = emptySet<Uri>()
    private var whileReading: () -> Unit = {}

    // Strict: a write to any file fails the test.
    private val files = object : FileRepository by mockk() {
        override suspend fun readFile(uri: Uri): Result<FileText> {
            assertEquals("only the file in the new place is read", new, uri)
            whileReading()
            return onDisk
        }
    }

    private fun follow(drafts: DraftRepository = this.drafts) = runBlocking {
        KeptTextMover(files, drafts, Dispatchers.Default) { open }.follow(moves)
    }

    private fun assertStays(why: String) = runBlocking {
        assertEquals(why, draft, drafts.read(old))
        assertNull(why, drafts.read(new))
    }

    @Before
    fun setUp() = runBlocking { drafts.write(draft).getOrThrow() }

    @Test
    fun `the same text in the new place - the kept text goes along, unchanged`() = runBlocking {
        follow()

        assertEquals(draft.copy(uri = new), drafts.read(new))
        assertNull(drafts.read(old))
    }

    @Test
    fun `a file that changed, that cannot be read or is not UTF-8 - the kept text stays`() {
        onDisk = Result.success(FileText("one\ntwo\nthree\n", isUtf8 = true))
        follow()
        assertStays("changed")

        onDisk = Result.failure(java.io.IOException("offline"))
        follow()
        assertStays("no answer")

        onDisk = Result.success(FileText("one\ntwo\n", isUtf8 = false))
        follow()
        assertStays("not UTF-8")
    }

    @Test
    fun `a file with kept text of its own keeps that`() = runBlocking {
        val own = draft.copy(uri = new, text = "its own")
        drafts.write(own).getOrThrow()

        follow()

        assertEquals(own, drafts.read(new))
        assertEquals(draft, drafts.read(old))
    }

    @Test
    fun `text of a document that is open is left to it, in the old place and in the new`() {
        open = setOf(old)
        follow()
        assertStays("open under the old URI")

        open = setOf(new)
        follow()
        assertStays("open under the new URI")
    }

    @Test
    fun `a file opened, or typed in, while it is being read - nothing is written over it`() = runBlocking {
        whileReading = { open = setOf(new) }
        follow()
        assertStays("opened")

        open = emptySet()
        val typed = draft.copy(uri = new, text = "typed just now")
        whileReading = { runBlocking { drafts.write(typed).getOrThrow() } }
        follow()
        assertEquals(typed, drafts.read(new))
        assertEquals(draft, drafts.read(old))
    }

    @Test
    fun `kept text that is by then typed on another text stays`() = runBlocking {
        val later = draft.copy(text = "typed later", baseline = ByteFingerprint.of("another text\n"))
        whileReading = { runBlocking { drafts.write(later).getOrThrow() } }

        follow()

        assertEquals(later, drafts.read(old))
        assertNull(drafts.read(new))
    }

    @Test
    fun `a file opened while this runs - the old copy stays as well`() = runBlocking {
        val opensMeanwhile = object : DraftRepository by drafts {
            override suspend fun write(draft: Draft): Result<Unit> = drafts.write(draft).also { open = setOf(new) }
        }

        follow(opensMeanwhile)

        assertEquals(draft, drafts.read(old))
    }
}
