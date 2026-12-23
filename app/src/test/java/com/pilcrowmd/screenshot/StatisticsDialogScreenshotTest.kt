// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.screenshot

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.ui.components.StatisticsDialog
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens for the Statistics dialog (issue #51): a Markdown document, a plain one (no Headings row),
 * the "Counting…" state, the Light theme, and the dialog at OS font size 2.0 on a small phone, where
 * the rows must still fit and the Close button stay reachable. A record of the look, not the guard:
 * the content is in `StatisticsDialogTest`. A re-record must be looked at (M-56).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = S24_PLUS, fontScale = 1.0f)
class StatisticsDialogScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // Same tolerance as the other dialog goldens.
    private val roborazziOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.05f),
    )

    private val markdown = DocumentStats(
        words = 723,
        characters = 3931,
        charactersWithoutSpaces = 3224,
        paragraphs = 28,
        lines = 64,
        headings = 7,
        readingWords = 723,
    )

    @Test
    fun markdownDark() = capture("statistics_markdown_dark", markdown)

    @Test
    fun plainDark() = capture("statistics_plain_dark", markdown.copy(headings = null))

    @Test
    fun countingDark() = capture("statistics_counting_dark", null)

    @Test
    fun markdownLight() = capture("statistics_markdown_light", markdown, LightColorScheme)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2.0f)
    fun markdownLargeFontSmallPhone() = capture("statistics_markdown_large_font_small_phone", markdown)

    /**
     * The longest words: German, the 821 KB file's numbers and a reading time in hours. On the emulator
     * the value took the width and "Lesezeit" broke inside the word; now the value goes under it.
     */
    @Test
    @Config(qualifiers = "de-$SMALL_PHONE", fontScale = 2.0f)
    fun largeFileGermanLargeFontSmallPhone() = capture(
        "statistics_large_file_de_large_font_small_phone",
        DocumentStats(130_883, 816_383, 690_577, 2_950, 8_069, 634, readingWords = 130_883),
    )

    private fun capture(name: String, stats: DocumentStats?, scheme: PilcrowColorScheme = DarkColorScheme) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides scheme) {
                StatisticsDialog(stats = stats, onDismiss = {})
            }
        }
        drainMainLooper()
        composeRule.onNode(isDialog()).captureRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions = roborazziOptions,
        )
    }

    private fun drainMainLooper() {
        val mainLooper = shadowOf(Looper.getMainLooper())
        var guard = 0
        do {
            composeRule.waitForIdle()
            mainLooper.idle()
            check(guard++ < MAX_DRAIN_PASSES) { "Main looper never went idle before capture" }
        } while (!mainLooper.isIdle)
    }

    private companion object {
        const val MAX_DRAIN_PASSES = 50
    }
}

/** The S24+ in portrait: `adb shell wm size` 1080x2340, `wm density` 450. */
private const val S24_PLUS = "w384dp-h832dp-night-450dpi"

/** A small phone, where the dialog at font scale 2.0 is tallest against its screen. */
private const val SMALL_PHONE = "w360dp-h640dp-xhdpi"
