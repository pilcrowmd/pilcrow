// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.content.ContentResolver
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/**
 * F-02 (S8-A170): a copy a save set aside (`<key>-kept-<n>`, [PendingSaveJournal.park]) because another
 * app had changed the file is only ever offered to the user. A later start never writes it into the file
 * by itself, whatever the file holds then, and a save that is retried sets it aside once, not once per try.
 *
 * Every case starts from the same real history: a save was killed after its slot was committed, another
 * app then wrote the file, and the user's next save succeeded, setting the killed save's text aside.
 * Real files and a real journal; only the ContentResolver is a (strict) mock.
 */
@RunWith(RobolectricTestRunner::class)
class LocalFileRepositoryKeptSlotTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var resolver: ContentResolver
    private lateinit var walBaseDir: File
    private lateinit var target: File
    private val uri: Uri = Uri.parse("content://test/doc/kept.md")

    @Before
    fun setup() {
        resolver = mockk(relaxed = false)
        walBaseDir = tempFolder.newFolder("nobackup")
        target = tempFolder.newFile("kept.md").apply { writeText(ORIGINAL) }
        every { resolver.openFileDescriptor(uri, "r") } answers { SaveFaultRig.openR(target) }
        writeWorks()
    }

    /** A brand-new repository over the same disk: the next start, with nothing kept in memory. */
    private fun relaunch() = LocalFileRepository(resolver, walBaseDir)

    private fun writeWorks() {
        every { resolver.openFileDescriptor(uri, "wt") } answers { SaveFaultRig.openWt(target) }
    }

    private val journalDir get() = File(walBaseDir, "pending_saves")

    /** The texts of the complete set-aside copies (content, `.uri` and marker all there). */
    private fun keptTexts(): List<String> = journalDir.listFiles().orEmpty()
        .filter { it.name.contains("-kept-") && it.name.endsWith(".content") }
        .filter { File(journalDir, it.name.removeSuffix(".content") + ".committing").exists() }
        .filter { File(journalDir, it.name.removeSuffix(".content") + ".uri").exists() }
        .map { it.readText() }

    /** A killed save of [STAGED] whose file another app then wrote: a pending slot in conflict. */
    private fun conflictPending() = runBlocking {
        assertTrue(relaunch().debugStageWithoutCommit(uri, STAGED).isSuccess)
        target.writeText(OTHER_APP)
        assertEquals("fixture: recovery keeps the conflict", 0, relaunch().recoverPendingSaves().getOrThrow())
        assertEquals("fixture: the other app's text is untouched", OTHER_APP, target.readText())
    }

    /** [conflictPending], then the user's save succeeds: [STAGED] is set aside, the file holds [USER_EDIT]. */
    private fun setAside() = runBlocking {
        conflictPending()
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isSuccess)
        assertEquals("fixture: the file holds the user's save", USER_EDIT, target.readText())
        assertEquals("fixture: one set-aside copy", listOf(STAGED), keptTexts())
        assertEquals("fixture: it is listed for the user", 1, relaunch().strandedSlots().getOrThrow().size)
    }

    /** The next start's recovery, then: the file must hold [expected], and the set-aside copy must still be offered. */
    private fun assertStartLeavesFileAndOffersCopy(expected: String) = runBlocking {
        relaunch().recoverPendingSaves()
        assertEquals("the start must not write the set-aside copy into the file", expected, target.readText())
        assertEquals("the set-aside copy must stay, offered", listOf(STAGED), keptTexts())
        assertEquals(1, relaunch().strandedSlots().getOrThrow().size)
    }

    // ---- Cold start with a set-aside copy ----

    @Test
    fun `cold start - a file that is now empty is left empty and the copy is offered`() {
        setAside()
        target.writeText("")
        assertStartLeavesFileAndOffersCopy("")
    }

    @Test
    fun `cold start - a file changed to the start of the set-aside text is left alone`() {
        setAside()
        val prefix = STAGED.substring(0, STAGED.length / 2)
        target.writeText(prefix)
        assertStartLeavesFileAndOffersCopy(prefix)
    }

    @Test
    fun `cold start - a file another app changed again is left alone`() {
        setAside()
        target.writeText(OTHER_APP_AGAIN)
        assertStartLeavesFileAndOffersCopy(OTHER_APP_AGAIN)
    }

    @Test
    fun `cold start - an unchanged file keeps the user's save`() {
        setAside()
        assertStartLeavesFileAndOffersCopy(USER_EDIT)
    }

    @Test
    fun `cold start - a file that cannot be read is not written`() {
        setAside()
        every { resolver.openFileDescriptor(uri, "r") } throws SecurityException("no read grant")
        assertStartLeavesFileAndOffersCopy(USER_EDIT)
    }

    @Test
    fun `cold start - a file that already holds the set-aside text lets the copy go, as before`() = runBlocking {
        setAside()
        target.writeText(STAGED)
        relaunch().recoverPendingSaves()
        assertEquals(STAGED, target.readText())
        assertEquals("nothing is lost: the file holds exactly that text", emptyList<String>(), keptTexts())
    }

    // ---- Retries ----

    @Test
    fun `a save retried after failed opens sets the copy aside once`() = runBlocking {
        conflictPending()
        every { resolver.openFileDescriptor(uri, "wt") } throws IOException("provider busy")
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isFailure)
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isFailure)
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isFailure)
        assertEquals("one copy per text, not one per try", listOf(STAGED), keptTexts())
        val listed = relaunch().strandedSlots().getOrThrow()
        assertEquals("and one entry for the user, not the pending slot beside it", 1, listed.size)

        writeWorks()
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isSuccess)
        assertEquals(USER_EDIT, target.readText())
        assertStartLeavesFileAndOffersCopy(USER_EDIT)
    }

    /** A failed open used to put the pending slot back beside its set-aside copy, as a slot recovery may write. */
    @Test
    fun `after a failed open, a file emptied by another app stays empty`() = runBlocking {
        conflictPending()
        every { resolver.openFileDescriptor(uri, "wt") } throws IOException("provider busy")
        assertTrue(relaunch().saveFile(uri, USER_EDIT).isFailure)
        writeWorks()
        target.writeText("")

        assertStartLeavesFileAndOffersCopy("")
    }

    /**
     * A set-aside copy that stopped half-way (content only, or content and `.uri` but no marker) is
     * dropped at the next start. A save in the same run must not take it for a finished copy, or the
     * text is gone once that save succeeds.
     */
    @Test
    fun `a half-made set-aside copy is not taken for a finished one`() {
        listOf(false, true).forEach { withUri ->
            journalDir.deleteRecursively()
            target.writeText(ORIGINAL)
            conflictPending()
            val key = PendingSaveJournal(walBaseDir).keyOf(uri)
            File(journalDir, "$key-kept-1.content").writeText(STAGED)
            if (withUri) File(journalDir, "$key-kept-1.uri").writeText(uri.toString())
            assertEquals("fixture: the half-made copy does not count", emptyList<String>(), keptTexts())

            assertTrue(runBlocking { relaunch().saveFile(uri, USER_EDIT) }.isSuccess)

            assertStartLeavesFileAndOffersCopy(USER_EDIT)
        }
    }

    /**
     * The file holds the set-aside text when a later save of the user's is killed before its open. The
     * pending save must land first: a copy taken for DONE before it would be dropped, and its text then
     * written over.
     */
    @Test
    fun `a pending save over a file holding the set-aside text is applied before the copy is judged`() {
        setAside()
        target.writeText(STAGED)
        every { resolver.openFileDescriptor(uri, "wt") } throws ProcessDeath("after stage")
        assertThrows(ProcessDeath::class.java) { runBlocking { relaunch().saveFile(uri, LATER_EDIT) } }
        assertEquals("fixture: the file still holds the set-aside text", STAGED, target.readText())
        writeWorks()
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    /** The pending save cannot be written at this start: the copy the file still holds must wait for it. */
    @Test
    fun `a pending save that fails at the start keeps the set-aside copy the file holds`() = runBlocking {
        setAside()
        target.writeText(STAGED)
        every { resolver.openFileDescriptor(uri, "wt") } throws ProcessDeath("after stage")
        assertThrows(ProcessDeath::class.java) { runBlocking { relaunch().saveFile(uri, LATER_EDIT) } }
        every { resolver.openFileDescriptor(uri, "wt") } throws IOException("provider busy at this start")

        relaunch().recoverPendingSaves()
        assertEquals("fixture: the pending save could not be written", STAGED, target.readText())
        assertEquals("the copy waits for the pending save", listOf(STAGED), keptTexts())

        writeWorks()
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    // ---- The app killed at each step of a later save, with a set-aside copy present ----

    @Test
    fun `killed after staging, before the open - the user's save lands and the copy stays`() {
        setAside()
        every { resolver.openFileDescriptor(uri, "wt") } throws ProcessDeath("after stage")
        assertThrows(ProcessDeath::class.java) { runBlocking { relaunch().saveFile(uri, LATER_EDIT) } }
        assertEquals(USER_EDIT, target.readText())
        writeWorks()
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    @Test
    fun `killed after the open emptied the file - the user's save lands, not the copy`() {
        setAside()
        every { resolver.openFileDescriptor(uri, "wt") } answers {
            SaveFaultRig.truncate(target)
            throw ProcessDeath("after truncate")
        }
        assertThrows(ProcessDeath::class.java) { runBlocking { relaunch().saveFile(uri, LATER_EDIT) } }
        assertEquals("fixture: the kill left the file empty", "", target.readText())
        writeWorks()
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    @Test
    fun `killed after part of the write - the user's save lands, not the copy`() {
        setAside()
        every { resolver.openFileDescriptor(uri, "wt") } answers {
            target.writeText(LATER_EDIT.substring(0, 4))
            throw ProcessDeath("mid-write")
        }
        assertThrows(ProcessDeath::class.java) { runBlocking { relaunch().saveFile(uri, LATER_EDIT) } }
        writeWorks()
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    @Test
    fun `killed after the write, before the slot is cleared - the file keeps the save and the copy stays`() {
        setAside()
        assertTrue(runBlocking { relaunch().debugStageWithoutCommit(uri, LATER_EDIT) }.isSuccess)
        target.writeText(LATER_EDIT)
        assertStartLeavesFileAndOffersCopy(LATER_EDIT)
    }

    private companion object {
        const val ORIGINAL = "The original text of the file."
        const val STAGED = "Staged by Pilcrow: a long enough line to cut in half."
        const val OTHER_APP = "Edited elsewhere, by another app."
        const val OTHER_APP_AGAIN = "Edited elsewhere again."
        const val USER_EDIT = "The user's own save after the conflict."
        const val LATER_EDIT = "A later save of the user's."
    }
}
