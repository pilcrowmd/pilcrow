// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import com.pilcrowmd.ui.screen.BackIntent
import com.pilcrowmd.ui.screen.BackNavState
import com.pilcrowmd.ui.screen.resolveBackIntent
import com.pilcrowmd.ui.screen.returnAfterCloseFor
import com.pilcrowmd.ui.screen.returnAfterCloseSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the pure Back-navigation resolver — the decision logic behind Fix #1 (Back must
 * navigate within the app, not terminate it). Covers the precedence order and the double-back exit.
 */
class BackNavigationTest {

    // All-false root state; each test starts here and flips only the fields it exercises via copy().
    private val root = BackNavState(
        showFiles = false,
        searchVisible = false,
        drawerOpen = false,
        showLicenses = false,
        showSettings = false,
        hasDocument = false,
        documentDirty = false,
        exitArmed = false,
        isSaving = false,
    )

    // ── M-148 ────────────────────────────────────────────────────────────────────────────────
    //
    // The toolbar's Close (X) is `enabled = !isSaving`; BackNavState had no such input, so system
    // Back closed a file mid-save. The state below is built so that ONLY the isSaving clause can
    // decide it: every earlier branch is false, and hasDocument/documentDirty are set so the
    // control case resolves to a real close. Without the control, this would pass against a
    // resolver that returned None for everything.

    @Test
    fun backIsInertWhileAWriteIsInFlight() {
        val saving = root.copy(hasDocument = true, isSaving = true)
        assertEquals("Back must not close a file mid-write", BackIntent.None, resolveBackIntent(saving))
        // THE CONTROL: the identical state with the write finished still closes. Without this the
        // assertion above is satisfied by a resolver that never closes anything.
        assertEquals(
            "control: the same state closes once the write is done",
            BackIntent.CloseFile,
            resolveBackIntent(saving.copy(isSaving = false)),
        )
    }

    @Test
    fun backDoesNotEvenPromptWhileAWriteIsInFlight() {
        // A DIRTY document would otherwise resolve to PromptUnsavedClose, which is a close path
        // too — the gate sits above both, so it must beat the prompt as well as the close.
        val savingDirty = root.copy(hasDocument = true, documentDirty = true, isSaving = true)
        assertEquals(BackIntent.None, resolveBackIntent(savingDirty))
        assertEquals(
            "control: the same state prompts once the write is done",
            BackIntent.PromptUnsavedClose,
            resolveBackIntent(savingDirty.copy(isSaving = false)),
        )
    }

    @Test
    fun aWriteInFlightDoesNotSwallowTheOtherBackTargets() {
        // The gate is NOT a blanket "Back does nothing while saving": search and the drawer are
        // still dismissible, because they close nothing on disk. Ordering, proved rather than
        // assumed.
        assertEquals(
            BackIntent.CloseSearch,
            resolveBackIntent(root.copy(hasDocument = true, isSaving = true, searchVisible = true)),
        )
        assertEquals(
            BackIntent.CloseDrawer,
            resolveBackIntent(root.copy(hasDocument = true, isSaving = true, drawerOpen = true)),
        )
    }

    @Test
    fun rootFirstBackArmsExit() {
        assertEquals(BackIntent.ArmExit, resolveBackIntent(root))
    }

    @Test
    fun rootSecondBackExits() {
        assertEquals(BackIntent.Exit, resolveBackIntent(root.copy(exitArmed = true)))
    }

    @Test
    fun openCleanDocumentClosesToHome() {
        assertEquals(BackIntent.CloseFile, resolveBackIntent(root.copy(hasDocument = true)))
    }

    @Test
    fun openDirtyDocumentPromptsUnsavedClose() {
        assertEquals(
            BackIntent.PromptUnsavedClose,
            resolveBackIntent(root.copy(hasDocument = true, documentDirty = true)),
        )
    }

    @Test
    fun settingsBackToHome() {
        assertEquals(BackIntent.CloseSettings, resolveBackIntent(root.copy(showSettings = true)))
    }

