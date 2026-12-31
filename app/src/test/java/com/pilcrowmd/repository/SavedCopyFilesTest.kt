// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** S8-A210: the saved copies on disk. A copy is there whole or not at all, and only under its own address. */
@RunWith(RobolectricTestRunner::class)
class SavedCopyFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val lent = Uri.parse("content://chat/note/1")
    private val old = SavedCopy(lent, "plan.md", 1L)
    private val new = SavedCopy(lent, "plan.md", 2L)
    private val copies by lazy { SavedCopyFiles(folder.root) }
    private val dir get() = File(folder.root, "saved_copies")

    @Test
    fun aNameWithAnySignsComesBack() {
        val copy = SavedCopy(lent, "a/b c\t:?#%.md\nx", 7L)
        copies.write(copy, "x".toByteArray())
        assertEquals(copy, copies.find(lent))
        assertEquals(copy, copies.read(copy.address)?.first)
        assertEquals("the address survives being stored as text", copy.address, Uri.parse(copy.address.toString()))
        assertEquals(copy.name, copy.address.lastPathSegment)
        assertEquals(SavedCopyFiles.keyOf(lent), SavedCopyFiles.keyIn(copy.address))
    }

    /** The disk takes the bytes but not the sync: the copy that was there stays, and nothing else is left. */
    @Test
    fun aWriteThatFailsLeavesTheCopyBeforeIt() {
        copies.write(old, "old".toByteArray())
        val full = SavedCopyFiles(folder.root) { throw IOException("disk full") }
        assertThrows(IOException::class.java) { full.write(new, "new text".toByteArray()) }
        assertArrayEquals("old".toByteArray(), copies.read(old.address)?.second)
        assertEquals(1L, copies.find(lent)?.savedAt)
        assertEquals("no part of the failed write is left", 1, dir.list()?.size)
    }

    /** The app is killed while it writes: at that moment the bytes are in the temp file only. */
    @Test
    fun aKillWhileWritingLeavesTheCopyBeforeIt() {
        copies.write(old, "old".toByteArray())
        val atTheKill = folder.newFolder("after-the-kill")
        val dying = SavedCopyFiles(folder.root) { dir.copyRecursively(File(atTheKill, "saved_copies")) }
        dying.write(new, "new text".toByteArray())

        val next = SavedCopyFiles(atTheKill)
        assertEquals("control: the kill came in the middle of a write", 2, File(atTheKill, "saved_copies").list()?.size)
        assertArrayEquals("old".toByteArray(), next.read(old.address)?.second)
        assertEquals(setOf(SavedCopyFiles.keyOf(lent)), next.keys())
        next.sweep()
        assertEquals("the rest of it is swept away", 1, File(atTheKill, "saved_copies").list()?.size)
        assertArrayEquals("old".toByteArray(), next.read(old.address)?.second)
    }

    @Test
    fun aFileCutShortIsNoCopy() {
        copies.write(old, "old text".toByteArray())
        val file = dir.listFiles()!!.single()
        file.writeBytes(file.readBytes().dropLast(3).toByteArray())
        assertNull(copies.read(old.address))
    }

    /** Another app may name an address; only the exact one of a copy that is there gives a text. */
    @Test
    fun onlyItsOwnAddressReadsACopy() {
        copies.write(old, "old".toByteArray())
        File(folder.root, "secret.copy").writeText("secret")
        listOf(
            "pilcrow-copy:/${SavedCopyFiles.keyOf(lent)}/other.md",
            "pilcrow-copy:/..%2Fsecret/plan.md",
            "pilcrow-copy:/",
            "pilcrow-copy:opaque",
        ).forEach { assertNull(it, copies.read(Uri.parse(it))) }
    }

    @Test
    fun twinsHaveTheSameNameAndTheSameBytes() {
        val bytes = "same".toByteArray()
        val twin = Uri.parse("content://chat/note/2")
        copies.write(old, bytes)
        copies.write(SavedCopy(twin, "plan.md", 1L), bytes)
        copies.write(SavedCopy(Uri.parse("content://chat/note/3"), "other.md", 1L), bytes)
        copies.write(SavedCopy(Uri.parse("content://chat/note/4"), "plan.md", 1L), "sane".toByteArray())
        assertEquals(listOf(twin), copies.twinsOf(old, bytes))
    }

    @Test
    fun withNoFolderYetThereAreNoCopies() {
        assertTrue(copies.keys().isEmpty())
        copies.sweep()
        copies.delete("x")
    }
}
