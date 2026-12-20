// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.net.Uri
import androidx.compose.runtime.saveable.SaverScope
import com.pilcrowmd.viewmodel.PanelFolderPlace
import com.pilcrowmd.viewmodel.PanelFolderUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A143 T8: moving about inside a folder of the file panel. */
@RunWith(RobolectricTestRunner::class)
class PanelFolderNavTest {

    private val tree = Uri.parse("content://p/tree/notes")

    @Test
    fun upGoesOneLevelAndFromTheFolderItselfBackToTheList() {
        assertEquals(PanelFolderPlace(tree, listOf("a")), panelFolderUp(PanelFolderPlace(tree, listOf("a", "b"))))
        assertEquals(PanelFolderPlace(tree), panelFolderUp(PanelFolderPlace(tree, listOf("a"))))
        assertNull(panelFolderUp(PanelFolderPlace(tree)))
    }

    @Test
    fun thePlaceFollowsTheLevelShownOnceThereIsOne() {
        val asked = PanelFolderPlace(tree, listOf("a", "gone"))
        val shown = PanelFolderUi.Shown(listOf("Notes", "A"), listOf("a"), emptyList())
        assertEquals(PanelFolderPlace(tree, listOf("a")), panelFolderShownPlace(asked, shown))
        assertEquals(asked, panelFolderShownPlace(asked, PanelFolderUi.Loading))
        assertEquals(asked, panelFolderShownPlace(asked, PanelFolderUi.Unavailable))
    }

    @Test
    fun aPlaceClosesOnlyWhenTheKnownListNoLongerHasItsFolder() {
        val place = PanelFolderPlace(tree)
        assertTrue(panelFolderGone(place, emptyList(), foldersKnown = true))
        assertFalse("not yet known: a restored place stays", panelFolderGone(place, emptyList(), foldersKnown = false))
        assertFalse(panelFolderGone(place, listOf(tree), foldersKnown = true))
        assertFalse(panelFolderGone(null, emptyList(), foldersKnown = true))
    }

    @Test
    fun thePlaceSurvivesTheSavedState() {
        val place = PanelFolderPlace(tree, listOf("a", "a/b"))
        val saved = with(PanelFolderPlaceSaver) { SaverScope { true }.save(place) }!!
        assertEquals(place, PanelFolderPlaceSaver.restore(saved))
        // No place saves nothing, so the restored state is the initial one: the list.
        assertNull(with(PanelFolderPlaceSaver) { SaverScope { true }.save(null) })
    }

    @Test
    fun theOpenFolderIsTickedAgainWhenTheTickIsElsewhere() {
        val other = Uri.parse("content://p/tree/other")
        assertEquals(tree, panelFolderToTick(tree, other))
        assertEquals(tree, panelFolderToTick(tree, null))
        assertNull(panelFolderToTick(tree, tree))
        assertNull(panelFolderToTick(null, other))
    }

    @Test
    fun newFileHereStaysOpenOnlyForThePlaceItWasOpenedForAndNotDuringALoad() {
        val here = PanelFolderPlace(tree, listOf("sub"))
        assertEquals(here, newFileKept(here, PanelFolderPlace(tree, listOf("sub")), loading = false))
        assertNull("a level gone moves the panel up", newFileKept(here, PanelFolderPlace(tree), loading = false))
        assertNull("the folder removed", newFileKept(here, null, loading = false))
        assertNull("a document loading (M-115)", newFileKept(here, here, loading = true))
        assertNull(newFileKept(null, here, loading = false))
    }
}
