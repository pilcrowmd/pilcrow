// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.screenshot

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.storage.PanelButton
import com.pilcrowmd.ui.components.FilePanel
import com.pilcrowmd.ui.components.FilePanelState
import com.pilcrowmd.ui.components.FilePanelTab
import com.pilcrowmd.ui.components.NewFileForm
import com.pilcrowmd.ui.components.PilcrowToolbar
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.FolderRowUi
import com.pilcrowmd.viewmodel.NewNoteState
import com.pilcrowmd.viewmodel.PanelFavoriteRow
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import com.pilcrowmd.viewmodel.PanelRecentRow
import com.pilcrowmd.viewmodel.ViewMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S8-A139 T1: golden images of the empty file panel (Recent selected, bottom navigation bar visible),
 * Dark and Light. The panel is shown by `MainScreen` only behind the FILE_PANEL build flag, so these
 * are NEW goldens: no existing golden changes with this step.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelScreenshotTest(private val themeMode: ThemeMode) {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // Text on a flat background: the cross-OS antialiasing tolerance the Files goldens use.
    private val roborazziOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.05f),
    )

    @Test
    fun goldenEmpty() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(selected = FilePanelTab.RECENT, onSelect = {})
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_empty_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A142 T4: the Recent tab with rows: one with its folder, one with none, one that needs reopening. */
    @Test
    fun goldenRecent() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        val now = 1_800_000_000_000L
        val rows = listOf(
            PanelRecentRow(Uri.parse("content://p/1"), "trip.md", "Notes", now - 2 * 3_600_000L, true),
            PanelRecentRow(Uri.parse("content://p/2"), "reading-list.md", null, now - 26 * 3_600_000L, true),
            PanelRecentRow(Uri.parse("content://p/3"), "old-plan.md", "Work", now - 9 * 86_400_000L, false),
            // T5: a file the provider says is gone, beside the lost-grant row above: two states, two texts.
            PanelRecentRow(
                Uri.parse("content://p/4"),
                "moved.md",
                "Notes",
                now - 3 * 86_400_000L,
                true,
                missing = true,
            ),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(recentRows = rows, nowMillis = now),
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_recent_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A174: both buttons were tapped before, so neither has a label: same places as in [goldenEmpty]. */
    @Test
    fun goldenEmptyWithoutButtonLabels() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(tappedButtons = PanelButton.entries.toSet()),
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_empty_no_labels_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /**
     * S8-A157: the Recent tab in German at twice the font size: the labelled buttons grow, the Browse
     * all files line follows the last row, and the list keeps the buttons' height free at its foot.
     */
    @Test
    @Config(qualifiers = "de-w411dp-h891dp-night-xxhdpi", fontScale = 2f)
    fun goldenRecentGermanLargeFont() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        val now = 1_800_000_000_000L
        val rows = List(3) {
            PanelRecentRow(Uri.parse("content://p/$it"), "notiz-$it.md", "Notizen", now - (it + 1) * 3_600_000L, true)
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.RECENT,
                    onSelect = {},
                    state = FilePanelState(recentRows = rows, nowMillis = now),
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_recent_de_large_font_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A142 T6: the Favorites tab with rows (edited time, folder only, missing) and empty. */
    @Test
    fun goldenFavorites() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        val now = 1_800_000_000_000L
        val rows = listOf(
            PanelFavoriteRow(Uri.parse("content://p/1"), "trip.md", "Notes", now, now - 3_600_000L, true, false),
            PanelFavoriteRow(Uri.parse("content://p/2"), "reading-list.md", "Books", now, null, true, false),
            PanelFavoriteRow(Uri.parse("content://p/3"), "moved.md", "Work", now, null, true, true),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.FAVORITES,
                    onSelect = {},
                    state = FilePanelState(favoriteRows = rows, nowMillis = now),
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_favorites_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    @Test
    fun goldenFavoritesEmpty() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(selected = FilePanelTab.FAVORITES, onSelect = {})
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_favorites_empty_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A143 T7: the My folders tab: counted, not yet counted, two of one name, lost; and empty. */
    @Test
    fun goldenFolders() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        val notes = Uri.parse("content://p/tree/1")
        val rows = listOf(
            FolderRowUi(notes, "Notes", null, true, selected = false, storage = "Internal storage"),
            FolderRowUi(Uri.parse("content://p/tree/2"), "Books", null, true, selected = false, storage = "Drive"),
            FolderRowUi(Uri.parse("content://p/tree/3"), "Journal", "Home", true, false, storage = "SD card"),
            FolderRowUi(Uri.parse("content://p/tree/4"), "Old", null, false, selected = false, storage = "SD card"),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(folderRows = rows, folderCounts = mapOf(notes to 660)),
                )
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_folders_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    @Test
    fun goldenFoldersEmpty() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(selected = FilePanelTab.MY_FOLDERS, onSelect = {})
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_folders_empty_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A143 T8: inside a folder: the path, a subfolder with a dot, notes (one new or changed); and empty. */
    @Test
    fun goldenInsideAFolder() {
        val now = 1_800_000_000_000L
        val rows = listOf(
            PanelFolderRow.Folder("deep", "Archive", noteCount = 12, marked = true),
            PanelFolderRow.Folder("old", "Old drafts", noteCount = 1, marked = false),
            PanelFolderRow.Note("a", "agenda.md", Uri.parse("content://p/a"), now - 2 * 3_600_000L, marked = true),
            PanelFolderRow.Note("b", "budget.md", Uri.parse("content://p/b"), now - 3 * 86_400_000L, marked = false),
            PanelFolderRow.Note("c", "contacts.markdown", Uri.parse("content://p/c"), null, marked = false),
        )
        captureFolder(PanelFolderUi.Shown(listOf("Notes", "Work"), listOf("work"), rows), now, "folder_open")
    }

    @Test
    fun goldenInsideAnEmptyFolder() {
        captureFolder(PanelFolderUi.Shown(listOf("Notes"), emptyList(), emptyList()), 0L, "folder_open_empty")
    }

    /**
     * S8-A149: phone landscape, a full folder scrolled to the end: the last row's ⋮ sits above the +.
     */
    @Test
    @Config(qualifiers = "w891dp-h411dp-night-xxhdpi")
    fun goldenFolderLandscapeScrolledToEnd() {
        val now = 1_800_000_000_000L
        val rows = List(12) {
            PanelFolderRow.Note("n$it", "note$it.md", Uri.parse("content://p/$it"), now - (it + 1) * 3_600_000L, false)
        }
        captureFolder(
            PanelFolderUi.Shown(listOf("Notes"), emptyList(), rows),
            now,
            "folder_landscape_end",
            scrollToIndex = rows.lastIndex,
        )
    }

    /** S8-A143 T9: a read-only folder (+ off, the reason under the path), and the New file here dialog. */
    @Test
    fun goldenInsideAReadOnlyFolder() {
        val rows = listOf(PanelFolderRow.Note("a", "agenda.md", Uri.parse("content://p/a"), null, marked = false))
        captureFolder(
            PanelFolderUi.Shown(listOf("Shared"), emptyList(), rows),
            0L,
            "folder_read_only",
            writable = false,
        )
    }

    @Test
    fun goldenNewFileHere() = captureForm(NewNoteState.Idle, "new_file_here")

    @Test
    fun goldenNewFileHereNameTaken() = captureForm(NewNoteState.NameTaken, "new_file_here_taken", typed = "agenda")

    /** The New file here form on the dialog's surface (its window is left out: see NewFileForm). */
    private fun captureForm(note: NewNoteState, name: String, typed: String = "") {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                Surface(shape = RoundedCornerShape(28.dp), color = colors.secondarySurface) {
                    NewFileForm(state = note, onCreate = {}, onEdited = {}, onDismiss = {})
                }
            }
        }
        // The typed name, so the error colours of the text are captured too.
        if (typed.isNotEmpty()) composeRule.onNode(hasSetTextAction()).performTextInput(typed)
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_${name}_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    private fun captureFolder(
        folder: PanelFolderUi,
        now: Long,
        name: String,
        writable: Boolean = true,
        scrollToIndex: Int? = null,
    ) {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(
                        openFolder = folder,
                        nowMillis = now,
                        openFolderWritable = writable,
                    ),
                )
            }
        }
        scrollToIndex?.let { composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(it) }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/file_panel_${name}_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    /** S8-A142 T6: the reader top bar with the star off and on. */
    @Test
    fun goldenReaderStar() {
        val colors = if (themeMode == ThemeMode.DARK) DarkColorScheme else LightColorScheme
        val theme = if (themeMode == ThemeMode.DARK) "dark" else "light"
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides colors) {
                Column {
                    PilcrowToolbar(currentMode = ViewMode.READER, starred = false)
                    PilcrowToolbar(currentMode = ViewMode.READER, starred = true)
                }
            }
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/toolbar_star_$theme.png",
            roborazziOptions = roborazziOptions,
        )
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<ThemeMode> = listOf(ThemeMode.DARK, ThemeMode.LIGHT)
    }
}