    @Test
    fun licensesBackToSettings() {
        assertEquals(BackIntent.LicensesToSettings, resolveBackIntent(root.copy(showLicenses = true)))
    }

    @Test
    fun searchTakesPrecedenceOverEverything() {
        // Search bar is the most specific surface — even with a dirty document open and the drawer
        // somehow open, Back closes search first.
        assertEquals(
            BackIntent.CloseSearch,
            resolveBackIntent(
                root.copy(searchVisible = true, drawerOpen = true, hasDocument = true, documentDirty = true),
            ),
        )
    }

    @Test
    fun drawerClosesBeforeFileCloses() {
        assertEquals(
            BackIntent.CloseDrawer,
            resolveBackIntent(root.copy(drawerOpen = true, hasDocument = true)),
        )
    }

    @Test
    fun subScreenClosesBeforeFileEvenWithDocumentOpen() {
        // Settings is reached from home, but guard the precedence regardless: a sub-screen unwinds
        // before the document close path.
        assertEquals(
            BackIntent.CloseSettings,
            resolveBackIntent(root.copy(showSettings = true, hasDocument = true, documentDirty = true)),
        )
    }

    // ── M-162b: the Files screen ────────────────────────────────────────────────────────────

    @Test
    fun backFromFilesClosesFiles() {
        assertEquals(BackIntent.CloseFiles, resolveBackIntent(root.copy(showFiles = true)))
    }

    @Test
    fun backFromFilesOverADocumentClosesFilesNotTheDocumentOrItsSearch() {
        // Files covers the reader, its search bar included: Back closes what is on screen.
        val overReader = root.copy(showFiles = true, hasDocument = true, documentDirty = true, searchVisible = true)
        assertEquals(BackIntent.CloseFiles, resolveBackIntent(overReader))
        assertEquals(
            "control: with Files closed the same state closes the search bar",
            BackIntent.CloseSearch,
            resolveBackIntent(overReader.copy(showFiles = false)),
        )
    }

    // ── M-160 K10 ────────────────────────────────────────────────────────────────────────────

    @Test
    fun backAfterFollowingALinkReturnsToThePreviousNoteBeforeClosing() {
        val followed = root.copy(hasDocument = true, canGoBackLink = true)
        assertEquals(BackIntent.LinkBack, resolveBackIntent(followed))
        // A dirty note goes back too: LinkBack opens through the normal open, which prompts (K11).
        assertEquals(BackIntent.LinkBack, resolveBackIntent(followed.copy(documentDirty = true)))
        // Control: the same states without a followed link close, or prompt to close.
        assertEquals(BackIntent.CloseFile, resolveBackIntent(followed.copy(canGoBackLink = false)))
        assertEquals(
            BackIntent.PromptUnsavedClose,
            resolveBackIntent(followed.copy(canGoBackLink = false, documentDirty = true)),
        )
        // More specific surfaces and an in-flight write still come first.
        assertEquals(BackIntent.CloseSearch, resolveBackIntent(followed.copy(searchVisible = true)))
        assertEquals(BackIntent.None, resolveBackIntent(followed.copy(isSaving = true)))
    }

    // ── S8-A115 (#21) ─────────────────────────────────────────────────────────────────────────

    @Test
    fun aCleanFileOpenedFromAnotherAppReturnsToThatApp() {
        val open = root.copy(hasDocument = true)
        assertEquals(BackIntent.CloseFile, resolveBackIntent(open)) // control: our own open
        assertEquals(BackIntent.ReturnToCaller, resolveBackIntent(open.copy(openedFromOtherApp = true)))
        // Unsaved edits still get the prompt first; a write in flight still makes Back inert.
        val external = open.copy(openedFromOtherApp = true)
        assertEquals(BackIntent.PromptUnsavedClose, resolveBackIntent(external.copy(documentDirty = true)))
        assertEquals(BackIntent.None, resolveBackIntent(external.copy(isSaving = true)))
        assertEquals(BackIntent.CloseSearch, resolveBackIntent(external.copy(searchVisible = true)))
    }

