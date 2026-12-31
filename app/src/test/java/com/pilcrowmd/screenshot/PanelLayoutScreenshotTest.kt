// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.screenshot

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.pilcrowmd.domain.model.ReadingWidth
import com.pilcrowmd.rendering.NullMermaidRenderer
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.testing.readerModelFor
import com.pilcrowmd.ui.components.FilePanel
import com.pilcrowmd.ui.components.FilePanelState
import com.pilcrowmd.ui.components.FilePanelTab
import com.pilcrowmd.ui.components.MarkdownPreview
import com.pilcrowmd.ui.components.PilcrowToolbar
import com.pilcrowmd.ui.screen.PanelScaffold
import com.pilcrowmd.ui.screen.readerTextWidthDpFor
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A144 T10: golden images of the tablet two-pane screen, through the same [PanelScaffold] that
 * `MainScreen` uses: the file panel at the left (360 dp), a 1 dp divider, and the reader taking the
 * rest with its text kept to a column (S8-A159: Reading width Medium, 680 dp of text; the pane is the
 * column wherever it is narrower). A phone in landscape stays one pane: the reader alone, full width.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelLayoutScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val roborazziOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
    )

    private val document = """
        # Notes from the harbour

        The morning ferry left at seven, and by the time the light came over the water most of the passengers had
        gone below for coffee. I stayed on deck with a notebook and wrote down everything that moved.

        Gulls followed the wake for an hour. Nobody fed them, yet they stayed, as if the boat were a slow kind of
        weather they had agreed to live in. A man with a red scarf read the same page of his book three times.

        - Check the tide table before booking the return
        - Ask about the cargo boat on Thursdays
        - Buy salt, string and a better pencil

        By nine the island was a grey line, then a green one, and finally a place with roofs and smoke and people
        waving at nothing in particular.
    """.trimIndent()

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun goldenTabletLandscapeTwoPaneDark() = capture(DarkColorScheme, "tablet_landscape_two_pane_dark")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun goldenTabletLandscapeTwoPaneLight() = capture(LightColorScheme, "tablet_landscape_two_pane_light")

    /** S8-A214: a tablet sideways, a document open, the Files button hiding the panel. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun goldenTabletLandscapePanelHiddenDark() = capture(DarkColorScheme, "tablet_landscape_panel_hidden_dark", false)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun goldenTabletLandscapePanelHiddenLight() =
        capture(LightColorScheme, "tablet_landscape_panel_hidden_light", false)

    /** An S24+ turned sideways: smallest width 384, so one pane and no panel. */
    @Test
    @Config(qualifiers = "w832dp-h384dp-land-night-xxhdpi")
    fun goldenPhoneLandscapeOnePane() = capture(DarkColorScheme, "phone_landscape_one_pane")

    /** S8-A144 T11: a tablet upright, a document open, the Files button hiding the panel (the default). */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    fun goldenTabletPortraitPanelHiddenDark() = capture(DarkColorScheme, "tablet_portrait_panel_hidden_dark", false)

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun goldenTabletPortraitPanelHiddenLight() = capture(LightColorScheme, "tablet_portrait_panel_hidden_light", false)

    /** S8-A144 T11: the same screen with the Files button on: the panel stands beside the reader. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    fun goldenTabletPortraitPanelShownDark() = capture(DarkColorScheme, "tablet_portrait_panel_shown_dark", true)

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun goldenTabletPortraitPanelShownLight() = capture(LightColorScheme, "tablet_portrait_panel_shown_light", true)

    /**
     * [panelShown] null: the T10 screen (the reader alone beside the panel). Otherwise the T11 screen: the
     * toolbar with the Files button above the reader, the panel shown or not.
     */
    private fun capture(colors: PilcrowColorScheme, name: String, panelShown: Boolean? = null) {
        val now = 1_800_000_000_000L
        val rows = listOf(
            PanelRecentRow(Uri.parse("content://p/1"), "trip.md", "Notes", now - 2 * 3_600_000L, true),
            PanelRecentRow(Uri.parse("content://p/2"), "reading-list.md", null, now - 26 * 3_600_000L, true),
            PanelRecentRow(Uri.parse("content://p/3"), "old-plan.md", "Work", now - 9 * 86_400_000L, false),
        )
        composeRule.setContent {
            val context = LocalContext.current
            val renderer = remember { warmedMarkwonRenderer(context) }
            val smallestWidthDp = LocalConfiguration.current.smallestScreenWidthDp
            CompositionLocalProvider(LocalMDColors provides colors) {
                PanelScaffold(
                    enabled = true,
                    panel = {
                        FilePanel(
                            selected = FilePanelTab.RECENT,
                            onSelect = {},
                            modifier = it,
                            state = FilePanelState(recentRows = rows, nowMillis = now),
                        )
                    },
                    modifier = Modifier.fillMaxSize().background(colors.primaryBackground),
                    panelShown = panelShown == true,
                    documentOpen = panelShown != null,
                ) { contentModifier, _ ->
                    val reader: @Composable (Modifier) -> Unit = {
                        MarkdownPreview(
                            modifier = it,
                            model = remember { renderer.readerModelFor(document) },
                            renderer = renderer,
                            mermaidRenderer = NullMermaidRenderer,
                            maxTextWidthDp = readerTextWidthDpFor(true, smallestWidthDp, ReadingWidth.MEDIUM),
                        )
                    }
                    if (panelShown == null) {
                        reader(contentModifier)
                    } else {
                        Column(modifier = contentModifier) {
                            PilcrowToolbar(panelShown = panelShown, onTogglePanel = {})
                            reader(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
        repeat(DRAIN_PASSES) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
        }
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions = roborazziOptions,
        )
    }

    private companion object {
        // The list lays out, then the text column is set from its width and lays it out again.
        const val DRAIN_PASSES = 8
    }
}
