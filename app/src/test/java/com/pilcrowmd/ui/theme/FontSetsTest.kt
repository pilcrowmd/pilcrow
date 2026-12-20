// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.theme

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** GitHub #39: Roboto is the fourth reading font, picked by its persisted id "roboto". */
@RunWith(RobolectricTestRunner::class)
class FontSetsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun lineupIsClassicBookModernRoboto() {
        assertEquals(listOf("source", "book", "modern", "roboto"), FontSets.ALL.map { it.id })
        assertEquals("source", FontSets.DEFAULT.id)
    }

    @Test
    fun pickingRobotoGivesTheBundledRobotoFiles() {
        val picked = FontSets.byId("roboto")
        assertEquals("roboto", picked.id)
        assertEquals("roboto_regular", resources.getResourceEntryName(picked.readingRegular))
        assertEquals("roboto_bold", resources.getResourceEntryName(picked.readingBold))
        assertEquals("jetbrains_mono_regular", resources.getResourceEntryName(picked.monoRegular))
        assertEquals("jetbrains_mono_bold", resources.getResourceEntryName(picked.monoBold))
        assertEquals("Roboto", resources.getString(picked.displayNameRes))
    }
}
