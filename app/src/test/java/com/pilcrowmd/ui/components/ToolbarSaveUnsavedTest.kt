// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * GitHub #12 (a): while the document has unsaved edits, the toolbar's Save icon is drawn in the
 * theme's accent and TalkBack says "Save, unsaved changes". Clean, and while saving, it is as before.
 *
 * The colour is measured on the Save button's own pixels: how many are exactly the colour the glyph
 * should have (blended over the bar at the disabled alpha when the button is greyed out). Each case
 * counts two colours, the one it must use and the one it must not, at the SAME alpha, so a greyed-out
 * button cannot hide a wrong tint: the clean case uses an enabled Save (a blank new document, which has
 * something to save but no unsaved edits), and the saving case compares both colours at half alpha.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-night-xxhdpi")
class ToolbarSaveUnsavedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var unsaved by mutableStateOf(false)
    private var saveEnabled by mutableStateOf(true)
    private var saving by mutableStateOf(false)
    private var shown = false

    /** Sets the content once per test; later calls only change the state on the same composition. */
    private fun show(
        scheme: PilcrowColorScheme,
        unsaved: Boolean,
        saveEnabled: Boolean = true,
        saving: Boolean = false,
    ) {
        this.unsaved = unsaved
        this.saveEnabled = saveEnabled
        this.saving = saving
        if (!shown) {
            shown = true
            composeRule.setContent {
                CompositionLocalProvider(LocalMDColors provides scheme) {
                    PilcrowToolbar(
                        currentMode = ViewMode.EDITOR,
                        saveEnabled = this.saveEnabled,
                        unsaved = this.unsaved,
                        isSaving = this.saving,
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** Pixels inside the node labelled [label] that are [color], give or take anti-aliasing noise. */
    private fun pixelsOf(label: String, color: Color): Int {
        val bounds = composeRule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
        val content = composeRule.activity.findViewById<View>(android.R.id.content)
        val image = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        content.draw(Canvas(image))
        val target = color.toArgb()
        var n = 0
        for (y in bounds.top.toInt() until bounds.bottom.toInt().coerceAtMost(image.height)) {
            for (x in bounds.left.toInt() until bounds.right.toInt().coerceAtMost(image.width)) {
                if (distance(image.getPixel(x, y), target) <= TOLERANCE) n++
            }
        }
        return n
    }

    private fun distance(a: Int, b: Int): Int = maxOf(
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)),
        abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)),
        abs((a and 0xFF) - (b and 0xFF)),
    )

    /** [color] as a greyed-out glyph shows it on the bar. */
    private fun PilcrowColorScheme.greyed(color: Color): Color =
        color.copy(alpha = DISABLED_ACTION_ALPHA).compositeOver(primaryBackground)

    private fun assertDrawnIn(label: String, must: Color, mustNot: Color) {
        val wrong = pixelsOf(label, mustNot)
        val right = pixelsOf(label, must)
        assertEquals("$label must not be drawn in the other colour ($right px in its own)", 0, wrong)
        assertTrue("$label must be drawn in its colour: $right px", right >= MIN_ICON_PIXELS)
    }

    private fun assertAccentOnlyWhenUnsaved(scheme: PilcrowColorScheme) {
        // A blank new document: Save is on (there is no file yet) but there are no unsaved edits.
        show(scheme, unsaved = false)
        assertDrawnIn(SAVE, must = scheme.primaryText, mustNot = scheme.accent)

        show(scheme, unsaved = true)
        assertDrawnIn(SAVE_UNSAVED, must = scheme.accent, mustNot = scheme.primaryText)

        // A clean opened file: greyed out, as before.
        show(scheme, unsaved = false, saveEnabled = false)
        assertDrawnIn(SAVE, must = scheme.greyed(scheme.primaryText), mustNot = scheme.greyed(scheme.accent))
    }

    @Test
    fun darkThemeSaveTurnsAccentWithUnsavedEdits() = assertAccentOnlyWhenUnsaved(DarkColorScheme)

    @Test
    fun amoledThemeSaveTurnsAccentWithUnsavedEdits() = assertAccentOnlyWhenUnsaved(AmoledColorScheme)

    @Test
    fun lightThemeSaveTurnsAccentWithUnsavedEdits() = assertAccentOnlyWhenUnsaved(LightColorScheme)

    @Test
    fun cleanSaveKeepsItsOldLabel() {
        show(DarkColorScheme, unsaved = false)
        composeRule.onNodeWithContentDescription(SAVE).assertExists()
        composeRule.onNodeWithContentDescription(SAVE_UNSAVED).assertDoesNotExist()
    }

    @Test
    fun savingLooksAsBeforeEvenWithUnsavedEdits() {
        val scheme = DarkColorScheme
        show(scheme, unsaved = true, saving = true)
        assertDrawnIn(SAVING, must = scheme.greyed(scheme.secondaryText), mustNot = scheme.greyed(scheme.accent))
        composeRule.onNodeWithContentDescription(SAVE_UNSAVED).assertDoesNotExist()
    }

    private companion object {
        const val SAVE = "Save"
        const val SAVE_UNSAVED = "Save, unsaved changes"
        const val SAVING = "Saving"
        const val TOLERANCE = 6
        const val MIN_ICON_PIXELS = 20
    }
}