    // ── S8-A120 (#20): Confirm before exit ──────────────────────────────────────────────────

    @Test
    fun confirmExitIsOnByDefault() {
        assertEquals(true, root.confirmExit)
    }

    @Test
    fun rootBackArmsThenExitsWhenConfirmIsOn() {
        assertEquals(BackIntent.ArmExit, resolveBackIntent(root))
        assertEquals(BackIntent.Exit, resolveBackIntent(root.copy(exitArmed = true)))
    }

    @Test
    fun rootBackExitsAtOnceWhenConfirmIsOff() {
        assertEquals(BackIntent.Exit, resolveBackIntent(root.copy(confirmExit = false)))
    }

    @Test
    fun confirmOffChangesNoOtherScreen() {
        val off = root.copy(confirmExit = false)
        assertEquals(BackIntent.CloseFiles, resolveBackIntent(off.copy(showFiles = true)))
        assertEquals(BackIntent.CloseSearch, resolveBackIntent(off.copy(searchVisible = true)))
        assertEquals(BackIntent.CloseDrawer, resolveBackIntent(off.copy(drawerOpen = true)))
        assertEquals(BackIntent.LicensesToSettings, resolveBackIntent(off.copy(showLicenses = true)))
        assertEquals(BackIntent.CloseSettings, resolveBackIntent(off.copy(showSettings = true)))
        assertEquals(BackIntent.CloseFile, resolveBackIntent(off.copy(hasDocument = true)))
        assertEquals(
            BackIntent.PromptUnsavedClose,
            resolveBackIntent(off.copy(hasDocument = true, documentDirty = true)),
        )
        assertEquals(BackIntent.LinkBack, resolveBackIntent(off.copy(hasDocument = true, canGoBackLink = true)))
        assertEquals(BackIntent.None, resolveBackIntent(off.copy(hasDocument = true, isSaving = true)))
    }

    @Test
    fun externalFileBackReturnsToCallerWhateverTheSetting() {
        val external = root.copy(hasDocument = true, openedFromOtherApp = true)
        assertEquals(BackIntent.ReturnToCaller, resolveBackIntent(external))
        assertEquals(BackIntent.ReturnToCaller, resolveBackIntent(external.copy(confirmExit = false)))
    }

    // ── S8-A128: the return-to-caller flag ──────────────────────────────────────────────────

    @Test
    fun aBackDuringASaveKeepsTheReturnToTheCaller() {
        // Back raised the prompt, the user chose Save, and Back is pressed again while it writes.
        assertTrue(
            "a press that raised nothing must not drop the earlier answer",
            returnAfterCloseFor(BackIntent.None, handedOver = true, current = true),
        )
        // THE CONTROL: any other press still drops a stale answer.
        assertFalse(returnAfterCloseFor(BackIntent.CloseSearch, handedOver = true, current = true))
        assertTrue(returnAfterCloseFor(BackIntent.PromptUnsavedClose, handedOver = true, current = false))
        assertFalse(returnAfterCloseFor(BackIntent.PromptUnsavedClose, handedOver = false, current = true))
    }

    @Test
    fun theReturnToTheCallerIsNotRestoredWithoutADocument() {
        val scope = SaverScope { true }
        val saved = with(returnAfterCloseSaver { true }) { scope.save(mutableStateOf(true)) }
        assertEquals(true, saved)
        // Process death: the new ViewModel has no document yet, so a restored true would finish at once.
        assertEquals(
            "after process death the flag must not come back true",
            false,
            returnAfterCloseSaver { false }.restore(true)?.value,
        )
        // THE CONTROL: a plain recreation (rotation, a dark-mode switch) keeps the open document and the flag.
        assertEquals(true, returnAfterCloseSaver { true }.restore(true)?.value)
    }

