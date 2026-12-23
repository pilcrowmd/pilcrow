// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.ContextWrapper
import android.content.res.AssetManager
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S8-A165 (F-05): a licence's page survives the activity saving its state (rotation, or the app
 * sent to the background and reclaimed). Before the fix the save threw, because the open licence
 * could not be put in a Bundle. The restore is checked on the page itself, so a save that silently
 * dropped the licence (back on the list) would fail too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class LicensesStateRestoreTest {

    /** A licence's row: a button, unlike the Close arrow without a content description. */
    private val licenseRow = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and
        SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun anOpenLicenseIsKeptAcrossASaveAndRestore() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                LicensesScreen(onClose = {})
            }
        }
        composeRule.onAllNodes(licenseRow).onFirst()
            .performClick()
        composeRule.onNodeWithContentDescription("Back").assertExists() // precondition: the detail page

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithContentDescription("Back").assertExists()
    }

    /** S8-A168 (F-23): the list is read from the assets once, not again whenever the screen is drawn anew. */
    @Test
    fun theLicenceListIsReadOnce() {
        var reads = 0
        val counting = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getAssets(): AssetManager = super.getAssets().also { reads++ }
        }
        var padding by mutableStateOf(0.dp)
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                LicensesListView(Modifier.padding(padding), counting, onSelectLicense = {}, onClose = {})
            }
        }
        composeRule.waitForIdle()
        val first = reads
        assertTrue("the list was read", first > 0)

        padding = 1.dp // a new modifier: the list is composed again
        Snapshot.sendApplyNotifications()
        composeRule.waitForIdle()

        assertEquals(first, reads)
    }
}
