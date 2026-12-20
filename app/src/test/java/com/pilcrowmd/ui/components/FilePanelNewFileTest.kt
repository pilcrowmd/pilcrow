// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LocalMDColors
import com.pilcrowmd.viewmodel.NewNoteState
import com.pilcrowmd.viewmodel.PanelFolderRow
import com.pilcrowmd.viewmodel.PanelFolderUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S8-A143 T9: New file here. Clicks call back directly, so `waitForIdle` is a real barrier. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class FilePanelNewFileTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val actions = FilePanelActions(
        onNewFileHere = { calls += "plus" },
        onCreateNote = { calls += "create $it" },
        onNewNoteEdited = { calls += "edited" },
        onNewFileDismiss = { calls += "dismiss" },
    )
    private val level = PanelFolderUi.Shown(
        names = listOf("Notes"),
        path = emptyList(),
        rows = listOf(PanelFolderRow.Note("a", "a.md", Uri.parse("content://p/a"), null, marked = false)),
        folderId = "root",
    )

    /** The form of the dialog, on its own: a text field in a dialog window never settles under Robolectric. */
    private fun showForm(note: NewNoteState = NewNoteState.Idle) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                NewFileForm(
                    state = note,
                    onCreate = actions.onCreateNote,
                    onEdited = actions.onNewNoteEdited,
                    onDismiss = actions.onNewFileDismiss,
                )
            }
        }
    }

    private fun show(writable: Boolean = true, note: NewNoteState = NewNoteState.Idle, folder: PanelFolderUi = level) {
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) {
                FilePanel(
                    selected = FilePanelTab.MY_FOLDERS,
                    onSelect = {},
                    state = FilePanelState(
                        openFolder = folder,
                        openFolderWritable = writable,
                        newNote = note,
                    ),
                    actions = actions,
                )
            }
        }
    }

    @Test
    fun theButtonInsideAFolderIsNewFileHere() {
        show()
        composeRule.onNodeWithText("New file here").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("plus"), calls)
    }

    @Test
    fun aReadOnlyFolderTurnsNewFileHereOffAndSaysWhy() {
        show(writable = false)
        composeRule.onNodeWithText("New file here").assertIsNotEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithText("This folder is read only, so new files can't be made here.").assertExists()
    }

    @Test
    fun noNewFileHereWhileTheFolderIsLoading() {
        show(folder = PanelFolderUi.Loading)
        composeRule.onNodeWithText("New file here").assertDoesNotExist()
    }

    @Test
    fun theDialogAsksOnlyForANameAndCreatesWhatWasTyped() {
        showForm()
        composeRule.onNodeWithText("Create").assertIsNotEnabled()
        composeRule.onNode(hasSetTextAction()).performTextInput("trip")
        composeRule.onNodeWithText(".md").assertExists()
        composeRule.onNodeWithText("Create").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("create trip"), calls)
    }

    @Test
    fun aNameThatCannotBeANoteKeepsCreateOff() {
        showForm()
        composeRule.onNode(hasSetTextAction()).performTextInput("a/b")
        composeRule.onNodeWithText("Create").assertIsNotEnabled()
    }

    @Test
    fun aNameAlreadyThereIsSaidAndTypingClearsIt() {
        showForm(NewNoteState.NameTaken)
        composeRule.onNodeWithText("A file with this name is already here.").assertExists()
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertExists()
        composeRule.onNode(hasSetTextAction()).performTextInput("x")
        composeRule.waitForIdle()
        assertEquals(listOf("edited"), calls)
    }

    @Test
    fun aFailedCreateIsSaid() {
        showForm(NewNoteState.Failed)
        composeRule.onNodeWithText("Couldn't create the file. Try another name.").assertExists()
    }

    @Test
    fun cancelClosesTheDialog() {
        showForm()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("dismiss"), calls)
    }

    @Test
    fun whileTheFileIsBeingMadeTheFormCannotBeCancelled() {
        showForm(NewNoteState.Creating)
        composeRule.onNodeWithText("Cancel").assertIsNotEnabled()
        composeRule.onNodeWithText("Create").assertIsNotEnabled()
    }

    // S8-A157: there is no + any more, so an empty folder never says "Tap +"; the labelled button says it.
    @Test
    fun anEmptyReadOnlyFolderSaysItIsEmptyAndNotTapPlus() {
        show(writable = false, folder = level.copy(rows = emptyList()))
        composeRule.onNodeWithText("No Markdown files in this folder yet.").assertExists()
        composeRule.onNodeWithText("Tap +", substring = true).assertDoesNotExist()
    }

    @Test
    fun anEmptyWritableFolderSaysItIsEmptyAndShowsNewFileHere() {
        show(writable = true, folder = level.copy(rows = emptyList()))
        composeRule.onNodeWithText("No Markdown files in this folder yet.").assertExists()
        composeRule.onNodeWithText("Tap +", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("New file here").assertIsEnabled()
    }

    /**
     * Safeguard 4: the error and disabled states of the name field take the tokens too. The goldens
     * cannot say so (a recoloured name is far below their change threshold), and an unset slot falls
     * back to Material's light scheme: near-black text on the Dark and AMOLED dialog.
     */
    @Test
    fun everyStateOfTheNameFieldTakesTheTokens() {
        var colors: TextFieldColors? = null
        composeRule.setContent {
            CompositionLocalProvider(LocalMDColors provides DarkColorScheme) { colors = newFileFieldColors() }
        }
        composeRule.waitForIdle()
        val f = colors!!
        val t = DarkColorScheme
        val dim = DISABLED_ACTION_ALPHA
        assertEquals(t.primaryText, f.errorTextColor)
        assertEquals(t.error, f.errorCursorColor)
        assertEquals(t.secondaryText, f.errorSuffixColor)
        assertEquals(t.error, f.errorLabelColor)
        assertEquals(t.error, f.errorSupportingTextColor)
        assertEquals(t.error, f.errorIndicatorColor)
        assertEquals(t.primaryText.copy(alpha = dim), f.disabledTextColor)
        assertEquals(t.border.copy(alpha = dim), f.disabledIndicatorColor)
        assertEquals(t.secondaryText.copy(alpha = dim), f.disabledLabelColor)
        assertEquals(t.secondaryText.copy(alpha = dim), f.disabledSuffixColor)
    }
}