    // ── S8-A143 T8 ──────────────────────────────────────────────────────────────────────────

    @Test
    fun insideAPanelFolderBackGoesUpInsteadOfArmingTheExit() {
        val inside = root.copy(panelFolderOpen = true)
        assertEquals(BackIntent.PanelFolderUp, resolveBackIntent(inside))
        assertEquals(BackIntent.PanelFolderUp, resolveBackIntent(inside.copy(confirmExit = false)))
        assertEquals("control: the list itself still arms the exit", BackIntent.ArmExit, resolveBackIntent(root))
    }

    @Test
    fun anOpenDocumentAndOverlaysComeBeforeThePanelFolder() {
        val inside = root.copy(panelFolderOpen = true)
        assertEquals(BackIntent.CloseFile, resolveBackIntent(inside.copy(hasDocument = true)))
        assertEquals(BackIntent.CloseSettings, resolveBackIntent(inside.copy(showSettings = true)))
    }

    @Test
    fun fromANoteOpenedInsideAPanelFolderBackUnwindsNoteThenFolderThenExits() {
        // S8-A148 T13: the panel is the home screen, so this is the order every Back press now walks
        // from a note opened inside a folder of My folders. Each step is the state the previous one
        // leaves; none of them may skip ahead to the exit.
        val note = root.copy(hasDocument = true, panelFolderOpen = true)
        assertEquals(BackIntent.CloseFile, resolveBackIntent(note))
        val folder = note.copy(hasDocument = false)
        assertEquals(BackIntent.PanelFolderUp, resolveBackIntent(folder))
        val list = folder.copy(panelFolderOpen = false)
        assertEquals(BackIntent.ArmExit, resolveBackIntent(list))
        assertEquals(BackIntent.Exit, resolveBackIntent(list.copy(exitArmed = true)))
    }

    // ── S8-A144 T11 ─────────────────────────────────────────────────────────────────────────

    @Test
    fun backHidesThePanelBesideTheDocumentBeforeClosingTheDocument() {
        val beside = root.copy(hasDocument = true, panelShownBeside = true)
        assertEquals(BackIntent.HidePanel, resolveBackIntent(beside))
        // Even a dirty document keeps its prompt for the press after the panel is gone.
        assertEquals(BackIntent.HidePanel, resolveBackIntent(beside.copy(documentDirty = true)))
        assertEquals(
            "control: with the panel hidden the dirty document asks first",
            BackIntent.PromptUnsavedClose,
            resolveBackIntent(beside.copy(documentDirty = true, panelShownBeside = false)),
        )
    }

    @Test
    fun theOverlaysComeBeforeThePanelBesideTheDocument() {
        val beside = root.copy(hasDocument = true, panelShownBeside = true)
        assertEquals(BackIntent.CloseFiles, resolveBackIntent(beside.copy(showFiles = true)))
        assertEquals(BackIntent.CloseSearch, resolveBackIntent(beside.copy(searchVisible = true)))
        assertEquals(BackIntent.CloseDrawer, resolveBackIntent(beside.copy(drawerOpen = true)))
        assertEquals(BackIntent.LicensesToSettings, resolveBackIntent(beside.copy(showLicenses = true)))
        assertEquals(BackIntent.CloseSettings, resolveBackIntent(beside.copy(showSettings = true)))
    }

    @Test
    fun hidingThePanelWorksDuringASaveAsTheOtherOverlaysDo() {
        // Overlays come before isSaving today (a save cannot be hurt by closing a panel), so does this.
        val saving = root.copy(hasDocument = true, panelShownBeside = true, isSaving = true)
        assertEquals(BackIntent.HidePanel, resolveBackIntent(saving))
    }

    @Test
    fun hidingThePanelIsAnActingPressForTheWaitingFlag() {
        assertEquals(false, returnAfterCloseFor(BackIntent.HidePanel, handedOver = true, current = true))
    }
}
