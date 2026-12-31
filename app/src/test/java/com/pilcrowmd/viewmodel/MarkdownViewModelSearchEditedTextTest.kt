// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.di.AppInfo
import com.pilcrowmd.domain.model.SearchMatch
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.cancelAndWait
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * S8-A179: search matches are positions in the text they were found in. After an edit in Edit mode
 * Next and Previous must select the query's letters in the text as it is now, with the count of the
 * text as it is now, and the reader must not mark the old positions either. Every assertion reads the
 * letters at the published match out of the document's own text.
 *
 * Fixture and [awaitValue] barrier mirror [MarkdownViewModelSearchResetTest].
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownViewModelSearchEditedTextTest {

    // Every ViewModel is registered here so teardown cancels its `viewModelScope`.
    private val vmStore = ViewModelStore()
    private var vmSeq = 0

    private fun track(vm: MarkdownViewModel): MarkdownViewModel {
        vmStore.put("vm-${vmSeq++}", vm)
        return vm
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var storage: StorageManager
    private lateinit var storageScope: CoroutineScope

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(scope = storageScope) {
            tempFolder.newFile("search_edited_test.preferences_pb")
        }
        storage = LocalStorageManager(context, dataStore)
    }

    @After
    fun tearDown() {
        vmStore.clear()
        storageScope.cancelAndWait()
    }

    private class FakeRepo(private val content: String) : FileRepository {
        override suspend fun readFile(uri: Uri) = Result.success(FileText(content, isUtf8 = true))
        override suspend fun saveFile(uri: Uri, content: String): Result<Unit> = Result.success(Unit)
        override suspend fun recoverPendingSaves() = Result.success(0)
        override suspend fun takePersistableUriPermission(uri: Uri): Result<Unit> = Result.success(Unit)
        override suspend fun displayName(uri: Uri): String = uri.lastPathSegment ?: "doc.md"
        override fun hasPersistedPermission(uri: Uri): Boolean = true
        override fun hasPersistedWritePermission(uri: Uri): Boolean = true
        override suspend fun strandedSlots() = Result.success(emptyList<com.pilcrowmd.repository.StrandedSlot>())
        override suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri) = Result.success(Unit)
        override suspend fun discardSlot(key: String) = Result.success(Unit)
    }

    private val uri = Uri.parse("content://test/foo.md")

    private fun <T> awaitValue(expected: T, message: String, actual: () -> T) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (actual() == expected) return
            Thread.sleep(10L)
        }
        assertEquals(message, expected, actual())
    }

    /** [ORIGINAL] open in Edit mode, "foo" searched: three matches, the first one current. */
    private fun vmSearchingInEditor(): MarkdownViewModel {
        val parseHeadings = ParseMarkdownHeadingsUseCase()
        val vm = track(
            MarkdownViewModel(
                repository = FakeRepo(ORIGINAL),
                storage = storage,
                parseHeadingsUseCase = parseHeadings,
                searchUseCase = SearchMarkdownUseCase(parseHeadings),
                pdfExporter = mockk(relaxed = true),
                appInfo = object : AppInfo {
                    override val versionName = "test"
                },
            ),
        )
        vm.loadFile(uri)
        awaitValue(uri, "document loaded") { vm.currentDocument.value?.uri }
        vm.setMode(ViewMode.EDITOR)
        awaitValue(ViewMode.EDITOR, "Edit mode") { vm.mode.value }
        vm.setSearchVisible(true)
        awaitValue(true, "search bar open") { vm.searchVisible.value }
        vm.updateSearchQuery("foo")
        awaitValue(3, "three matches in the original") { vm.searchMatches.value.size }
        assertEquals(listOf(0, 9, 18), vm.searchMatches.value.map { it.startIndex })
        return vm
    }

    /** The user typed: the text is [text] and the caret is at [caret]. */
    private fun MarkdownViewModel.type(text: String, caret: Int) {
        val id = currentDocument.value!!.id
        updateContent(id, text)
        awaitValue(text, "the edit is in the document") { currentDocument.value?.content }
        updateEditorCursor(id, caret)
    }

    private fun MarkdownViewModel.currentMatch(): SearchMatch? = searchMatches.value.getOrNull(currentMatchIndex.value)

    /** The letters of the document's text at the current match: what the editor would select. */
    private fun MarkdownViewModel.selectedLetters(): String? {
        val match = currentMatch() ?: return null
        val text = currentDocument.value!!.content
        val start = getCurrentMatchOffset()
        return text.substring(start.coerceAtMost(text.length), (start + match.content.length).coerceAtMost(text.length))
    }

    @Test
    fun nextAfterTypingSelectsTheQuerysLettersWhereTheyAreNow() {
        val vm = vmSearchingInEditor()
        val edited = ORIGINAL.replace("foo two", "XXXXfoo two")
        vm.type(edited, caret = edited.indexOf("foo two"))

        vm.nextMatch()

        awaitValue(edited.indexOf("foo two"), "Next goes to the match after the caret") {
            vm.currentMatch()?.startIndex
        }
        assertEquals("foo", vm.selectedLetters())
        assertEquals(3, vm.searchMatches.value.size)
        assertEquals(1, vm.currentMatchIndex.value)
    }

    @Test
    fun previousAfterTypingSelectsTheMatchBeforeTheCaret() {
        val vm = vmSearchingInEditor()
        val edited = "intro\n\n$ORIGINAL"
        vm.type(edited, caret = edited.indexOf("foo three"))

        vm.previousMatch()

        awaitValue(edited.indexOf("foo two"), "Previous goes to the match before the caret") {
            vm.currentMatch()?.startIndex
        }
        assertEquals("foo", vm.selectedLetters())
    }

    @Test
    fun theCountIsRightAfterAMatchWasDeleted() {
        val vm = vmSearchingInEditor()
        val edited = ORIGINAL.replace("foo two\n\n", "")
        vm.type(edited, caret = edited.indexOf("foo three"))

        vm.nextMatch()

        awaitValue(2, "two matches are left") { vm.searchMatches.value.size }
        assertEquals("foo", vm.selectedLetters())
        assertEquals(edited.indexOf("foo three"), vm.currentMatch()?.startIndex)
    }

    @Test
    fun nextPastTheLastMatchWrapsToTheFirst() {
        val vm = vmSearchingInEditor()
        val edited = "$ORIGINAL\nend"
        vm.type(edited, caret = edited.length)

        vm.nextMatch()

        awaitValue(4, "the edit moved") { vm.searchMatches.value.size + vm.matchStep.value }
        assertEquals(0, vm.currentMatch()?.startIndex)
        assertEquals("foo", vm.selectedLetters())
    }

    @Test
    fun aMatchThatKeepsItsNumberAtNewLettersIsStillAnnouncedAsAStep() {
        val vm = vmSearchingInEditor()
        vm.nextMatch()
        awaitValue(1, "on the second match") { vm.currentMatchIndex.value }
        val edited = ORIGINAL.replace("foo two", "XXXXfoo two")
        vm.type(edited, caret = edited.indexOf("XXXX"))

        vm.nextMatch()

        // Still match 2 of 3, at other letters: the index alone would not tell the editor to select again.
        awaitValue(1, "Next told the editor to select") { vm.matchStep.value }
        assertEquals(1, vm.currentMatchIndex.value)
        assertEquals("foo", vm.selectedLetters())
    }

    @Test
    fun typingDoesNotSearchOnEveryKey() {
        val vm = vmSearchingInEditor()
        val before = vm.searchMatches.value

        var text = ORIGINAL
        repeat(5) {
            text = "x$text"
            vm.type(text, caret = it + 1)
        }
        Thread.sleep(SETTLE_MS) // longer than the query's own pause
        shadowOf(Looper.getMainLooper()).idle()

        assertSame("no scan ran for the edits", before, vm.searchMatches.value)
    }

    @Test
    fun readModeAfterAnEditIsSearchedAgain() {
        val vm = vmSearchingInEditor()
        val edited = ORIGINAL.replace("foo one\n\n", "")
        vm.type(edited, caret = 0)

        vm.setMode(ViewMode.READER)

        awaitValue(ViewMode.READER, "Read mode") { vm.mode.value }
        awaitValue(2, "the reader's matches are the edited text's") { vm.searchMatches.value.size }
        assertEquals(listOf(0, 9), vm.searchMatches.value.map { it.startIndex })
    }

    @Test
    fun nextInUneditedTextStepsAsBefore() {
        val vm = vmSearchingInEditor()
        val before = vm.searchMatches.value

        vm.nextMatch()
        awaitValue(1, "second match") { vm.currentMatchIndex.value }
        vm.previousMatch()
        awaitValue(0, "first match") { vm.currentMatchIndex.value }
        vm.previousMatch()
        awaitValue(2, "wraps to the last") { vm.currentMatchIndex.value }

        assertSame("no new scan", before, vm.searchMatches.value)
        assertEquals(0, vm.matchStep.value)
    }

    private companion object {
        const val ORIGINAL = "foo one\n\nfoo two\n\nfoo three\n"
        const val SETTLE_MS = 600L
    }
}
