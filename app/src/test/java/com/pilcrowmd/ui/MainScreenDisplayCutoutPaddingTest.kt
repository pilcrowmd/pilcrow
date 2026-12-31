// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui

import android.view.ViewGroup
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.BuildConfig
import com.pilcrowmd.PilcrowApplication
import com.pilcrowmd.di.AppContainer
import com.pilcrowmd.di.DefaultAppContainer
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.testing.MainActivityRule
import com.pilcrowmd.testing.cancelAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * **NEW-37b**, the `MainScreen` column's share (`DisplayCutoutPaddingTest` covers the standalone
 * screens). The column is the only padding the home screen has, so it is measured through the file
 * panel's "PilcrowMD" title, whose left edge is a fixed 20 dp (20 px at the test's mdpi) with no
 * cutout. (S8-A148 T13: the panel replaced the welcome screen on the live path; a build with
 * -Ppilcrow.filePanel=false still shows Welcome, measured through its "Open file" button.)
 *
 * Same fixture rules as `DisplayCutoutPaddingTest`: a LEFT cutout of 136 px and no system-bar
 * insets, dispatched to the Compose host view, with the BEFORE measurement as the control. The
 * real `MainActivity` is launched with a temp-file storage, as `SystemBarContrastTest` does.
 */
@RunWith(RobolectricTestRunner::class)
class MainScreenDisplayCutoutPaddingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createEmptyComposeRule()

    // Outside the Compose rule, so that it cleans up last.
    @get:Rule(order = -2)
    val mainActivity = MainActivityRule()

    private lateinit var storageScope: CoroutineScope

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<PilcrowApplication>()
        storageScope = CoroutineScope(Dispatchers.IO + Job())
        val storage: StorageManager = LocalStorageManager(
            app,
            PreferenceDataStoreFactory.create(scope = storageScope) {
                tempFolder.newFile("new37b_test.preferences_pb")
            },
        )
        val real = DefaultAppContainer(app)
        app.container = object : AppContainer by real {
            override val storageManager: StorageManager = storage
        }
    }

    @After
    fun tearDown() = storageScope.cancelAndWait()

    @Test
    fun theMainScreenColumnKeepsTheHomeScreenOutOfTheCutout() {
        val activity = mainActivity.build().setup().get()
        composeRule.waitForIdle()
        val before = leftEdgeOfHomeAnchor()
        assertTrue("control: with no cutout the title starts inside the band, at ${before}px", before < CUTOUT_PX)

        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT_PX, 0, 0, 0))
            .build()
        val host = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        composeRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(host, insets) }
        composeRule.waitForIdle()

        val after = leftEdgeOfHomeAnchor()
        assertTrue(
            "the home screen content must start at or beyond the ${CUTOUT_PX}px cutout band, but starts at ${after}px",
            after >= CUTOUT_PX,
        )
    }

    private fun leftEdgeOfHomeAnchor(): Float {
        val anchor = if (BuildConfig.FILE_PANEL) hasText("PilcrowMD") and isHeading() else hasText("Open file")
        return composeRule.onNode(anchor).fetchSemanticsNode().positionInRoot.x
    }

    private companion object {
        const val CUTOUT_PX = 136
    }
}
