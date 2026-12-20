// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

/** S8-A143 T9: the file name of a new note, from the name the user typed in New file here. */
object NewNoteName {

    /** Added to a name typed without a note extension; a file extension, not words to translate. */
    const val EXTENSION = ".md"

    /**
     * [typed] trimmed, with `.md` added unless it already ends in `.md` or `.markdown` (any
     * capitalisation). Null when it cannot name a note: empty, with a slash (a path, not a name), or
     * starting with a dot (hidden, so the list would never show it, L3).
     */
    fun fileName(typed: String): String? {
        val name = typed.trim()
        if (name.isEmpty() || '/' in name || NoteListing.isHidden(name)) return null
        return if (NoteListing.isNote(name)) name else name + EXTENSION
    }
}
