// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import android.net.Uri
import com.pilcrowmd.domain.folders.FolderEntry
import com.pilcrowmd.domain.folders.Mark
import com.pilcrowmd.domain.folders.NoteEntry
import com.pilcrowmd.domain.folders.NoteMark
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A143 T8: the level of an added folder the file panel shows. */
@RunWith(RobolectricTestRunner::class)
class PanelFolderTest {

    private val tree = Uri.parse("content://p/tree/notes")
    private val other = Uri.parse("content://p/tree/other")
    private fun uriOf(id: String) = Uri.parse("content://p/doc/$id")

    private val deep = FolderEntry("work/deep", "Deep", emptyList(), listOf(NoteEntry("d.md", "d.md", 5L, 1L)))
    private val work = FolderEntry(
        "work",
        "Work",
        listOf(deep),
        listOf(NoteEntry("w.md", "w.md", 4L, 1L), NoteEntry("w.md", "w.md", 4L, 1L)),
    )
    private val root = FolderEntry(
        "root",
        "Notes",
        listOf(work),
        listOf(NoteEntry("a.md", "a.md", 1L, 1L), NoteEntry("b.md", "b.md", null, 1L)),
    )
    private val listing = ListingUi.Loaded(
        root = root,
        expanded = emptySet(),
        marks = mapOf("b.md" to NoteMark(Mark.UPDATED, 0L), "d.md" to NoteMark(Mark.NEW, 0L)),
        counts = mapOf("root" to 2, "work" to 1, "work/deep" to 1),
    )

    private fun ui(path: List<String> = emptyList(), ticked: Uri? = tree, of: ListingUi = listing) =
        panelFolderUi(PanelFolderPlace(tree, path), ticked, of, ::uriOf)

    @Test
    fun theFolderItselfShowsSubfoldersFirstThenNotesWithTheirDotsAndDates() {
        val expected = PanelFolderUi.Shown(
            names = listOf("Notes"),
            path = emptyList(),
            rows = listOf(
                // Work's count is the listing's own (FolderEntry.noteCount): w.md twice and d.md.
                PanelFolderRow.Folder("work", "Work", noteCount = 3, marked = true),
                PanelFolderRow.Note("a.md", "a.md", uriOf("a.md"), 1L, marked = false),
                PanelFolderRow.Note("b.md", "b.md", uriOf("b.md"), null, marked = true),
            ),
            folderId = "root",
        )
        assertEquals(expected, ui())
    }

    @Test
    fun aSubfolderShowsItsOwnLevelAndThePathToIt() {
        val shown = ui(listOf("work")) as PanelFolderUi.Shown
        assertEquals(listOf("Notes", "Work"), shown.names)
        assertEquals(listOf("work"), shown.path)
        assertEquals("S8-A143 T9: New file here makes its note at this level", "work", shown.folderId)
        // w.md is listed twice by the provider and shown once.
        assertEquals(listOf("work/deep", "w.md"), shown.rows.map { it.documentId })
    }

    @Test
    fun aSubfolderThatHasGoneEndsThePathAtTheDeepestLevelLeft() {
        val shown = ui(listOf("work", "gone", "work/deep")) as PanelFolderUi.Shown
        assertEquals(listOf("work"), shown.path)
        assertEquals(listOf("Notes", "Work"), shown.names)
    }

    @Test
    fun loadingUntilTheListingIsOfThisFolder() {
        assertEquals(PanelFolderUi.Loading, ui(ticked = other))
        assertEquals(PanelFolderUi.Loading, ui(ticked = null))
        assertEquals(PanelFolderUi.Loading, ui(of = ListingUi.Loading))
    }

    @Test
    fun aFolderThatCannotBeReadIsUnavailable() {
        assertEquals(PanelFolderUi.Unavailable, ui(of = ListingUi.Unavailable))
    }
}
