// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import com.pilcrowmd.domain.folders.NoteHit
import com.pilcrowmd.domain.folders.NoteMark
import com.pilcrowmd.domain.folders.NoteMarks

/**
 * One search result: the note's [row] (depth 0, with its mark), the names of the folders from the
 * ticked one down to the note's own ([folders], empty at the top), and the part of the name that
 * holds the whole query ([match], null when only the words matched).
 */
data class SearchHitUi(val row: FileRowUi.Note, val folders: List<String>, val match: IntRange?)

/** The notes of the ticked folder found for [query], best first. */
data class SearchResultsUi(val query: String, val hits: List<SearchHitUi>)

/** [hits] as rows, each with its New or Updated mark from [marks] as of [now]. */
internal fun searchHitRows(hits: List<NoteHit>, marks: Map<String, NoteMark>, now: Long): List<SearchHitUi> =
    hits.map { hit ->
        val mark = marks[hit.note.documentId]
        val ago = mark?.let { NoteMarks.ago(it.since, now) }
        SearchHitUi(FileRowUi.Note(hit.note.documentId, hit.note.name, 0, mark?.mark, ago), hit.folders, hit.match)
    }
