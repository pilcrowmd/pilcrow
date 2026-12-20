// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A152: a note's "opened" time is found in Recent by file, not by URI. */
@RunWith(RobolectricTestRunner::class)
class FilePanelLastOpenedTest {

    private val picked = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AWork%2Fa.md")
    private val inTree = Uri.parse(
        "content://com.android.externalstorage.documents/tree/primary%3AWork/document/primary%3AWork%2Fa.md",
    )
    private val other = Uri.parse("content://com.android.externalstorage.documents/document/primary%3AWork%2Fb.md")

    @Test
    fun aNoteUnderItsTreeUriFindsTheSameFileOpenedThroughThePicker() {
        val state = FilePanelState(recentRows = listOf(PanelRecentRow(picked, "a.md", "Work", 42L, true)))
        assertEquals(42L, state.lastOpenedOf(inTree))
        assertNull(state.lastOpenedOf(other))
    }
}
