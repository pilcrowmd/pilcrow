// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A194 (F-23): the arrows that leave the licence list and a licence's page are buttons of at least
 * 48 x 48 dp around the 24 dp icon, and the icon's centre stays 28 dp from the right edge.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-mdpi")
class LicensesTouchTargetTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var taps = 0

    private fun assertArrow(description: String, centreY: Float) {
        composeRule.waitForIdle()
        val arrow = composeRule.onNodeWithContentDescription(description)
        val bounds = arrow.getUnclippedBoundsInRoot()
        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals("centre from the right", 28f, (root.right - (bounds.left + bounds.right) / 2).value, 0.6f)
        assertEquals("centre from the top", centreY, ((bounds.top + bounds.bottom) / 2).value, 0.6f)
        arrow.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        // Each edge of the (round) button answers, so nothing clips it or lies over it.
        arrow.performTouchInput { click(centerLeft + Offset(2f, 0f)) }
        arrow.performTouchInput { click(centerRight - Offset(2f, 0f)) }
        arrow.performTouchInput { click(topCenter + Offset(0f, 2f)) }
        arrow.performTouchInput { click(bottomCenter - Offset(0f, 2f)) }
        composeRule.waitForIdle()
        assertEquals("taps at the four edges", 4, taps)
    }

    @Test
    fun theListsArrowIsLargeEnoughAndStaysWhereItWas() {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                LicensesListView(context = composeRule.activity, onSelectLicense = {}, onClose = { taps++ })
            }
        }
        assertArrow("Close", LIST_CENTRE_Y)
    }

    @Test
    fun aLicencePagesArrowIsLargeEnoughAndStaysWhereItWas() {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                LicenseDetailView(License(name = "Roboto", license = "OFL-1.1"), onBack = { taps++ })
            }
        }
        assertArrow("Back", PAGE_CENTRE_Y)
    }

    private companion object {
        // Measured on both screens before the change, when the button was the 24 dp icon itself.
        const val LIST_CENTRE_Y = 24f
        const val PAGE_CENTRE_Y = 29f
    }
}
