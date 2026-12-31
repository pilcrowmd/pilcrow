// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.wcagContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * S8-A194 (F-20): the selected pill in Settings (Reading font, Reading width). Its label reaches 4.5:1 on
 * the accent in every theme (it was 4.00:1 in Dark), and the longest labels keep clear of the pill's edge.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPillTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(colors: PilcrowColorScheme) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                MaterialTheme { SettingsScreen(appVersion = "1.0.0", showReadingWidth = true) }
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertSelectedLabelReadable(colors: PilcrowColorScheme) {
        show(colors)
        val label = composeRule.onNodeWithText("Classic", useUnmergedTree = true).fetchSemanticsNode()
        val ratio = wcagContrast(label.textLayout().layoutInput.style.color, colors.accent)
        assertTrue("the selected label is %.2f:1 on the accent, below 4.5:1".format(ratio), ratio >= 4.5)
    }

    @Test
    fun theSelectedLabelIsReadableInDark() = assertSelectedLabelReadable(DarkColorScheme)

    @Test
    fun theSelectedLabelIsReadableInAmoled() = assertSelectedLabelReadable(AmoledColorScheme)

    @Test
    fun theSelectedLabelIsReadableInLight() = assertSelectedLabelReadable(LightColorScheme)

    // Android 11 makes text at 200 % larger than Android 14 and later do.
    @Test
    @Config(sdk = [30], qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
    fun fontLabelsKeepClearOfTheEdgeOnASmallOlderPhoneAtTheLargestFont() = assertClearOfTheEdge(FONT_LABELS)

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
    fun fontLabelsKeepClearOfTheEdgeOnASmallPhoneAtTheLargestFont() = assertClearOfTheEdge(FONT_LABELS)

    // Reading width shows on a tablet only, so 600 dp is its narrowest window.
    @Test
    @Config(sdk = [30], qualifiers = "w600dp-h960dp-xhdpi", fontScale = 2f)
    fun widthLabelsKeepClearOfTheEdgeOnASmallOlderTabletAtTheLargestFont() = assertClearOfTheEdge(WIDTH_LABELS)

    @Test
    @Config(qualifiers = "w600dp-h960dp-xhdpi", fontScale = 2f)
    fun widthLabelsKeepClearOfTheEdgeOnASmallTabletAtTheLargestFont() = assertClearOfTheEdge(WIDTH_LABELS)

    /** Each label, in every language: one line, and [EDGE_DP] or more from both sides of its pill. */
    private fun assertClearOfTheEdge(labels: List<Int>) {
        var words by mutableStateOf<Context>(composeRule.activity)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalMDColors provides DarkColorScheme,
                LocalContext provides words,
                LocalConfiguration provides words.resources.configuration,
            ) {
                MaterialTheme { SettingsScreen(appVersion = "1.0.0", showReadingWidth = true) }
            }
        }
        val density = composeRule.activity.resources.displayMetrics.density
        val faults = mutableListOf<String>()
        for (language in LANGUAGES) {
            val configuration = Configuration(composeRule.activity.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(language))
            words = composeRule.activity.createConfigurationContext(configuration)
            composeRule.waitForIdle()
            for (labelRes in labels) {
                val label = words.getString(labelRes)
                val text = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().textLayout()
                val pill = composeRule.onNodeWithText(label).fetchSemanticsNode()
                val gap = (pill.size.width - text.multiParagraph.maxIntrinsicWidth) / 2 / density
                if (text.lineCount > 1) faults += "$language: $label breaks over lines"
                if (gap < EDGE_DP) faults += "$language: $label is %.1f dp from the pill's edge".format(gap)
            }
        }
        assertEquals(emptyList<String>(), faults)
    }

    private fun SemanticsNode.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private companion object {
        const val EDGE_DP = 8f
        val LANGUAGES = listOf("en", "de", "es", "fr", "hi", "it", "pl", "uk", "zh-CN")
        val FONT_LABELS = listOf(
            R.string.render_font_set_classic,
            R.string.render_font_set_book,
            R.string.render_font_set_modern,
            R.string.render_font_set_roboto,
        )
        val WIDTH_LABELS = listOf(
            R.string.settings_reading_width_narrow,
            R.string.settings_reading_width_medium,
            R.string.settings_reading_width_wide,
        )
    }
}
