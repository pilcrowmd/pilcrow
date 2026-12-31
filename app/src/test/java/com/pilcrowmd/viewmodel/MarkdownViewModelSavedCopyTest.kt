// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import android.os.Looper
import com.pilcrowmd.repository.Draft
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.repository.FileTooLargeException
import com.pilcrowmd.repository.MAX_SAVED_COPY_BYTES
import com.pilcrowmd.repository.SavedCopy
import com.pilcrowmd.repository.SavedCopyFiles
import com.pilcrowmd.storage.FileMove
import com.pilcrowmd.storage.PANEL_MAX_RECENTS
import com.pilcrowmd.storage.RecentFile
import com.pilcrowmd.storage.ScrollAnchor
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import java.io.IOException
import java.util.concurrent.CountDownLatch

/**
 * **S8-A210**: a note another app lent once opens again from Recent, from the app's own copy, and that copy is
 * never taken for the original. The real store, copies, drafts and list; only the other apps are fake ([SavedCopyRig]).
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelSavedCopyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val rig by lazy { SavedCopyRig(tempFolder.root) }
    private val storage get() = rig.storage
    private val lenders get() = rig.lenders
    private val files get() = rig.files
    private val repository get() = rig.repository
    private val copies get() = rig.copies
    private val drafts get() = rig.drafts

    private val plan = Uri.parse("content://chat/1/plan.md")
    private val other = Uri.parse("content://chat/2/other.md")

    @After
    fun tearDown() {
        rig.close()
    }

    private fun newVm(): MarkdownViewModel = rig.newVm()

    /** See [MarkdownViewModelRenderModeTest.awaitValue] — same barrier, same caveats. */
    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    private fun MarkdownViewModel.row(uri: Uri) = recentFiles.value.firstOrNull { it.uri == uri }
    private fun MarkdownViewModel.text() = currentDocument.value?.content
    private fun textOfCopy(uri: Uri) = files.find(uri)?.let { files.read(it.address)?.second?.toString(Charsets.UTF_8) }

    /** Another app hands over [uri] with [text], and the app has done all it does at an open. */
    private fun MarkdownViewModel.receive(uri: Uri, text: String, opens: Int) {
        lenders.lend(uri, text)
        openFromIntent(uri)
        // The count is the last thing an open writes, so the row and the copy are settled by then.
        awaitValue(opens, "$uri is open") { runBlocking { storage.documentsOpened.first() } }
        assertEquals(text, text())
    }

    /** [plan] was lent, read and closed, and cannot be read any more; its row was tapped. */
    private fun MarkdownViewModel.openCopyOfPlan(text: String = "# plan\n") {
        receive(plan, text, opens = 1)
        closeFile()
        lenders.texts.remove(plan)
        awaitValue(true, "the row opens") { row(plan)?.opens }
        openRecent(plan)
        awaitValue(2, "the copy is open") { runBlocking { storage.documentsOpened.first() } }
    }

    // ── Keeping a copy ──────────────────────────────────────────────────────────────────────

    @Test
    fun aLentNoteOpensFromRecentAfterTheLoan() {
        val vm = newVm()
        vm.openCopyOfPlan()
        val doc = vm.currentDocument.value!!
        assertEquals("# plan\n", doc.content)
        assertEquals("plan.md", doc.displayName)
        assertEquals("it says whose copy it is", plan, doc.savedCopy?.original)
        assertFalse("the row has no lasting access, only a copy", vm.row(plan)!!.available)
        assertEquals("one row, still the note's own", listOf(plan), vm.recentFiles.value.map { it.uri })
        assertTrue("read only", vm.transient.value)
        assertEquals("the copy keeps its date: it was not made anew", 1L, files.find(plan)?.savedAt)
    }

    /** The file is there and was read, up to the limit: an old copy in its place would hide that. */
    @Test
    fun aFileThatHasGrownTooLargeIsNotReplacedByItsCopy() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.closeFile()
        lenders.texts.clear()
        lenders.refusal = FileTooLargeException("too large")
        vm.openRecent(plan)
        awaitValue(true, "it says so") { (vm.fileLoadState.value as? FileLoadState.Error)?.tooLarge }
        assertNull(vm.currentDocument.value)
    }

    @Test
    fun theOriginalComesFirstWhileItCanBeRead() {
        val vm = newVm()
        vm.receive(plan, "old\n", opens = 1)
        vm.closeFile()
        lenders.lend(plan, "new\n")
        vm.openRecent(plan)
        awaitValue("new\n", "the file itself") { vm.text() }
        assertNull(vm.currentDocument.value?.savedCopy)
        assertEquals(plan, vm.currentDocument.value?.uri)
        awaitValue("new\n", "and the copy follows it") { textOfCopy(plan) }
    }

    @Test
    fun aFileTheAppCanAlwaysReadIsNotCopied() {
        lenders.lasting += plan
        val vm = newVm()
        vm.receive(plan, "mine\n", opens = 1)
        assertTrue(files.keys().isEmpty())
    }

    @Test
    fun theBytesAreKeptExactly() {
        val latin1 = byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte(), 0x0D, 0x0A, 0x78, 0x0A)
        val bom = "﻿a\r\nb\nc\r".toByteArray()
        val vm = newVm()
        listOf(plan to latin1, other to bom).forEachIndexed { i, (uri, bytes) ->
            lenders.texts[uri] = bytes
            vm.openFromIntent(uri)
            awaitValue(i + 1, "open") { runBlocking { storage.documentsOpened.first() } }
            assertArrayEquals(bytes, files.read(files.find(uri)!!.address)!!.second)
        }
        vm.closeFile()
        lenders.texts.clear()
        vm.openRecent(plan)
        awaitValue(true, "the copy says it is not UTF-8, as the file did") { vm.currentDocument.value?.notUtf8 }
    }

    @Test
    fun aNoteOverTheLimitIsNotCopiedAndItsOlderCopyGoes() {
        val vm = newVm()
        vm.receive(plan, "a".repeat(MAX_SAVED_COPY_BYTES), opens = 1)
        assertNotNull("just within the limit", files.find(plan))
        vm.closeFile()
        vm.receive(plan, "a".repeat(MAX_SAVED_COPY_BYTES - 1) + "é", opens = 2)
        assertNull("one byte over, though no character more", files.find(plan))
    }

    @Test
    fun withTheSettingOffNothingIsSaved() {
        assertTrue("on until the user says otherwise", runBlocking { storage.keepCopies.first() })
        runBlocking { storage.setKeepCopies(false) }
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        assertTrue(files.keys().isEmpty())
    }

    /** The disk is full: the note is read as ever, nothing is said, and the log does not name the note. */
    @Test
    fun aDiskThatRefusesNeverDisturbsReading() {
        rig.fsync = { throw IOException("no space for plan.md") }
        ShadowLog.clear()
        val vm = newVm()
        vm.receive(plan, "# secret\n", opens = 1)
        assertTrue(vm.fileLoadState.value is FileLoadState.Success)
        assertTrue(files.keys().isEmpty())
        val log = ShadowLog.getLogs().filter { it.tag == "SavedCopies" }
        assertEquals("control: the failure was met", 1, log.size)
        assertFalse(log.any { "plan" in it.msg || "secret" in it.msg || it.throwable != null })
        vm.closeFile()
        lenders.texts.clear()
        awaitValue(false, "the row is what it always was") { vm.row(plan)?.opens }
    }

    @Test
    fun aNewTextThatCannotBeKeptEndsTheOlderCopy() {
        val vm = newVm()
        vm.receive(plan, "old\n", opens = 1)
        vm.closeFile()
        rig.fsync = { throw IOException("no space") }
        vm.receive(plan, "new\n", opens = 2)
        assertTrue("no text older than the one last seen", files.keys().isEmpty())
    }

    /** Such an address is never lent, and a hostile app could name one of our own private files with it. */
    @Test
    fun aFileAddressIsNotCopied() {
        val vm = newVm()
        vm.receive(Uri.parse("file:///data/user/0/app/no_backup/x.md"), "x\n", opens = 1)
        assertTrue(files.keys().isEmpty())
    }

    /** Back closes the app while the copy still waits for the one before it to be written. */
    @Test
    fun aCopyIsFinishedWhenTheAppClosesMeanwhile() = runBlocking {
        val writing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        rig.fsync = {
            writing.countDown()
            goOn.await()
        }
        storage.addRecent(RecentFile(other, "other.md", 1L))
        storage.addRecent(RecentFile(plan, "plan.md", 2L))
        val first = launch(Dispatchers.IO) { copies.keep(other, "other.md", FileText("y", isUtf8 = true)) }
        writing.await()
        val job = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
            copies.keep(plan, "plan.md", FileText("x", isUtf8 = true))
        }
        Thread.sleep(200) // so that it waits, and is cancelled there
        job.cancel()
        goOn.countDown()
        joinAll(first, job)
        assertEquals("x", textOfCopy(plan))
    }

    // ── One row, one copy ───────────────────────────────────────────────────────────────────

    @Test
    fun openedAgainFromTheOtherAppShowsTheNewTextAndReplacesTheCopy() {
        val vm = newVm()
        vm.openCopyOfPlan("old\n")
        vm.receive(plan, "new\n", opens = 3)
        assertNull("the original, not the copy", vm.currentDocument.value?.savedCopy)
        assertEquals("new\n", textOfCopy(plan))
        assertEquals(1, files.keys().size)
    }

    @Test
    fun theSameNoteUnderANewAddressTakesTheOldRowsPlace() {
        val again = Uri.parse("content://chat/9/plan.md")
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.receive(again, "# plan\n", opens = 2)
        awaitValue(listOf(again), "one row") { vm.recentFiles.value.map { it.uri } }
        assertEquals(setOf(SavedCopyFiles.keyOf(again)), files.keys())
    }

    @Test
    fun anotherTextUnderTheSameNameKeepsItsOwnRow() {
        val again = Uri.parse("content://chat/9/plan.md")
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.receive(again, "# plan 2\n", opens = 2)
        awaitValue(listOf(again, plan), "two rows") { vm.recentFiles.value.map { it.uri } }
        assertEquals(2, files.keys().size)
    }

    @Test
    fun twoNotesOpenedRightAfterEachOtherEachKeepTheirOwnText() {
        lenders.lend(plan, "# plan\n")
        lenders.lend(other, "# other\n")
        val writing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        rig.fsync = {
            writing.countDown()
            goOn.await()
        }
        val vm = newVm()
        vm.openFromIntent(plan)
        awaitValue(0L, "the first copy is being written") { writing.count }
        vm.openFromIntent(other)
        awaitValue(listOf(other, plan), "both are in Recent") { vm.recentFiles.value.map { it.uri } }
        Thread.sleep(200) // the clean-up that Recent's change starts would by now have hit the unfinished copy
        goOn.countDown()
        awaitValue(2, "both opened") { runBlocking { storage.documentsOpened.first() } }
        assertEquals("# plan\n", textOfCopy(plan))
        assertEquals("# other\n", textOfCopy(other))
        assertEquals("# other\n", vm.text())
    }

    // ── The switch in Settings (S8-A211) ────────────────────────────────────────────────────

    @Test
    fun switchingOffDeletesEveryCopyAndTheRowsStay() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.receive(other, "# other\n", opens = 2)
        assertEquals("the control: both have a copy", 2, files.keys().size)
        vm.setKeepCopies(false)
        awaitValue(emptySet<String>(), "no copy is left") { files.keys() }
        awaitValue(listOf(false, false), "the rows cannot open") { vm.recentFiles.value.map { it.opens } }
        awaitValue(false, "the switch is off") { vm.keepCopies.value }
    }

    @Test
    fun switchedOffNothingIsKeptAndSwitchedOnTheNextNoteIs() {
        val vm = newVm()
        vm.setKeepCopies(false)
        awaitValue(false, "off") { vm.keepCopies.value }
        vm.receive(plan, "# plan\n", opens = 1)
        assertTrue("nothing is saved", files.keys().isEmpty())
        vm.setKeepCopies(true)
        awaitValue(true, "on") { vm.keepCopies.value }
        vm.receive(other, "# other\n", opens = 2)
        assertEquals("only the note opened since", setOf(SavedCopyFiles.keyOf(other)), files.keys())
    }

    /** The app ended after the choice was stored and before the copies were gone. */
    @Test
    fun copiesLeftBehindWithTheSwitchOffGoAtTheNextStart() {
        runBlocking {
            storage.addRecent(RecentFile(plan, "plan.md", 1L))
            storage.setKeepCopies(false)
            storage.saveLastFileUri(SavedCopy(plan, "plan.md", 1L).address)
        }
        files.write(SavedCopy(plan, "plan.md", 1L), "# plan\n".toByteArray())
        val vm = newVm()
        awaitValue(emptySet<String>(), "the copy is gone") { files.keys() }
        awaitValue(null, "and is not opened again") { runBlocking { storage.lastFileUri.first() } }
        assertNull(vm.currentDocument.value)
    }

    @Test
    fun switchingOffLeavesAnOpenCopyOnScreenUntilItIsClosed() {
        val vm = newVm()
        vm.openCopyOfPlan()
        vm.setKeepCopies(false)
        awaitValue(emptySet<String>(), "the copy is gone") { files.keys() }
        assertEquals("the reader keeps what it shows", "# plan\n", vm.text())
        vm.closeFile()
        awaitValue(false, "the row cannot open") { vm.row(plan)?.opens }
    }

    // ── A copy goes with its row ────────────────────────────────────────────────────────────

    @Test
    fun aRemovedRowTakesItsCopyAlong() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.receive(other, "# other\n", opens = 2)
        vm.removeRecent(plan)
        awaitValue(setOf(SavedCopyFiles.keyOf(other)), "only the other one is left") { files.keys() }
        vm.clearRecents()
        awaitValue(emptySet<String>(), "Clear removes the rest") { files.keys() }
    }

    @Test
    fun theThirtyFirstNotePushesTheFirstCopyOut() {
        val vm = newVm()
        val notes = (1..PANEL_MAX_RECENTS + 1).map { Uri.parse("content://chat/$it/n$it.md") }
        notes.forEachIndexed { i, uri -> vm.receive(uri, "note $i\n", opens = i + 1) }
        val kept = notes.drop(1).map { SavedCopyFiles.keyOf(it) }.toSet()
        awaitValue(kept, "the newest thirty") { files.keys() }
    }

    @Test
    fun aCopyWithoutARowIsCleanedUpAtTheNextStart() {
        runBlocking { storage.addRecent(RecentFile(other, "other.md", 1L)) }
        files.write(SavedCopy(plan, "plan.md", 1L), "left over".toByteArray())
        files.write(SavedCopy(other, "other.md", 1L), "in use".toByteArray())
        newVm()
        awaitValue(setOf(SavedCopyFiles.keyOf(other)), "only the one with a row") { files.keys() }
    }

    @Test
    fun lastingAccessMakesTheCopyUnneeded() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        lenders.lasting += plan
        rig.folderChanges.tryEmit(Unit)
        awaitValue(emptySet<String>(), "a folder with the note was added") { files.keys() }
    }

    @Test
    fun findAgainMakesTheCopyUnneeded() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        val found = Uri.parse("content://files/plan.md")
        lenders.lasting += found
        runBlocking { storage.moveFiles(listOf(FileMove(plan, found, "plan.md"))) }
        awaitValue(emptySet<String>(), "the row stands for the file found") { files.keys() }
        awaitValue(listOf(found), "the row") { vm.recentFiles.value.map { it.uri } }
    }

    // ── A copy is never the original ────────────────────────────────────────────────────────

    @Test
    fun noSaveEverWritesTheCopyOrTheOriginal() {
        val vm = newVm()
        vm.openCopyOfPlan()
        lenders.lend(plan, "the original, newer\n")
        val id = vm.currentDocument.value!!.id
        vm.updateContent(id, "my edit\n")
        vm.saveFile()
        vm.saveAndClose()
        vm.openFromIntent(other)
        vm.saveAndOpenPending()
        awaitValue(false, "no write is going on") { vm.writeInFlight.value }
        assertTrue("nothing was written: ${lenders.saved}", lenders.saved.isEmpty())
        assertEquals("the copy is as it was", "# plan\n", textOfCopy(plan))
        assertEquals("and the edit is still open", "my edit\n", vm.text())
        assertTrue(vm.currentDocument.value!!.dirty)
        val direct = runBlocking { repository.saveFile(vm.currentDocument.value!!.uri!!, "x") }
        assertTrue("nor does a save that names it", direct.isFailure && lenders.saved.isEmpty())
    }

    @Test
    fun allowEditingDoesNotTurnTheCopyIntoAFile() {
        val vm = newVm()
        vm.openCopyOfPlan()
        val picked = Uri.parse("content://files/plan.md")
        lenders.lend(picked, "# plan\n")
        lenders.lasting += picked
        vm.allowEditing(picked)
        shadowOf(Looper.getMainLooper()).idle()
        awaitValue(false, "answered") { vm.writeInFlight.value }
        assertNotNull(vm.currentDocument.value?.savedCopy)
        assertEquals(FileLoadState.Success, vm.fileLoadState.value)
    }

    @Test
    fun saveACopyMakesAFileOfItsOwn() {
        val vm = newVm()
        vm.openCopyOfPlan()
        val target = Uri.parse("content://files/Copy%20of%20plan.md")
        lenders.lend(target, "")
        lenders.lasting += target
        vm.saveActiveDocumentAs(target)
        awaitValue(target, "the new file is open") { vm.currentDocument.value?.uri }
        assertNull("and is no saved copy any more", vm.currentDocument.value?.savedCopy)
        assertEquals("# plan\n", lenders.texts[target]?.toString(Charsets.UTF_8))
        assertNotNull("the row of the note keeps its copy", files.find(plan))
    }

    @Test
    fun unsavedTextIsKeptForTheCopyAndForTheOriginalApart() {
        val vm = newVm()
        vm.openCopyOfPlan()
        vm.updateContent(vm.currentDocument.value!!.id, "typed on the copy\n")
        vm.flushDraft()
        val address = vm.currentDocument.value!!.uri!!
        awaitValue("typed on the copy\n", "kept") { runBlocking { drafts.read(address)?.text } }
        assertNull("nothing is kept for the original", runBlocking { drafts.read(plan) })
        vm.discardAndClose()
        awaitValue(null, "closed") { vm.currentDocument.value }
        vm.receive(plan, "# plan\n", opens = 3)
        assertNull("the original asks nothing", vm.recoveryOffer.value)
    }

    /** Text typed on the original while it was lent cannot go back there; letting it go must not cost the row. */
    @Test
    fun droppingUnsavedTextOfTheOriginalKeepsTheRowThatOpensTheCopy() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        runBlocking { drafts.write(Draft(plan, "typed\n", "LF", "baseline", 1L)) }
        vm.closeFile()
        lenders.texts.clear()
        vm.discardOrphanDraft(plan)
        awaitValue(null, "the text is gone") { runBlocking { drafts.read(plan) } }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        assertEquals(true, vm.row(plan)?.opens)
        assertEquals("# plan\n", textOfCopy(plan))
    }

    @Test
    fun theCopyIsNotCheckedForChangesByOtherApps() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        awaitValue(true, "control: the original is watched") { plan in lenders.asked }
        vm.closeFile()
        lenders.texts.clear()
        lenders.asked.clear()
        vm.openRecent(plan)
        awaitValue(2, "the copy is open") { runBlocking { storage.documentsOpened.first() } }
        lenders.lend(plan, "changed by its own app\n")
        vm.stopChangeCheck()
        vm.resumeChangeCheck()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(30))
        assertEquals("nobody was asked", emptyList<Uri>(), lenders.asked)
        assertEquals("# plan\n", vm.text())
    }

    /** A row tapped beside a note with unsaved edits (two panes) waits for the answer, and may still open the copy. */
    @Test
    fun aRowTappedOverUnsavedEditsOpensItsCopyAfterTheAnswer() {
        val vm = newVm()
        vm.receive(plan, "# plan\n", opens = 1)
        vm.receive(other, "# other\n", opens = 2)
        vm.updateContent(vm.currentDocument.value!!.id, "my edit\n")
        vm.openRecent(plan) // the loan still runs
        awaitValue(plan, "it asks first") { vm.pendingOpenUri.value }
        lenders.texts.remove(plan) // and ends before the answer
        vm.discardAndOpenPending()
        awaitValue(plan, "the copy") { vm.currentDocument.value?.savedCopy?.original }

        vm.updateContent(vm.currentDocument.value!!.id, "my edit\n")
        lenders.texts.remove(other)
        vm.openRecent(other)
        awaitValue(other, "it waits as the note, not as its copy") { vm.pendingOpenUri.value }
        lenders.lend(other, "# other, newer\n")
        vm.discardAndOpenPending()
        awaitValue("# other, newer\n", "the file itself came first again") { vm.text() }
    }

    @Test
    fun theCopyOpensWhereTheNoteWasLeft() {
        val vm = newVm()
        vm.receive(plan, "# plan\n\nb\n\nc\n", opens = 1)
        vm.updatePreviewScroll(ScrollAnchor(2, -5))
        shadowOf(Looper.getMainLooper()).idle()
        vm.closeFile()
        lenders.texts.clear()
        vm.openRecent(plan)
        awaitValue(ScrollAnchor(2, -5), "the place") { vm.previewScroll.value }
        assertNotNull(vm.currentDocument.value?.savedCopy)

        vm.updatePreviewScroll(ScrollAnchor(1, 0))
        shadowOf(Looper.getMainLooper()).idle()
        vm.closeFile()
        lenders.lend(plan, "# plan\n\nb\n\nc\n")
        vm.openRecent(plan)
        awaitValue(plan, "the original again") { vm.currentDocument.value?.uri }
        assertEquals("and it opens where the copy was left", ScrollAnchor(1, 0), vm.previewScroll.value)
    }

    @Test
    fun anotherAppCannotNameACopy() {
        val vm = newVm()
        vm.openCopyOfPlan()
        val address = vm.currentDocument.value!!.uri!!
        vm.closeFile()
        vm.openFromIntent(address)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(vm.currentDocument.value)
        assertFalse(vm.fileLoadState.value is FileLoadState.Loading)
    }

    // ── A new start ─────────────────────────────────────────────────────────────────────────

    @Test
    fun afterANewStartTheOpenCopyIsStillAMarkedCopy() {
        newVm().openCopyOfPlan()
        val next = newVm()
        awaitValue("# plan\n", "open again") { next.text() }
        assertEquals(plan, next.currentDocument.value?.savedCopy?.original)
        assertTrue(next.transient.value)
    }

    @Test
    fun afterANewStartACopyThatIsGoneIsNotReported() {
        val vm = newVm()
        vm.openCopyOfPlan()
        vm.removeRecent(plan)
        awaitValue(emptySet<String>(), "gone with its row") { files.keys() }
        assertEquals("what is on screen stays", "# plan\n", vm.text())
        val next = newVm()
        awaitValue(null, "forgotten") { runBlocking { storage.lastFileUri.first() } }
        assertEquals(FileLoadState.Idle, next.fileLoadState.value)
        assertFalse(next.loadFailedWithNoDocument.value)
    }

    /** The app ended between the removal of the row and that of its copy, with the copy open. */
    @Test
    fun aRowRemovedJustBeforeTheEndDoesNotComeBack() {
        val copy = SavedCopy(plan, "plan.md", 1L)
        files.write(copy, "# plan\n".toByteArray())
        runBlocking { storage.saveLastFileUri(copy.address) }
        val vm = newVm()
        awaitValue(null, "forgotten") { runBlocking { storage.lastFileUri.first() } }
        awaitValue(emptySet<String>(), "the copy goes too") { files.keys() }
        assertNull(vm.currentDocument.value)
        assertTrue("no row came back", runBlocking { storage.recentFiles.first() }.isEmpty())
        assertFalse(vm.loadFailedWithNoDocument.value)
    }
}
