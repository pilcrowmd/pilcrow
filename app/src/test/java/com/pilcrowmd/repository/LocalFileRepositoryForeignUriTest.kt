// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

/**
 * S8-A115 (#33): files handed over by other apps. A provider that is not a SAF DocumentsProvider
 * (a file manager's own provider) may serve only a stream, and a file:// URI has no provider at all.
 * Both must open; a read-only grant must still persist read.
 */
@RunWith(RobolectricTestRunner::class)
class LocalFileRepositoryForeignUriTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val foreign: Uri = Uri.parse("content://pl.example.files/storage/emulated/0/notes/readme.md")

    @Test
    fun readsAStreamOnlyProviderThatRefusesAFileDescriptor() = runBlocking {
        val resolver = mockk<ContentResolver>()
        every { resolver.openFileDescriptor(foreign, any()) } throws FileNotFoundException("no fd")
        every { resolver.openInputStream(foreign) } returns ByteArrayInputStream("# Hi\n".toByteArray())

        val text = LocalFileRepository(resolver, tempFolder.newFolder("wal")).readFile(foreign).getOrThrow()

        assertEquals("# Hi\n", text.content)
    }

    @Test
    fun readsAFileSchemeUri() = runBlocking {
        val file = tempFolder.newFile("plain.md").apply { writeText("file scheme") }
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver

        val text = LocalFileRepository(resolver, tempFolder.newFolder("wal")).readFile(Uri.fromFile(file)).getOrThrow()

        assertEquals("file scheme", text.content)
    }

    @Test
    fun aReadOnlyGrantStillPersistsRead() = runBlocking {
        val resolver = mockk<ContentResolver>(relaxed = true)
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        every { resolver.takePersistableUriPermission(foreign, both) } throws SecurityException("read only")

        val result = LocalFileRepository(resolver, tempFolder.newFolder("wal")).takePersistableUriPermission(foreign)

        verify { resolver.takePersistableUriPermission(foreign, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        assertTrue(result.isSuccess)
    }
}
