// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S8-A143 T9: the file name New file here makes from what was typed. */
class NewNoteNameTest {

    @Test
    fun `md is added unless the name already ends in a Markdown extension`() {
        assertEquals("trip.md", NewNoteName.fileName("trip"))
        assertEquals("trip.md", NewNoteName.fileName("  trip  "))
        assertEquals("Trip.MD", NewNoteName.fileName("Trip.MD"))
        assertEquals("notes.markdown", NewNoteName.fileName("notes.markdown"))
        assertEquals("v1.2.md", NewNoteName.fileName("v1.2"))
        assertEquals("plan.txt.md", NewNoteName.fileName("plan.txt"))
    }

    @Test
    fun `no name for blank, a path or a hidden name`() {
        assertNull(NewNoteName.fileName(""))
        assertNull(NewNoteName.fileName("   "))
        assertNull(NewNoteName.fileName("a/b"))
        assertNull(NewNoteName.fileName(".hidden"))
        assertNull(NewNoteName.fileName(".md"))
    }
}
