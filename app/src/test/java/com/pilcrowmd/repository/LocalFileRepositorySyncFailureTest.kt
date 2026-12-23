// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileDescriptor

/**
 * S8-A179, Safeguard 1: a save whose fsync fails because the disk refused the bytes is a failed save
 * with its staged copy kept, and a descriptor that cannot be synced at all (a virtual provider's pipe)
 * still saves. The fsync is a seam of [LocalFileRepository]: no descriptor's fsync can be made to fail
 * on a developer machine ([SaveFault.DESCRIPTOR_SYNC_FAILED]). Everything else is real: files, journal,
 * the production write. Files are compared byte by byte.
 */
@RunWith(RobolectricTestRunner::class)
class LocalFileRepositorySyncFailureTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var resolver: ContentResolver
    private lateinit var walBaseDir: File
    private lateinit var target: File
    private lateinit var rig: SaveFaultRig
    private val uri: Uri = Uri.parse("content://test/document/sync.md")

    // What fsync answers; null: it works.
    private var syncErrno: Int? = null
    private var syncCalls = 0
    private val fsync: (FileDescriptor) -> Unit = {
        syncCalls++
        syncErrno?.let { throw ErrnoException("fsync", it) }
    }

    @Before
    fun setup() {
        resolver = mockk(relaxed = false)
        walBaseDir = tempFolder.newFolder("nobackup")
        target = tempFolder.newFile("sync.md").apply { writeBytes(ORIGINAL) }
        rig = SaveFaultRig(resolver, walBaseDir, tempFolder.newFolder("provider"))
        every { resolver.openFileDescriptor(uri, "r") } answers { SaveFaultRig.openR(target) }
        rig.openWriteWorks(uri, target)
    }

    private fun repository() = LocalFileRepository(resolver, walBaseDir, fsync)

    private fun save(): Result<Unit> = runBlocking { repository().saveFile(uri, NEW_TEXT) }

    private fun assertFailedSaveKeepsItsCopy(errno: Int) {
        syncErrno = errno

        val result = save()

        assertTrue("the save must report failure", result.isFailure)
        assertFalse("the failure must carry a message", result.exceptionOrNull()?.message.isNullOrBlank())
        assertEquals("precondition: the failure came from fsync", 1, syncCalls)
        assertArrayEquals(
            "the staged copy must hold the complete new bytes",
            NEW,
            rig.slotFile(uri, ".content").readBytes(),
        )
        assertTrue("the commit marker must be kept", rig.slotFile(uri, ".committing").exists())

        // What the disk kept of the unsynced write is unknown; the worst case is nothing.
        SaveFaultRig.truncate(target)
        syncErrno = null
        assertTrue(runBlocking { repository().recoverPendingSaves() }.isSuccess)
        assertArrayEquals("the next launch writes the staged copy", NEW, target.readBytes())
        assertEquals("the journal is empty after recovery", emptyList<String>(), rig.journalFiles())
    }

    @Test
    fun `a disk error at fsync is a failed save and the staged copy stays`() =
        assertFailedSaveKeepsItsCopy(OsConstants.EIO)

    @Test
    fun `a full disk at fsync is a failed save and the staged copy stays`() =
        assertFailedSaveKeepsItsCopy(OsConstants.ENOSPC)

    @Test
    fun `a quota reached at fsync is a failed save and the staged copy stays`() =
        assertFailedSaveKeepsItsCopy(OsConstants.EDQUOT)

    // ext4 answers EROFS once it has gone read-only after an error: the bytes are not on the disk.
    @Test
    fun `a disk that went read-only at fsync is a failed save and the staged copy stays`() =
        assertFailedSaveKeepsItsCopy(OsConstants.EROFS)

    @Test
    fun `a provider whose descriptor cannot be synced still saves`() {
        for (errno in listOf(OsConstants.EINVAL, OsConstants.ENOSYS, OsConstants.EOPNOTSUPP)) {
            target.writeBytes(ORIGINAL)
            syncErrno = errno
            syncCalls = 0

            val result = save()

            assertTrue("errno $errno: saved, as before", result.isSuccess)
            assertEquals("precondition: fsync was asked", 1, syncCalls)
            assertArrayEquals("errno $errno: the file holds the new bytes", NEW, target.readBytes())
            assertEquals("errno $errno: no staged copy is left", emptyList<String>(), rig.journalFiles())
        }
    }

    @Test
    fun `a recovery whose fsync fails keeps the staged copy for the next launch`() {
        syncErrno = OsConstants.EIO
        assertTrue(save().isFailure)
        SaveFaultRig.truncate(target)

        assertEquals(0, runBlocking { repository().recoverPendingSaves() }.getOrThrow())

        assertArrayEquals(NEW, rig.slotFile(uri, ".content").readBytes())
    }

    @Test
    fun `a save whose fsync works is saved with no staged copy left`() {
        val result = save()

        assertTrue(result.isSuccess)
        assertEquals(1, syncCalls)
        assertArrayEquals(NEW, target.readBytes())
        assertEquals(emptyList<String>(), rig.journalFiles())
    }

    private companion object {
        const val ORIGINAL_TEXT = "# Original\n\nthe text before the save\n"
        const val NEW_TEXT = "# New\n\nthe text the user saved, with ż and 漢\n"
        val ORIGINAL = ORIGINAL_TEXT.toByteArray(Charsets.UTF_8)
        val NEW = NEW_TEXT.toByteArray(Charsets.UTF_8)
    }
}
