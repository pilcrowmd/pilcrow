// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

@file:OptIn(ExperimentalLayoutApi::class) // isImeVisible, for the caret reveal

package com.pilcrowmd.ui.screen

import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pilcrowmd.BuildConfig
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.PlainReason
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.EditorSupport
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.domain.model.effectiveTheme
import com.pilcrowmd.domain.model.versionLabel
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.mermaid.MermaidDiagramRenderer
import com.pilcrowmd.repository.StrandedSlot
import com.pilcrowmd.storage.FavoriteSet
import com.pilcrowmd.ui.components.AccessibleCodeEditor
import com.pilcrowmd.ui.components.AppLanguage
import com.pilcrowmd.ui.components.ButtonName
import com.pilcrowmd.ui.components.EditorController
import com.pilcrowmd.ui.components.FileNameText
import com.pilcrowmd.ui.components.FilePanel
import com.pilcrowmd.ui.components.FilePanelActions
import com.pilcrowmd.ui.components.FilePanelState
import com.pilcrowmd.ui.components.FilePanelTab
import com.pilcrowmd.ui.components.HeadingsDrawer
import com.pilcrowmd.ui.components.ImageFolderBannerView
import com.pilcrowmd.ui.components.LicensesScreen
import com.pilcrowmd.ui.components.MarkdownEditor
import com.pilcrowmd.ui.components.MarkdownPreview
import com.pilcrowmd.ui.components.PilcrowToolbar
import com.pilcrowmd.ui.components.ReadingPaneEmpty
import com.pilcrowmd.ui.components.SearchBar
import com.pilcrowmd.ui.components.SettingsScreen
import com.pilcrowmd.ui.components.StatisticsDialog
import com.pilcrowmd.ui.components.WelcomeScreen
import com.pilcrowmd.ui.components.launchPicker
import com.pilcrowmd.ui.components.openEmailUs
import com.pilcrowmd.ui.components.openIssueReport
import com.pilcrowmd.ui.components.openStoreListing
import com.pilcrowmd.ui.components.rememberUndoRedoState
import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.drawsCodeLigatures
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.ExportState
import com.pilcrowmd.viewmodel.FileLoadState
import com.pilcrowmd.viewmodel.FilePanelViewModel
import com.pilcrowmd.viewmodel.ImageFolderViewModel
import com.pilcrowmd.viewmodel.ListingUi
import com.pilcrowmd.viewmodel.MarkdownViewModel
import com.pilcrowmd.viewmodel.NEW_DOCUMENT_NAME
import com.pilcrowmd.viewmodel.NewNoteState
import com.pilcrowmd.viewmodel.NoteLinksViewModel
import com.pilcrowmd.viewmodel.NotesFoldersViewModel
import com.pilcrowmd.viewmodel.OrphanDraft
import com.pilcrowmd.viewmodel.OverwriteFor
import com.pilcrowmd.viewmodel.PanelFolderPlace
import com.pilcrowmd.viewmodel.PanelFolderUi
import com.pilcrowmd.viewmodel.RecoveryOffer
import com.pilcrowmd.viewmodel.ViewMode
import com.pilcrowmd.viewmodel.WelcomePromptsViewModel
import com.pilcrowmd.viewmodel.openFileLine
import com.pilcrowmd.viewmodel.panelFolderUi
import com.pilcrowmd.viewmodel.panelRecentRows
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Main screen: toolbar + conditional preview/editor + welcome screen.
 * Wires up MarkdownViewModel state to UI components.
 * Integrates SAF file picker for open markdown file.
 * Preserves scroll and edits across mode toggle.
 * Implements code-block copy affordance setup.
 *
 * Architecture:
 * - Toolbar at top (49dp, fixed)
 * - Content area: welcome screen (no file) or Preview/Editor (file open)
 * - SAF file picker launched from welcome screen or toolbar action
 * - Mode toggle switches between READER and EDITOR
 * - Scroll position preserved in ViewModel (previewScroll/editorScroll)
 * - [prompts] carries the rating cards' state (M-176/M-177), kept apart from the document ViewModel
 */
@Suppress("CyclomaticComplexMethod", "LongParameterList") // the screen chain; dependencies from the Activity
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: MarkdownViewModel,
    prompts: WelcomePromptsViewModel,
    context: Context,
    renderer: MarkwonRenderer,
    mermaidRenderer: MermaidDiagramRenderer,
    // M-93: the folder banner and picker for a note's pictures. Null: no banner (tests that do not need it).
    imageFolderViewModel: ImageFolderViewModel? = null,
    // M-162b: the Files screen (notes folders). Null: no Files entry (tests that do not need it).
    notesFoldersViewModel: NotesFoldersViewModel? = null,
    // M-160: links between notes in an added folder. Null: links behave as before (tests).
    noteLinksViewModel: NoteLinksViewModel? = null,
    // S8-A139: the file panel instead of Welcome when no document is open. A parameter so tests can
    // show the panel without the build flag; production takes the flag.
    filePanelEnabled: Boolean = BuildConfig.FILE_PANEL,
    // S8-A142: the panel's own state (Favorites). Null: nothing is starred and Add to Favorites does
    // nothing (tests).
    filePanelViewModel: FilePanelViewModel? = null,
    // S8-A206: a document, or the message that it could not be opened, is laid out in the user's own theme.
    onContentReady: () -> Unit = {},
    // S8-A206: the system bars have the look of the theme; light: dark icons on pale bars.
    onBarsStyled: (light: Boolean) -> Unit = {},
) {
    // Collect state from ViewModel (collectAsStateWithLifecycle returns State<T>)
    val currentDocument = viewModel.currentDocument.collectAsStateWithLifecycle()
    val mode = viewModel.mode.collectAsStateWithLifecycle()
    val fileLoadState = viewModel.fileLoadState.collectAsStateWithLifecycle()
    // M-149: admission control reads the write CLAIM, not the shared load state.
    val writeInFlight = viewModel.writeInFlight.collectAsStateWithLifecycle()
    // Transient = no persisted write grant (read-only "Open with"): show a banner + route Save→Save-As.
    val transient = viewModel.transient.collectAsStateWithLifecycle()
    // The user closed that banner for this document (in the slot: another file or Save a copy resets it).
    val transientNoticeClosed = viewModel.transientNoticeClosed.collectAsStateWithLifecycle()
    // Stranded WAL slots (escape hatch): non-empty → persistent indicator; dialog when visible.
    val strandedSlots = viewModel.strandedSlots.collectAsStateWithLifecycle()
    val strandedDialogVisible = viewModel.strandedDialogVisible.collectAsStateWithLifecycle()
    val statistics = viewModel.statistics.collectAsStateWithLifecycle()
    val orphanDrafts = viewModel.orphanDrafts.collectAsStateWithLifecycle()
    // Unsaved edits found for the file just opened (crash recovery): a dialog until the user decides.
    val recoveryOffer = viewModel.recoveryOffer.collectAsStateWithLifecycle()
    // S8-A178: the same question for a kept note that never had a file.
    val newNoteOffer = viewModel.newNoteOffer.collectAsStateWithLifecycle()
    val lineNumbersEnabled = viewModel.lineNumbersEnabled.collectAsStateWithLifecycle()
    val openInEditMode = viewModel.openInEditMode.collectAsStateWithLifecycle()
    val fullScreenReading = viewModel.fullScreenReading.collectAsStateWithLifecycle()
    val appLanguageTag = viewModel.appLanguageTag.collectAsStateWithLifecycle()
    // Separate preview/editor scales and selected font set.
    val previewFontScale = viewModel.previewFontScale.collectAsStateWithLifecycle()
    // How the reader renders the current document + whether the .txt toggle is offered.
    val renderMode = viewModel.renderMode.collectAsStateWithLifecycle()
    val plainToggleAvailable = viewModel.plainToggleAvailable.collectAsStateWithLifecycle()
    val editorFontScale = viewModel.editorFontScale.collectAsStateWithLifecycle()
    val fontSetId = viewModel.fontSetId.collectAsStateWithLifecycle()
    val fontSet = FontSets.byId(fontSetId.value)
    val wrapCodeLines = viewModel.wrapCodeLines.collectAsStateWithLifecycle()
    // GitHub #53: the stored choice; the screens draw ligatures only where the font set has them.
    val codeLigatures = viewModel.codeLigatures.collectAsStateWithLifecycle()
    val drawsCodeLigatures = fontSet.drawsCodeLigatures(codeLigatures.value)
    val formattingBarEnabled = viewModel.formattingBarEnabled.collectAsStateWithLifecycle()
    // Theme mode (Dark/Light)
    val themeMode = viewModel.themeMode.collectAsStateWithLifecycle()
    // S8-A116: Follow system. A system dark-mode change recomposes this with the new value, so the
    // theme follows at once. A PDF that matches the app theme is handed it at export time.
    val followSystemTheme = viewModel.followSystemTheme.collectAsStateWithLifecycle()
    val nightTheme = viewModel.nightTheme.collectAsStateWithLifecycle()
    val confirmExit = viewModel.confirmExit.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val shownTheme = effectiveTheme(themeMode.value, followSystemTheme.value, nightTheme.value, systemDark)
    val pdfColors = viewModel.pdfColors.collectAsStateWithLifecycle()
    val pdfMargins = viewModel.pdfMargins.collectAsStateWithLifecycle()
    val readingWidth = viewModel.readingWidth.collectAsStateWithLifecycle()
    // appInfo injected from ViewModel (PackageManager call deferred to AppContainer init)
    val appInfo = viewModel.appInfo
    val editorScroll = viewModel.editorScroll.collectAsStateWithLifecycle()
    val editorCursor = viewModel.editorCursor.collectAsStateWithLifecycle()
    val imageFolder = imageFolderViewModel?.state?.collectAsStateWithLifecycle()
    val recentFiles = viewModel.recentFiles.collectAsStateWithLifecycle()
    val isPlayInstall = prompts.isPlayInstall.collectAsStateWithLifecycle()
    val ratingCardVisible = prompts.ratingCardVisible.collectAsStateWithLifecycle()
    val updateNoteVisible = prompts.updateNoteVisible.collectAsStateWithLifecycle()
    // M-174: About shows the version with its release month, named in the app language (S8-A104)
    // and cased as mid-sentence in it (S8-A113).
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0] ?: Locale.ENGLISH
    val aboutVersion = remember(appInfo, locale) {
        versionLabel(appInfo.versionName, appInfo.releasePrepMillis) { aboutMonthYear(it, locale) }
    }

    // Search state
    val searchQuery = viewModel.searchQuery.collectAsStateWithLifecycle()
    // Rule 7 (large-documents spec): a search that ran out of memory says so, rather than "0/0" alone.
    val searchMemoryContext = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(viewModel) {
        viewModel.searchOutOfMemory.collect {
            android.widget.Toast.makeText(
                searchMemoryContext,
                R.string.search_out_of_memory,
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
    val searchMatches = viewModel.searchMatches.collectAsStateWithLifecycle()
    val currentMatchIndex = viewModel.currentMatchIndex.collectAsStateWithLifecycle()
    val matchStep = viewModel.matchStep.collectAsStateWithLifecycle()
    val searchVisible = viewModel.searchVisible.collectAsStateWithLifecycle()
    // M-301: bumped on every toolbar Search press, so pressing Search with the bar already open
    // puts focus back in the field (setSearchVisible(true) alone is then a no-op).
    var searchFocusRequest by remember { mutableIntStateOf(0) }

    // Warm-intent file waiting on the unsaved-changes prompt
    val pendingOpenUri = viewModel.pendingOpenUri.collectAsStateWithLifecycle()
    // S8-A176: shared text waiting behind the same prompt (F-17).
    val pendingSharedText = viewModel.pendingSharedText.collectAsStateWithLifecycle()
    val opensPending = pendingOpenUri.value != null || pendingSharedText.value != null

    // What the reader paints, prepared off Main by the ViewModel (M-172); null while it is prepared.
    val readerModel = viewModel.readerModel.collectAsStateWithLifecycle()

    // TOC state
    val headings = viewModel.headings.collectAsStateWithLifecycle()
    val headingJump = viewModel.headingJump.collectAsStateWithLifecycle()
    val caretReveal = viewModel.caretReveal.collectAsStateWithLifecycle()

    // Export result feedback (success/error) — surfaced via the centered status toast below.
    val exportState = viewModel.exportState.collectAsStateWithLifecycle()

    // The TOC slide-in drawer is driven directly by this DrawerState (single source of
    // truth): the toolbar book icon opens it, tapping a heading closes it, and swipe-to-open
    // still works in Reader mode. (The earlier viewModel.tocVisible flag never opened the
    // drawer — only the swipe gesture did.)
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Unsaved-changes guard for the Close (X) action. rememberSaveable so the dialog survives a
    // config-change recreate (rotation) — otherwise the user's save/discard decision point silently
    // vanishes on rotate. Matches showSettings/showLicenses + pendingRescueSlotKey below.
    var showCloseConfirm by rememberSaveable { mutableStateOf(false) }
    var showReloadConfirm by rememberSaveable { mutableStateOf(false) }
    // S8-A55 "Allow editing": the choice (Allow editing / Save a copy), the note before the picker,
    // and the "not the same file" answer.
    var showEditChoice by rememberSaveable { mutableStateOf(false) }
    var showAllowEditing by rememberSaveable { mutableStateOf(false) }
    var showNotSameFile by rememberSaveable { mutableStateOf(false) }
    val changedOutside = viewModel.changedOutside.collectAsStateWithLifecycle()
    val updatedOutside = viewModel.updatedOutside.collectAsStateWithLifecycle()
    val goneOutside = viewModel.goneOutside.collectAsStateWithLifecycle()
    val keptMine = viewModel.keptMine.collectAsStateWithLifecycle()
    val overwriteQuestion = viewModel.overwriteQuestion.collectAsStateWithLifecycle()

    // The ViewModel refused a close because the document has unsaved edits — typed after the UI
    // decided it was clean, or during Save-then-close. Answer it with the same close prompt, once.
    val closeNeedsConfirm = viewModel.closeNeedsConfirm.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(closeNeedsConfirm.value) {
        if (closeNeedsConfirm.value) {
            showCloseConfirm = true
            viewModel.consumeCloseNeedsConfirm()
        }
    }

    // Double-back-to-exit guard for the home/root screen (Fix: Back must navigate within the app,
    // not terminate it). Armed by the first root Back press; auto-disarms after a short window.
    var exitArmed by remember { mutableStateOf(false) }

    // Transient centered status toast (save + export feedback): the message, whether it's an error,
    // and a visible flag.
    var statusToastText by remember { mutableStateOf("") }
    // M-126: whether the last load failure left the user with nothing on screen. The ViewModel
    // decides that at the moment of the failure (it is the only place that knows whether a
    // document was open); this layer only supplies the words, and being ViewModel state it also
    // survives rotation, which a `remember` here would not.
    val loadFailedWithNoDocument = viewModel.loadFailedWithNoDocument.collectAsStateWithLifecycle()
    // Set when the cold-start restore skipped the remembered file because the last attempt never
    // finished (crash-loop guard); the welcome screen says so.
    val lastFileNotReopened = viewModel.lastFileNotReopened.collectAsStateWithLifecycle()
    var statusToastError by remember { mutableStateOf(false) }
    var statusToastVisible by remember { mutableStateOf(false) }
    // S8-A55: this toast is a polite live region, so TalkBack reads it ("Editing allowed").
    var statusToastAnnounced by remember { mutableStateOf(false) }

    // Settings screen visibility. rememberSaveable so the modal survives a config
    // change / rotation.
    var showSettings by rememberSaveable { mutableStateOf(false) }

    // S8-A139: the file panel's selected tab lives here, above the Settings chain, because the panel
    // leaves composition while Settings is open. Saved by name: a plain String in the saved state.
    // S8-A171: a fresh start opens the "Start tab" of Settings. The setting is read from storage, so the tab
    // is null until it lands (Recent shows, normally still under the splash), and is then set once: a later change of
    // the setting, a rotation or a return to the app does not move the user to another tab.
    val startTab = viewModel.startTab.collectAsStateWithLifecycle()
    var chosenPanelTab by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(startTab.value) {
        if (chosenPanelTab == null) chosenPanelTab = startTab.value?.name
    }
    val filePanelTabName = chosenPanelTab ?: startTab.value?.name ?: FilePanelTab.RECENT.name
    // S8-A143 T8: the folder open in the panel's My folders tab, and the level in it; null: the list.
    var panelFolder by rememberSaveable(stateSaver = PanelFolderPlaceSaver) { mutableStateOf<PanelFolderPlace?>(null) }
    // S8-A143 T9: the New file here dialog is up.
    var newFileFor by rememberSaveable(stateSaver = PanelFolderPlaceSaver) { mutableStateOf<PanelFolderPlace?>(null) }
    // S8-A142: the starred files, for the panel's menus and (T6) the reader star.
    val favoriteUris = filePanelViewModel?.favoriteUris?.collectAsStateWithLifecycle()

    // Licenses screen visibility (mirror of showSettings for independent modal).
    var showLicenses by rememberSaveable { mutableStateOf(false) }

    // M-162b: the Files screen, opened from Welcome or from the reader's menu.
    var showFiles by rememberSaveable { mutableStateOf(false) }
    // S8-A144 T11: the reader's Files button has the panel shown beside the document. Upright it is off at
    // first and ends with the document; in landscape it is the stored choice (S8-A214).
    var uprightPanelShown by rememberUprightPanelShown()
    val landscapePanelShown = viewModel.landscapePanelShown.collectAsStateWithLifecycle()
    val landscape = isLandscape(configuration.screenWidthDp, configuration.screenHeightDp)
    val panelShown = if (landscape) landscapePanelShown.value else uprightPanelShown
    // Reset only when an open document closes. The previous state is plain `remember`, not saved: a cold
    // restore, where the document loads after the first frame, starts it equal to the first state, so
    // the saved flag stands; a rotation keeps the document open.
    val documentOpen = currentDocument.value != null
    val documentWasOpen = remember { mutableStateOf(documentOpen) }
    androidx.compose.runtime.LaunchedEffect(documentOpen) {
        uprightPanelShown = panelShownAfter(documentWasOpen.value, documentOpen, uprightPanelShown)
        documentWasOpen.value = documentOpen
    }
    // S8-A144 T10: the file panel stands beside the document (a wide tablet with the button on, or in landscape
    // with no document); Settings and Licenses are full screen, so while one shows the panel is not beside. The
    // Files screen is never beside it: it shows the same folders and would fight the panel over the open one.
    // With the panel on, Settings and Licenses can open over a document (from the panel's gear) and cover
    // its bar, banners and search bar.
    val fullScreenModal = filePanelEnabled && (showSettings || showLicenses)
    val panelBeside = currentPanelLayout(
        filePanelEnabled && !fullScreenModal,
        panelShown,
        documentOpen,
    ) == PanelLayout.TWO_PANE
    val panelBesideNow = rememberUpdatedState(panelBeside)
    androidx.compose.runtime.LaunchedEffect(panelBeside, showFiles) {
        if (panelBeside && showFiles) showFiles = false
    }
    // S8-A38: a note opened from My folders closes back to it.
    val filesReturn = FilesReturnEffect(currentDocument.value?.uri) { if (!panelBesideNow.value) showFiles = true }
    NoteSeenEffect(notesFoldersViewModel, currentDocument.value?.uri, currentDocument.value?.id)
    val canGoBackLink = noteLinksViewModel?.canGoBack?.collectAsStateWithLifecycle()
    val handedOverUri = viewModel.handedOverUri.collectAsStateWithLifecycle()
    val handedOverText = viewModel.handedOverText.collectAsStateWithLifecycle()

    // The open document is the one another app handed over: its file, or its shared text while it
    // has no file yet.
    fun isHandedOver(): Boolean = currentDocument.value?.let { doc ->
        if (doc.uri == null) handedOverText.value else doc.uri == handedOverUri.value
    } == true
    // S8-A115 (#21): Back on an unsaved document from another app prompts first; once it is closed,
    // finish so Back still lands in that app.
    var returnAfterClose by rememberSaveable(saver = returnAfterCloseSaver { currentDocument.value != null }) {
        mutableStateOf(false)
    }
    val linkLanding = noteLinksViewModel?.landing?.collectAsStateWithLifecycle()
    val noteFolderPath = noteLinksViewModel?.folderPath?.collectAsStateWithLifecycle()
    NoteLinksEffect(
        noteLinksViewModel,
        viewModel,
        currentDocument.value?.uri,
        currentDocument.value?.content?.takeIf { mode.value == ViewMode.READER },
    ) { message ->
        statusToastText = message
        statusToastError = true
        statusToastVisible = true
    }

    // Hoist the CodeEditor instance to MainScreen level so the native undo stack
    // survives a Reader⇄Editor mode toggle (if the CodeEditor were in Editor's remember, it would be
    // destroyed when Editor leaves composition in Reader mode).
    val soraCodeEditor = remember {
        AccessibleCodeEditor(context)
    }
    // GitHub #19: Undo and Redo are greyed out while the editor's history has no step for them.
    val undoRedo = rememberUndoRedoState(soraCodeEditor)
    // Release the hoisted CodeEditor when MainScreen leaves composition (app exit / Activity
    // destroy) so its native resources + Context reference are freed (guards the leak surface
    // that LeakCanary watches). DisposableEffect(Unit) only fires on true teardown, not mode toggles.
    DisposableEffect(Unit) {
        onDispose {
            try {
                soraCodeEditor.release()
            } catch (
                e: Exception,
            ) {
                Log.w("MainScreen", "editor release failed: ${e.message}")
            }
        }
    }

    // Thin editor-control abstraction wrapping Sora internals.
    // Key the remember on soraCodeEditor: if the Compose runtime ever
    // recreates the underlying CodeEditor (incl. null -> instance), the controller is rebuilt
    // and can never hold a stale/detached View reference.
    val editorController = remember(soraCodeEditor) {
        EditorController(soraCodeEditor)
    }

    // Drive both the system-bar icon appearance AND the bar background from the active theme, via
    // androidx.activity's enableEdgeToEdge (NEW-37: replaces our own deprecated
    // Window.setStatusBarColor/setNavigationBarColor calls, which Play flags). Light theme → dark
    // icons (legible on cream); Dark theme → light icons (legible on dark). Re-run on a theme switch.
    //
    // The bar BACKGROUND is the missing piece behind QA #3 (status bar invisible in light theme on
    // Android 12 / OPPO A15): on API ≤34 the system draws the bars itself, by default in a dark
    // Material colour, so light-theme dark icons sat on a dark bar and vanished. The scrim is the
    // active theme's primaryBackground (the token layer — Safeguard 4, no hardcoded hex), so on
    // API ≤34 the bars stay opaque in the app's own background in both themes, as before. On
    // API 35+ edge-to-edge is enforced and the Column's primaryBackground already shows through; the
    // bars get the same colour the old setters gave them at every API level. A fixed light/dark
    // style leaves the 3-button nav-bar contrast scrim off, as Play 1.0.11 showed; re-enabling it
    // painted a light band over the TOC drawer's scrim (NEW-37a).
    val activeColorScheme = when (shownTheme) {
        ThemeMode.DARK -> DarkColorScheme
        ThemeMode.AMOLED -> AmoledColorScheme
        ThemeMode.LIGHT -> LightColorScheme
    }
    // Dark icons only on Light's pale bars; Dark and AMOLED (M-92) keep light icons.
    val lightSystemBars = shownTheme == ThemeMode.LIGHT
    val systemBarColor = activeColorScheme.primaryBackground
    androidx.compose.runtime.LaunchedEffect(shownTheme) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        val scrim = systemBarColor.toArgb()
        val style = if (lightSystemBars) SystemBarStyle.light(scrim, scrim) else SystemBarStyle.dark(scrim)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onBarsStyled(lightSystemBars)
    }

    // Close the TOC drawer whenever the open file changes (e.g. a warm-intent open, which can
    // otherwise leave the previous file's drawer on screen). A new document shouldn't show the
    // old document's table of contents.
    androidx.compose.runtime.LaunchedEffect(currentDocument.value?.uri) {
        drawerState.close()
    }

    // Crash-loop guard: a document counts as shown once the pane that draws it has its content (the
    // reader its model, the editor its text) and two frames have gone by since. A crash in the first
    // RecyclerView bind kills the process before this resumes, which is the case the ViewModel's
    // restore flag exists to catch; only then is the flag cleared.
    val shownDocumentId = currentDocument.value?.takeIf { doc ->
        shownViewMode(mode.value, doc.editorSupport) == ViewMode.EDITOR || readerModel.value?.content === doc.content
    }?.id
    androidx.compose.runtime.LaunchedEffect(shownDocumentId) {
        if (shownDocumentId != null) {
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            viewModel.onRestoredDocumentShown()
        }
    }

    // S8-A206: what the splash of a file open waits for. The frames are laid out behind the splash
    // but not drawn, so two of them after the settings have landed the first drawn one is complete.
    val loadSettled = fileLoadState.value !is FileLoadState.Loading &&
        (shownDocumentId != null || loadFailedWithNoDocument.value)
    androidx.compose.runtime.LaunchedEffect(shownDocumentId, loadSettled) {
        if (loadSettled) {
            viewModel.awaitAppearance()
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            onContentReady()
        }
    }

    // The start screen's "not reopened" line is said once: any document on screen retires it.
    androidx.compose.runtime.LaunchedEffect(currentDocument.value != null, lastFileNotReopened.value) {
        if (currentDocument.value != null) viewModel.resetLastFileNotReopened()
    }

    // Auto-disarm the double-back exit guard ~2s after it was armed, so a stray first Back press
    // never silently primes a later accidental exit.
    androidx.compose.runtime.LaunchedEffect(exitArmed) {
        if (exitArmed) {
            kotlinx.coroutines.delay(EXIT_CONFIRM_WINDOW_MS)
            exitArmed = false
        }
    }

    // System/gesture Back: navigate within the app instead of terminating it. A single handler
    // executes the pure-resolved BackIntent (precedence in resolveBackIntent). Always enabled — at
    // the root it runs the double-back exit guard, or exits itself when Confirm before exit is off.
    // (AlertDialogs consume Back themselves, so the unsaved-close / stranded-slot prompts are
    // dismissed by the framework before this runs.)
    BackHandler {
        val intent = resolveBackIntent(
            BackNavState(
                showFiles = showFiles,
                // S8-A144 T10: a search bar hidden under Settings or Licenses is not what Back closes.
                searchVisible = searchVisible.value && !fullScreenModal,
                drawerOpen = drawerState.isOpen,
                showLicenses = showLicenses,
                showSettings = showSettings,
                hasDocument = currentDocument.value != null,
                documentDirty = currentDocument.value?.dirty == true,
                exitArmed = exitArmed,
                isSaving = writeInFlight.value, // M-148: the same gate the toolbar X uses
                canGoBackLink = canGoBackLink?.value == true,
                openedFromOtherApp = isHandedOver(),
                confirmExit = confirmExit.value,
                panelFolderOpen = filePanelEnabled &&
                    panelFolder != null &&
                    filePanelTabName == FilePanelTab.MY_FOLDERS.name,
                panelShownBeside = panelHideableFor(
                    filePanelEnabled,
                    configuration.smallestScreenWidthDp,
                    configuration.screenWidthDp,
                    configuration.screenHeightDp,
                    panelShown,
                    currentDocument.value != null,
                ),
            ),
        )
        // Only the prompt this press raises may finish afterwards; any other Back drops a stale one.
        returnAfterClose = returnAfterCloseFor(intent, isHandedOver(), returnAfterClose)
        when (intent) {
            BackIntent.CloseFiles -> showFiles = false
            BackIntent.CloseSearch -> viewModel.setSearchVisible(false)
            BackIntent.CloseDrawer -> scope.launch { drawerState.close() }
            BackIntent.LicensesToSettings -> {
                showLicenses = false
                showSettings = true
            }
            BackIntent.CloseSettings -> showSettings = false
            // Reuse the existing unsaved-edits guard — never invent a new save dialog here.
            BackIntent.PromptUnsavedClose -> showCloseConfirm = true
            BackIntent.ReturnToCaller -> (context as? android.app.Activity)?.finish()
            BackIntent.None -> Unit // M-148: a write is in flight; Back is inert, like the X
            BackIntent.LinkBack -> followLinkBack(noteLinksViewModel, viewModel, currentDocument.value?.uri)
            BackIntent.CloseFile -> viewModel.closeFile()
            BackIntent.ArmExit -> {
                exitArmed = true
                Toast.makeText(
                    context,
                    context.getString(R.string.main_press_back_again_to_exit),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            BackIntent.Exit -> (context as? android.app.Activity)?.finish()
            BackIntent.PanelFolderUp -> panelFolder = panelFolder?.let(::panelFolderUp)
            BackIntent.HidePanel -> uprightPanelShown = false // S8-A144 T11
        }
    }

    androidx.compose.runtime.LaunchedEffect(returnAfterClose, currentDocument.value == null) {
        if (returnAfterClose && currentDocument.value == null) {
            returnAfterClose = false
            (context as? android.app.Activity)?.finish()
        }
    }

    // Drive editor to the current search match when in Editor mode and match changes.
    // Delegate offset math + editor internals to EditorController.
    // matchStep: Next or Previous in edited text can land on the same match number at new letters (S8-A179), and
    // Edit opens on the match found in Read. Not the mode: the caret comes back where the user left it.
    androidx.compose.runtime.LaunchedEffect(currentMatchIndex.value, matchStep.value) {
        if (mode.value == ViewMode.EDITOR) {
            val matchOffset = viewModel.getCurrentMatchOffset()
            val match = searchMatches.value.getOrNull(currentMatchIndex.value)
            val content = currentDocument.value?.content ?: ""
            if (matchOffset >= 0 && match != null) {
                val endOffset = matchOffset + match.content.length
                editorController.selectAndRevealMatch(matchOffset, endOffset, content.length)
            }
        }
    }

    // Drive editor to the selected heading when in Editor mode.
    // Delegate heading-marker search + offset math + editor internals to EditorController.
    androidx.compose.runtime.LaunchedEffect(headingJump.value?.seq, mode.value) {
        val jump = headingJump.value
        if (mode.value == ViewMode.EDITOR && jump != null) {
            val selectedHeading = headings.value.find { it.adapterPosition == jump.position }
            val content = currentDocument.value?.content ?: ""
            if (selectedHeading != null) {
                editorController.scrollToHeading(selectedHeading.level, selectedHeading.text, content, content.length)
            }
            // M-184: consumed here, so switching to the reader does not run it a second time.
            viewModel.onHeadingJumpHandled(jump.seq)
        }
    }

    // Transient centered status toast — visible over the editor. (The bottom SnackBar was unreliable:
    // hidden behind the keyboard while editing, and under the gesture nav bar otherwise.) "Saved" /
    // "Exported" use the accent background; failures use the red error background. Each one-shot
    // outcome is consumed immediately (reset → Idle) so a recomposition / screen remount can't
    // replay it.
    //
    // ⚠️ THE "never silent" CLAIM THIS COMMENT USED TO MAKE WAS SCOPED TO SAVES AND READ AS
    // GLOBAL, which is how M-126 survived: sitting above a `when` that omitted FileLoadState.Error,
    // it told the next reader that loads were covered when they were not. Saves and exports are
    // covered by Safeguard 1. LOADS are covered by the Error branch below, added in M-126 — and a
    // load failure needs MORE than this toast, because the user who hit one is looking at the
    // welcome screen: see loadErrorMessage on WelcomeScreen, which persists after this clears.
    androidx.compose.runtime.LaunchedEffect(fileLoadState.value) {
        when (fileLoadState.value) {
            is FileLoadState.SaveSuccess -> {
                statusToastText = context.getString(R.string.main_toast_saved)
                statusToastError = false
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            is FileLoadState.SaveError -> {
                statusToastText = context.getString(R.string.main_toast_save_failed)
                statusToastError = true
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            // NEW-12: nothing was written, and the reason is the file's encoding, not a failure.
            // The banner under the toolbar stays up and offers Save a copy.
            is FileLoadState.SaveRefusedNotUtf8 -> {
                statusToastText = context.getString(R.string.main_toast_not_saved_not_utf8)
                statusToastError = true
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            // The copy has to go to a new file; the picked one has content or is not UTF-8.
            is FileLoadState.SaveRefusedPickNewFile -> {
                statusToastText = context.getString(R.string.main_toast_not_saved_pick_new_file)
                statusToastError = true
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            // S8-A55 "Allow editing": the outcome of the pick, once. Only this toast is announced
            // (TalkBack), because it says why the read-only banner just went away.
            is FileLoadState.EditAllowed -> {
                statusToastText = context.getString(R.string.main_toast_edit_allowed)
                statusToastError = false
                statusToastAnnounced = true
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            is FileLoadState.EditRefusedOtherFile -> {
                showNotSameFile = true
                viewModel.resetSaveState()
            }
            is FileLoadState.EditRefusedReadOnly -> {
                statusToastText = context.getString(R.string.main_toast_edit_read_only)
                statusToastError = true
                statusToastVisible = true
                viewModel.resetSaveState()
            }
            // M-126: every load failure was silent — this state had no consumer anywhere. The
            // toast reports it wherever the user is (including with a document still open, where
            // the welcome screen is not visible); `loadFailedWithNoDocument` then keeps the
            // message on the welcome screen after the toast clears, but only in the case where
            // the welcome screen is what the user is actually left looking at.
            //
            // The state's own `message` is deliberately NOT shown: it is `e.message ?: "Unknown
            // error"` straight off the caught exception, so it is either a framework string the
            // reader cannot act on or the literal words "Unknown error". A plain sentence is more
            // use to them than either. The cause still reaches the log at the throw site.
            is FileLoadState.Error -> {
                val failed = fileLoadState.value as FileLoadState.Error
                statusToastText = context.getString(
                    if (failed.tooLarge) R.string.main_load_too_large else R.string.main_load_failed,
                )
                statusToastError = true
                statusToastVisible = true
                filesReturn.forget() // a note picked in My folders that failed to open is not awaited
                viewModel.resetLoadErrorState()
            }
            else -> {}
        }
    }
    androidx.compose.runtime.LaunchedEffect(exportState.value) {
        when (exportState.value) {
            is ExportState.Success -> {
                statusToastText = context.getString(R.string.main_toast_exported)
                statusToastError = false
                statusToastVisible = true
                viewModel.resetExportState()
            }
            is ExportState.Error -> {
                statusToastText = context.getString(R.string.main_toast_export_failed)
                statusToastError = true
                statusToastVisible = true
                viewModel.resetExportState()
            }
            else -> {} // Idle / InProgress — no message
        }
    }
    // Auto-hide keyed on the LOCAL toast state (not the volatile flows), so a mid-window state change
    // can't strand it visible. A failure lingers a little longer so it can't be missed.
    androidx.compose.runtime.LaunchedEffect(statusToastVisible, statusToastError) {
        if (statusToastVisible) {
            kotlinx.coroutines.delay(if (statusToastError) 2800L else 1500L)
            statusToastVisible = false
            statusToastAnnounced = false
        }
    }

    // SAF file picker (launches ACTION_OPEN_DOCUMENT)
    // Accept text/markdown files (.md, .markdown, .txt)
    // M-93: the reader's note, for its pictures. Only in the reader: an edit in the editor is counted
    // when the reader shows it again, not on every keystroke. Counted in the reader's model, once it is
    // the one for this text (large-documents spec, Rule 5).
    androidx.compose.runtime.LaunchedEffect(currentDocument.value, readerModel.value, mode.value) {
        if (mode.value == ViewMode.READER || currentDocument.value == null) {
            val doc = currentDocument.value
            val model = readerModel.value?.takeIf { doc != null && it.content === doc.content }
            imageFolderViewModel?.onDocumentShown(doc?.uri, model)
        }
    }
    // Back from Android's settings, or from the picker: a grant may have come or gone.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { imageFolderViewModel?.refresh() }
    // The system ends a backgrounded app without warning, so unsaved text is kept before it goes.
    // S8-A46: and the check for a change on another device ends; nothing runs in the background.
    // S8-A52: and so do the re-reads of a note just saved.
    // S8-A90: back in the app, the open file is checked at once and then every few seconds.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.resumeChangeCheck() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.flushDraft()
        viewModel.writeReadingPlace()
        viewModel.stopChangeCheck()
        notesFoldersViewModel?.stopSaveRecheck()
    }
    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        imageFolderViewModel?.onFolderPicked(tree)
    }
    androidx.compose.runtime.LaunchedEffect(imageFolderViewModel) {
        // The picker opens at the note itself, which Android shows as the note's own folder; at
        // Android's default when the note is no document (M-272: another app's share).
        imageFolderViewModel?.pickFolder?.collect { start -> folderPickerLauncher.launchPicker(context, start) }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = remember(viewModel) { OpenDocumentFrom(viewModel::pickerStartUri) },
    ) { uri ->
        if (uri != null) {
            // Persist read/write THEN load in one sequence so the transient check sees the granted
            // write permission (avoids a race that could mis-flag a freshly-picked file as transient).
            viewModel.openPickedFile(uri)
        }
    }

    // "Browse all files" fallback picker. Uses OpenAnyDocument (no EXTRA_MIME_TYPES) so EVERY openable
    // file is selectable — OpenDocument's `arrayOf("*/*")` left non-Markdown files greyed on Samsung's
    // picker (it doesn't treat a literal "*/*" mime entry as "all"; S24+ UAT). Same read-only load.
    val openAnyFileLauncher = rememberLauncherForActivityResult(
        contract = remember(viewModel) { OpenAnyDocument(viewModel::pickerStartUri) },
    ) { uri ->
        if (uri != null) viewModel.openPickedFile(uri)
    }

    // S8-A197 (#58): Find again on a lost Favorites or Recent row.
    val fileFinder = filePanelViewModel?.let { rememberFileFinder(it::findAgain) }

    // PDF export launcher (launches ACTION_CREATE_DOCUMENT)
    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = remember(viewModel) { CreateDocumentFrom("application/pdf", viewModel::pickerStartUri) },
    ) { uri ->
        if (uri != null) {
            // Trigger the PDF export via ViewModel. systemDark is this composition's, so a result that
            // arrives after process death still sees the real night setting (S8-A128).
            viewModel.exportPdf(uri, systemDark)
        }
    }

    // When non-null, the next CreateDocument result rescues this stranded WAL slot
    // instead of saving the active document — so the ONE shared launcher serves both paths.
    // rememberSaveable so it SURVIVES the Activity recreate that happens if the device is rotated
    // while the system file picker is foregrounded — otherwise the key would reset to null and the
    // picker result would misroute to the document Save-As (writing the wrong content).
    var pendingRescueSlotKey by rememberSaveable { mutableStateOf<String?>(null) }
    // Same for "Save a copy" on the unsaved-edits dialog: the next picker result writes the kept draft.
    var pendingDraftCopy by rememberSaveable { mutableStateOf(false) }
    // Same for "Save a copy" on an orphan draft (its file can no longer be opened) or on a kept note that
    // never had a file: the draft's URI.
    var pendingOrphanDraftUri by rememberSaveable { mutableStateOf<String?>(null) }
    // S8-A178: which document a Save-As was asked for, so an answer that arrives after Android ended the
    // app behind the picker still finds that document's kept text.
    var pendingSaveAsFor by rememberSaveable { mutableStateOf<String?>(null) }

    // Save-As / "Save a copy" launcher (ACTION_CREATE_DOCUMENT). Mirrors the PDF launcher. Dispatches
    // by what initiated the pick: a stranded-slot rescue (raw WAL bytes, never touches the open doc)
    // when pendingRescueSlotKey is set, else the document Save-As (write + adopt).
    val handleSaveAsResult = { uri: Uri? ->
        val rescueKey = pendingRescueSlotKey
        val orphanUri = pendingOrphanDraftUri
        if (uri != null) {
            when {
                rescueKey != null -> viewModel.rescueStrandedSlot(uri, rescueKey)
                orphanUri != null -> viewModel.saveOrphanDraftAsCopy(uri, Uri.parse(orphanUri))
                pendingDraftCopy -> viewModel.saveDraftAsCopy(uri)
                else -> viewModel.saveActiveDocumentAs(uri, askedFor = pendingSaveAsFor?.let(Uri::parse))
            }
        }
        pendingRescueSlotKey = null // clear regardless (incl. picker cancel) so a later Save-As isn't misrouted
        pendingDraftCopy = false
        pendingOrphanDraftUri = null
        pendingSaveAsFor = null
    }
    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = remember(viewModel) { CreateDocumentFrom("text/markdown", viewModel::pickerStartUri) },
    ) { uri -> handleSaveAsResult(uri) }
    // Second launcher for .txt sources: CreateDocument fixes the MIME type in its
    // constructor, so switching text/plain vs text/markdown at runtime needs two launchers
    // sharing the one result path. Only launchSaveAs routes here; rescue stays on the .md one.
    val saveAsPlainLauncher = rememberLauncherForActivityResult(
        contract = remember(viewModel) { CreateDocumentFrom("text/plain", viewModel::pickerStartUri) },
    ) { uri -> handleSaveAsResult(uri) }
    // Default filename for the create dialog: a "Copy of <name>.md" so the suggested name never
    // collides with the source (Save-As is "save a COPY"). Critical for a transient doc opened from
    // the Download folder: defaulting to the original name invites overwriting the user's own file.
    // (baseName from the display name — a content-URI lastPathSegment is a doc ID like "msf:47".)
    // A .txt source suggests "Copy of <name>.txt" + text/plain: the copy keeps the
    // source's identity instead of silently pretending to be Markdown.
    val launchSaveAs = {
        val baseName = currentDocument.value?.displayName
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
        // A never-saved document (M-91) is NOT a copy — there is no source file it could collide
        // with, and "Copy of Untitled.md" would be nonsense offered to someone naming their first
        // file. It suggests its own name instead. Everything else keeps the "Copy of" safeguard.
        pendingSaveAsFor = currentDocument.value?.draftKey?.toString()
        val opened = if (currentDocument.value?.isUnsaved == true) {
            saveAsLauncher.launchPicker(context, NEW_DOCUMENT_NAME)
        } else if (plainToggleAvailable.value) {
            saveAsPlainLauncher.launchPicker(context, "Copy of ${baseName ?: "document"}.txt")
        } else {
            saveAsLauncher.launchPicker(context, "Copy of ${baseName ?: "document"}.md")
        }
        if (!opened) pendingSaveAsFor = null
    }
    // S8-A55 "Allow editing": the picker opens at the document's folder. S8-A75: also for a MediaStore file
    // from Samsung My Files, via the folder MediaStore names (one local row, fine on this lambda's thread);
    // a FileProvider one from mail still opens where Android chooses. The ViewModel adopts the pick only
    // if it holds exactly what was opened.
    val allowEditingLauncher = rememberAllowEditingLauncher { uri -> viewModel.allowEditing(uri) }
    val launchAllowEditing = {
        val uri = currentDocument.value?.uri
        allowEditingLauncher.launchPicker(context, uri?.let { pickerStartFor(context, it) })
    }
    // Save on a read-only "Open with" document (transient, read as UTF-8, not a new one) asks first:
    // allow editing, or save a copy. Every other document that cannot save in place goes to Save-As, a
    // saved copy (S8-A210) among them.
    val saveReadOnly = {
        val doc = currentDocument.value
        val mayAllowEditing = doc?.isUnsaved != true && doc?.notUtf8 != true && doc?.savedCopy == null
        if (transient.value && mayAllowEditing) showEditChoice = true else launchSaveAs()
    }

    // Documents that cannot be saved in place, so every Save routes to Save-As: a transient doc
    // (read-only "Open with"), a never-saved one (M-91), and one read from a file that is not UTF-8
    // (NEW-12 — saving it in place would rewrite the file in another encoding). The ViewModel
    // refuses each of these too rather than trusting this routing (Safeguard 1).
    val savesOnlyAsCopy = {
        val doc = currentDocument.value
        transient.value || doc?.isUnsaved == true || doc?.notUtf8 == true
    }
    // Rescue a stranded slot: route the next picker result to rescueStrandedSlot(slotKey).
    val launchRescue = { slot: com.pilcrowmd.repository.StrandedSlot ->
        pendingRescueSlotKey = slot.key
        val baseName = slot.displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
        // No picker opened: no answer is coming, so a later Save-As must not go here.
        if (!saveAsLauncher.launchPicker(context, "Recovered ${baseName ?: "document"}.md")) {
            pendingRescueSlotKey = null
        }
    }

    // Save an orphan draft, or a kept note that never had a file, as a copy: route the next picker result
    // to saveOrphanDraftAsCopy.
    val launchOrphanCopy = { draftUri: Uri, displayName: String ->
        pendingOrphanDraftUri = draftUri.toString()
        val baseName = displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
        // No picker opened: no answer is coming, so a later Save-As must not go here.
        if (!saveAsLauncher.launchPicker(context, "Recovered ${baseName ?: "document"}.md")) {
            pendingOrphanDraftUri = null
        }
    }

    // Save the kept draft of the file just opened as a copy: route the next picker result to it.
    val launchDraftCopy = { offer: RecoveryOffer ->
        pendingDraftCopy = true
        val baseName = offer.displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
        // No picker opened: no answer is coming, so a later Save-As must not go here.
        if (!saveAsLauncher.launchPicker(context, "Recovered ${baseName ?: "document"}.md")) {
            pendingDraftCopy = false
        }
    }

    // S8-A41: full-screen reading. Bars are hidden only while reading a document with the switch
    // on and no overlay or dialog up; anything else shows them as always.
    val readingBarsOn = readingBarsWanted(
        fullScreen = fullScreenReading.value,
        mode = currentDocument.value?.let { shownViewMode(mode.value, it.editorSupport) } ?: mode.value,
        hasDocument = currentDocument.value != null,
        overlayOpen = showSettings ||
            showLicenses ||
            showFiles ||
            searchVisible.value ||
            drawerState.isOpen ||
            showCloseConfirm ||
            opensPending ||
            (strandedDialogVisible.value && (strandedSlots.value.isNotEmpty() || orphanDrafts.value.isNotEmpty())) ||
            recoveryOffer.value != null ||
            newNoteOffer.value != null,
    )
    val readingBars = rememberReadingBars(readingBarsOn)

    // UI hierarchy.
    // background() fills the whole window (incl. behind the status bar) with the dark
    // primary background; systemBarsPadding() then insets the toolbar + content below the
    // status bar and above the nav bar (API 35 enforces edge-to-edge — without this the
    // toolbar renders under the system clock/battery and its controls are unreachable).
    // The horizontal display-cutout padding keeps text out of the camera hole in landscape (NEW-37b).
    ThemedNavigationDrawer(
        colorScheme = activeColorScheme,
        drawerState = drawerState,
        // Button-to-open, swipe-to-close. Gestures enabled ONLY while the drawer is
        // open — so edge-swipe can't accidentally OPEN the TOC during normal reading (the toolbar
        // book button opens it via drawerState.open(), unaffected by this flag), while swipe/drag
        // still CLOSES it. Replaces the over-sensitive always-on edge-swipe-to-open.
        gesturesEnabled = drawerState.isOpen,
        // Render the drawer content UNCONDITIONALLY so its measured width stays a constant 280dp
        // across the empty→non-empty heading transition. Gating on headings.isNotEmpty() made the
        // content jump 0→280dp as a file loads, which re-anchored ModalNavigationDrawer and sprang
        // it OPEN (then a reactive close produced a visible flash). A stable width never re-anchors;
        // an empty heading list simply renders the title with no rows.
        drawerContent = {
            HeadingsDrawer(
                headings = headings.value,
                onHeadingSelected = { heading ->
                    viewModel.jumpToHeading(heading)
                    scope.launch { drawerState.close() }
                },
                rowsFocusable = { drawerState.targetValue == DrawerValue.Open },
                documentKey = currentDocument.value?.id,
            )
        },
        modifier = modifier.fillMaxSize(),
    ) {
        // S8-A144 T11, S8-A214: the toolbar's Files button, a tablet only.
        val panelToggle = panelToggleAvailableFor(
            filePanelEnabled,
            configuration.smallestScreenWidthDp,
            configuration.screenWidthDp,
        )
        val togglePanel = {
            if (landscape) viewModel.setLandscapePanelShown(!panelShown) else uprightPanelShown = !panelShown
        }
        val toolbar: @Composable () -> Unit = {
            PilcrowToolbar(
                currentMode = mode.value,
                onModeSelected = { selected -> viewModel.setMode(selected) },
                // Neither a transient doc (read-only "Open with") nor a never-saved one
                // (M-91) can save in place → route Save to Save-As; otherwise the normal
                // in-place save. The ViewModel refuses both cases too rather than
                // trusting this routing — a wrong target is a data-loss bug (Safeguard 1).
                onSave = {
                    if (savesOnlyAsCopy()) {
                        saveReadOnly()
                    } else {
                        viewModel.saveFile() // S8-A90: asks first when another app's version is on disk
                    }
                },
                onSaveACopy = { launchSaveAs() },
                // Quiet .txt render toggle: item present only for .txt documents;
                // label names the mode to switch TO. Viewing-only — never touches bytes.
                plainToggleLabel = if (plainToggleAvailable.value) {
                    if (renderMode.value == RenderMode.PLAIN) {
                        stringResource(R.string.main_view_as_markdown)
                    } else {
                        stringResource(R.string.main_view_as_plain_text)
                    }
                } else {
                    null
                },
                onTogglePlainView = { viewModel.toggleRenderMode() },
                onShowStatistics = { viewModel.showStatistics() },
                onShowFolderPictures = if (imageFolder?.value?.canAskForFolder == true &&
                    mode.value == ViewMode.READER
                ) {
                    { imageFolderViewModel?.requestFolderAccess() }
                } else {
                    null
                },
                onClose = {
                    returnAfterClose = false // S8-A115: the X goes home, as today
                    // Safeguard against silent data loss: prompt if there are unsaved edits.
                    if (currentDocument.value?.dirty == true) {
                        showCloseConfirm = true
                    } else {
                        viewModel.closeFile()
                    }
                },
                onSearch = {
                    searchFocusRequest++
                    viewModel.setSearchVisible(true)
                },
                onTOC = { scope.launch { drawerState.open() } },
                onExportPdf = {
                    // Launch SAF CREATE_DOCUMENT dialog for PDF export. Default name = the
                    // open doc's SAF display name with its extension swapped for .pdf (a
                    // content-URI lastPathSegment is a doc ID like "msf:47", not a name).
                    val baseName = currentDocument.value?.displayName
                        ?.substringBeforeLast('.')
                        ?.takeIf { it.isNotBlank() }
                    exportPdfLauncher.launchPicker(context, "${baseName ?: "document"}.pdf")
                },
                isSaving = writeInFlight.value, // M-149: the CLAIM, never FileLoadState.Saving
                // GitHub #19: greyed out while there is nothing to save. The temporary-file banner
                // still offers Allow editing / Save a copy (S8-A55); only this button follows it.
                saveEnabled = currentDocument.value?.hasSomethingToSave == true || keptMine.value,
                // GitHub #12 (a): the same state that ends the file name in "*".
                unsaved = currentDocument.value?.dirty == true,
                // S8-A144 T10: not beside the panel, which shows the same folders and would fight the
                // Files screen over the open folder.
                onOpenFiles = notesFoldersViewModel?.takeIf { !panelBeside }?.let { { showFiles = true } },
                onUndo = if (mode.value == ViewMode.EDITOR) ({ soraCodeEditor.undo() }) else null,
                onRedo = if (mode.value == ViewMode.EDITOR) ({ soraCodeEditor.redo() }) else null,
                undoRedo = undoRedo.value,
                onMenuOpenChanged = { readingBars.onMenuOpenChanged(it) },
                // S8-A142 T6: the Favorites star, file panel on only, for a file with a place on the device.
                // Not for a saved copy: a favorite opens the file itself, which is out of reach (S8-A210).
                starred = currentDocument.value?.saveTarget?.takeIf { filePanelEnabled && filePanelViewModel != null }
                    ?.let { it in (favoriteUris?.value ?: FavoriteSet.EMPTY) },
                onToggleStar = {
                    currentDocument.value?.let { doc ->
                        doc.saveTarget?.let { filePanelViewModel?.toggleFavorite(it, doc.displayName) }
                    }
                },
                panelShown = panelShown,
                onTogglePanel = if (panelToggle) togglePanel else null,
            )
        }

        // S8-A139: the file panel (no file open), flag on. S8-A144 T10: one lambda, composed once: in the
        // content area as always, or at the left of two panes.
        val filePanelPane: @Composable (Modifier) -> Unit = { panelModifier ->
            val fileChecks = filePanelViewModel?.fileChecks?.collectAsStateWithLifecycle()
            val favoriteRows = filePanelViewModel?.favoriteRows?.collectAsStateWithLifecycle()
            val providerLabels = filePanelViewModel?.providerLabels?.collectAsStateWithLifecycle()
            val swipeHintShown = filePanelViewModel?.swipeHintShown?.collectAsStateWithLifecycle()
            val tappedButtons = filePanelViewModel?.tappedButtons?.collectAsStateWithLifecycle()
            // S8-A142 T5: ask whether each row's file is still there, on every resume and
            // whenever a list changes. Rows that lost their grant are not asked.
            LifecycleResumeEffect(recentFiles.value, favoriteUris?.value) {
                filePanelViewModel?.checkFiles(recentFiles.value.filter { it.available }.map { it.uri })
                onPauseOrDispose {}
            }
            val fileMessage = filePanelViewModel?.message?.collectAsStateWithLifecycle()
            // S8-A143 T7: My folders. The folders' note counts are worked out while the tab
            // shows, on every resume and when a folder is added or removed.
            val folders = notesFoldersViewModel?.uiState?.collectAsStateWithLifecycle()
            val folderCounts = notesFoldersViewModel?.noteCounts?.collectAsStateWithLifecycle()
            val folderPicker = notesFoldersViewModel?.let { rememberNotesFolderPicker(it) }
            // A folder found again under the same URI changes only its availability.
            val folderGrants = folders?.value?.folders?.map { it.treeUri to it.available }
            // T8: only while the list itself shows, not inside a folder.
            val showingFolderList =
                filePanelTabName == FilePanelTab.MY_FOLDERS.name && panelFolder == null
            LifecycleResumeEffect(showingFolderList, folderGrants) {
                if (showingFolderList) notesFoldersViewModel?.countNotes()
                onPauseOrDispose { notesFoldersViewModel?.stopCountingNotes() }
            }
            // T8: inside a folder, its listing is asked for on every resume and kept up
            // to date while shown, as on the Files screen (L6).
            val insideFolder = panelFolder?.treeUri?.takeIf {
                filePanelTabName == FilePanelTab.MY_FOLDERS.name
            }
            LifecycleResumeEffect(insideFolder) {
                if (insideFolder != null) {
                    notesFoldersViewModel?.refresh()
                    notesFoldersViewModel?.startWatching()
                }
                onPauseOrDispose { notesFoldersViewModel?.stopWatching() }
            }
            val folderListing = folders?.value
            val tickedFolder = folderListing?.folders?.firstOrNull { it.selected }?.treeUri
            // The panel shows the ticked folder's listing: keep the tick on the open folder.
            androidx.compose.runtime.LaunchedEffect(insideFolder, tickedFolder) {
                panelFolderToTick(insideFolder, tickedFolder)?.let { notesFoldersViewModel?.select(it) }
            }
            // The level shown is watched too (L6); the folder itself always is.
            val panelLevel = panelFolder?.path?.lastOrNull()?.takeIf { insideFolder != null }
            androidx.compose.runtime.LaunchedEffect(panelLevel) {
                notesFoldersViewModel?.watchPanelLevel(panelLevel)
            }
            androidx.compose.runtime.LaunchedEffect(folderListing?.folders, folderListing?.listing) {
                val known = folderListing != null &&
                    (folderListing.folders.isNotEmpty() || folderListing.listing == ListingUi.NoFolders)
                val listed = folderListing?.folders.orEmpty().map { it.treeUri }
                if (panelFolderGone(panelFolder, listed, known)) panelFolder = null
            }
            val openFolder = notesFoldersViewModel?.let { vm ->
                panelFolder?.let { place ->
                    remember(place, folderListing) {
                        panelFolderUi(
                            place,
                            tickedFolder,
                            folderListing?.listing ?: ListingUi.Loading,
                        ) { id -> vm.noteUriIn(place.treeUri, id) }
                    }
                }
            }
            val documentLoading = fileLoadState.value is FileLoadState.Loading
            androidx.compose.runtime.LaunchedEffect(panelFolder, documentLoading) {
                newFileFor = newFileKept(newFileFor, panelFolder, documentLoading)
            }
            // T9: a note just made opens in the editor; the dialog goes with it.
            val newNote = notesFoldersViewModel?.newNote?.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(newNote?.value) {
                val made = newNote?.value as? NewNoteState.Created ?: return@LaunchedEffect
                newFileFor = null
                viewModel.openNewNote(made.uri)
                notesFoldersViewModel?.newNoteHandled()
            }
            androidx.compose.runtime.LaunchedEffect(openFolder) {
                val place = panelFolder
                if (place != null &&
                    openFolder != null
                ) {
                    panelFolder = panelFolderShownPlace(place, openFolder)
                }
            }
            FilePanel(
                selected = FilePanelTab.fromName(filePanelTabName),
                onSelect = {
                    // T8: My folders tapped again while it shows a folder: back to the list.
                    if (it.name == filePanelTabName && it == FilePanelTab.MY_FOLDERS) panelFolder = null
                    // S8-A212: a failed open is said until the user moves on.
                    if (it.name != filePanelTabName) viewModel.dismissLoadFailure()
                    chosenPanelTab = it.name
                },
                modifier = panelModifier,
                state = FilePanelState(
                    recentRows = remember(recentFiles.value, fileChecks?.value, providerLabels?.value) {
                        panelRecentRows(recentFiles.value, fileChecks?.value.orEmpty(), providerLabels?.value.orEmpty())
                    },
                    swipeHintPending = swipeHintShown?.value == false,
                    // No ViewModel, nothing remembers a tap: every label shows. Its null: not read yet.
                    tappedButtons = if (tappedButtons == null) emptySet() else tappedButtons.value,
                    favoriteUris = favoriteUris?.value ?: FavoriteSet.EMPTY,
                    favoriteRows = favoriteRows?.value.orEmpty(),
                    isLoading = fileLoadState.value is FileLoadState.Loading,
                    loadErrorMessage = stringResource(R.string.main_load_failed)
                        .takeIf { loadFailedWithNoDocument.value },
                    notReopenedMessage = stringResource(R.string.welcome_last_file_not_reopened)
                        .takeIf { lastFileNotReopened.value },
                    showRatingCard = ratingCardVisible.value,
                    showUpdateNote = updateNoteVisible.value,
                    folderRows = folders?.value?.folders.orEmpty(),
                    folderCounts = folderCounts?.value.orEmpty(),
                    folderMessage = folders?.value?.message ?: fileMessage?.value,
                    openFolder = openFolder,
                    openFolderWritable = folderListing?.folders
                        ?.firstOrNull { it.treeUri == panelFolder?.treeUri }?.writable == true,
                    newFileOpen = newFileFor != null,
                    newNote = newNote?.value ?: NewNoteState.Idle,
                    openFolderName = folderListing?.folders?.firstOrNull {
                        it.treeUri ==
                            panelFolder?.treeUri
                    }?.name,
                ),
                // The same launchers and calls as Welcome's buttons below.
                actions = FilePanelActions(
                    onOpenSettings = { showSettings = true },
                    onOpenRecent = { uri -> viewModel.openRecent(uri) },
                    onRemoveRecent = { uri -> viewModel.removeRecent(uri) },
                    onAddFavorite = { uri, name -> filePanelViewModel?.addFavorite(uri, name) },
                    onRemoveFavorite = { uri -> filePanelViewModel?.removeFavorite(uri) },
                    onFindFileAgain = { uri -> fileFinder?.invoke(uri) },
                    onSwipeHintShown = { filePanelViewModel?.markSwipeHintShown() },
                    onButtonTapped = { filePanelViewModel?.markButtonTapped(it) },
                    onNewFile = {
                        // S8-A144 T10: beside an open document, a New file over unsaved edits raises the close
                        // prompt and nothing more; once the document is closed the user taps New file again.
                        when (newFileAction(writeInFlight.value, currentDocument.value?.dirty == true)) {
                            NewFileAction.IGNORE -> Unit // a save is in flight, as for the X
                            NewFileAction.ASK_TO_CLOSE -> {
                                returnAfterClose = false
                                showCloseConfirm = true
                            }
                            NewFileAction.CREATE -> viewModel.newDocument()
                        }
                    },
                    onOpenFile = {
                        filePickerLauncher.launchPicker(
                            context,
                            arrayOf("text/markdown", "text/plain", "text/*"),
                        )
                    },
                    onOpenAnyFile = { openAnyFileLauncher.launchPicker(context, Unit) },
                    onRatingNotNow = { prompts.dismissRatingCard() },
                    onRatingRate = {
                        openStoreListing(context)
                        prompts.dismissRatingCard()
                    },
                    onDismissUpdateNote = { prompts.dismissUpdateNote() },
                    // T8: a folder opens here, in the tab: ticked, so its listing and marks
                    // are the Files screen's own.
                    onOpenFolder = { uri ->
                        notesFoldersViewModel?.select(uri)
                        panelFolder = PanelFolderPlace(uri)
                    },
                    onAddFolder = { folderPicker?.add() },
                    onRemoveFolder = { uri -> notesFoldersViewModel?.remove(uri) },
                    onFindFolderAgain = { uri -> folderPicker?.findAgain(uri) },
                    onFolderMessageShown = {
                        notesFoldersViewModel?.messageShown()
                        filePanelViewModel?.messageShown()
                    },
                    onOpenSubfolder = { id ->
                        panelFolder = panelFolder?.let { it.copy(path = it.path + id) }
                    },
                    onFolderUp = { panelFolder = panelFolder?.let(::panelFolderUp) },
                    // Closing the note shows the panel again where it was: the place is kept.
                    onOpenNote = { uri -> viewModel.loadFile(uri) },
                    onFindOpenFolderAgain = {
                        panelFolder?.let { folderPicker?.findAgain(it.treeUri) }
                    },
                    onNewFileHere = {
                        notesFoldersViewModel?.newNoteHandled()
                        newFileFor = panelFolder
                    },
                    onCreateNote = { typed ->
                        val place = panelFolder
                        val level = openFolder as? PanelFolderUi.Shown
                        if (place != null && level != null) {
                            notesFoldersViewModel?.createNote(place.treeUri, level.folderId, typed)
                        }
                    },
                    onNewNoteEdited = { notesFoldersViewModel?.newNoteHandled() },
                    onNewFileDismiss = {
                        newFileFor = null
                        notesFoldersViewModel?.newNoteHandled()
                    },
                    onRemoveOpenFolder = {
                        panelFolder?.let { notesFoldersViewModel?.remove(it.treeUri) }
                        panelFolder = null
                    },
                ),
            )
        }

        // Box wrapper so the "Saved" message can stack ON TOP of the content as a true
        // overlay. (If the message lived in the Column below, its fillMaxSize would steal
        // the weight(1f) content's height and make everything vanish while it showed.)
        Box(modifier = Modifier.fillMaxSize().edgeSwipeReveal(readingBarsOn) { readingBars.onEdgeSwipe() }) {
            PanelScaffold(
                enabled = filePanelEnabled && !showSettings && !showLicenses,
                panel = filePanelPane,
                panelShown = panelShown,
                documentOpen = documentOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .background(mdColors().primaryBackground)
                    // Full-screen reading: no bar room at all, also while a swiped-in bar overlays the text.
                    .then(if (readingBarsOn) Modifier else Modifier.systemBarsPadding())
                    // A top camera hole is no longer covered by the status bar's room: keep text out of it.
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(
                            if (readingBarsOn) {
                                WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                            } else {
                                WindowInsetsSides.Horizontal
                            },
                        ),
                    ),
            ) { columnModifier, panelLayout ->
                Column(modifier = columnModifier) {
                    // Persistent stranded-WAL-slot indicator (escape hatch): shows on every screen
                    // (welcome + document) whenever recovery files await action, and opens the dialog
                    // on tap. The dialog itself (auto-popped on a cold launcher start, else opened
                    // from here) lives at the Box level below.
                    if (strandedSlots.value.isNotEmpty() || orphanDrafts.value.isNotEmpty()) {
                        StrandedSlotIndicator(
                            count = strandedSlots.value.size + orphanDrafts.value.size,
                            onClick = { viewModel.showStrandedDialog() },
                        )
                    }
                    // Toolbar only when a file is open — the welcome screen has its own Open
                    // action, so toggle/save/close would be no-ops there. Files covers it (M-162b).
                    // S8-A144 T10: with the panel on, Settings and Licenses are full screen: no document bar over them.
                    if (currentDocument.value != null && !showFiles && !fullScreenModal) {
                        if (!readingBarsOn) toolbar()

                        // Transient (read-only "Open with") banner: opened from another app, no
                        // persisted write grant → won't stay in Recents and can't save in place. Tapping
                        // it (or Save) routes to "Save a copy". Informational, never auto-pops the picker.
                        // S8-A210: the app's own copy says so for as long as it is open, above any other line.
                        val savedCopy = currentDocument.value?.savedCopy
                        if (savedCopy != null) {
                            SavedCopyBanner(savedCopy.savedAt, enabled = !writeInFlight.value, onClick = launchSaveAs)
                        }
                        // NEW-12: a file that is not UTF-8 gets the same banner with its own reason, which
                        // takes precedence — it is the one that says why saving in place would harm the file.
                        if (currentDocument.value?.notUtf8 == true) {
                            TransientBanner(
                                text = stringResource(R.string.main_banner_not_utf8),
                                enabled = !writeInFlight.value, // M-149: the CLAIM, never FileLoadState.Saving
                                onClick = { launchSaveAs() },
                            )
                        } else if (savedCopy == null && transient.value && !transientNoticeClosed.value) {
                            TransientBanner(
                                enabled = !writeInFlight.value, // M-149: the CLAIM, never FileLoadState.Saving
                                onClick = { saveReadOnly() },
                                onClose = { viewModel.closeTransientNotice() },
                            )
                        }

                        // S8-A46: the file changed on another device soon after it was opened. Reload
                        // never drops unsaved edits without asking.
                        if (changedOutside.value) {
                            ChangedFileBanner(
                                hasEdits = currentDocument.value?.dirty == true,
                                enabled = !writeInFlight.value,
                                onReload = {
                                    val hasEdits = currentDocument.value?.dirty == true
                                    // Asked first with edits; without, a keystroke during the read is still kept.
                                    if (hasEdits) showReloadConfirm = true else viewModel.reloadChangedFile(false)
                                },
                                onKeepMine = { viewModel.keepMyVersion() },
                            )
                        }
                        // S8-A90: reloaded by itself, or deleted, by another app. The text stays either way.
                        if (updatedOutside.value) {
                            TransientBanner(
                                text = stringResource(R.string.main_notice_updated),
                                onClick = { viewModel.closeUpdatedNotice() },
                                onClose = { viewModel.closeUpdatedNotice() },
                            )
                        }
                        if (goneOutside.value) {
                            TransientBanner(
                                text = stringResource(R.string.main_notice_deleted),
                                onClick = { viewModel.closeGoneNotice() },
                                onClose = { viewModel.closeGoneNotice() },
                            )
                        }

                        // M-93: why the note's pictures are missing, once per folder. Reader only.
                        val folderBanner = imageFolder?.value?.banner
                        if (folderBanner != null && mode.value == ViewMode.READER) {
                            ImageFolderBannerView(
                                banner = folderBanner,
                                onAllow = { imageFolderViewModel?.requestFolderAccess() },
                                onDismiss = { imageFolderViewModel?.dismissBanner() },
                            )
                        }

                        // M-179: a document the reader cannot format is shown as plain text — say so,
                        // rather than let it look like the Markdown was lost.
                        val plainNotice = plainFallbackNoticeText((readerModel.value as? ReaderModel.Plain)?.reason)
                        if (mode.value == ViewMode.READER && plainNotice != null) {
                            PlainFallbackNotice(stringResource(plainNotice))
                        }
                        // M-154: editor mode on a document too large to edit keeps the reader — say why.
                        val tooLargeToEdit = currentDocument.value?.editorSupport == EditorSupport.READ_ONLY
                        if (mode.value == ViewMode.EDITOR && tooLargeToEdit) EditorReadOnlyNotice()

                        // Conditionally render search bar when visible (works in both Reader and Editor modes)
                        if (searchVisible.value) {
                            SearchBar(
                                query = searchQuery.value,
                                onQueryChange = { viewModel.updateSearchQuery(it) },
                                matchCount = searchMatches.value.size,
                                matchCountCapped = searchMatches.value.capped,
                                currentIndex = currentMatchIndex.value,
                                onPrevious = { viewModel.previousMatch() },
                                onNext = { viewModel.nextMatch() },
                                onClose = { viewModel.setSearchVisible(false) },
                                focusRequestKey = searchFocusRequest,
                            )
                        }
                    }

                    // Settings screen (full-screen modal)
                    if (showSettings) {
                        // The Language row follows a change made in system settings (App languages).
                        LifecycleResumeEffect(Unit) {
                            viewModel.refreshAppLanguage()
                            onPauseOrDispose {}
                        }
                        SettingsScreen(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            fontSetId = fontSetId.value,
                            onFontSetSelected = { viewModel.setFontSet(it) },
                            previewFontScale = previewFontScale.value,
                            onPreviewFontScaleChanged = { viewModel.setPreviewFontScale(it) },
                            // S8-A159: only where the reader has a text column to size.
                            showReadingWidth = readingWidthAvailableFor(
                                filePanelEnabled,
                                configuration.smallestScreenWidthDp,
                            ),
                            readingWidth = readingWidth.value,
                            onReadingWidthSelected = { viewModel.setReadingWidth(it) },
                            editorFontScale = editorFontScale.value,
                            onEditorFontScaleChanged = { viewModel.setEditorFontScale(it) },
                            lineNumbersEnabled = lineNumbersEnabled.value,
                            onLineNumbersChanged = { viewModel.setLineNumbersEnabled(it) },
                            openInEditMode = openInEditMode.value,
                            onOpenInEditModeChanged = { viewModel.setOpenInEditMode(it) },
                            wrapCodeLines = wrapCodeLines.value,
                            onWrapCodeLinesChanged = { viewModel.setWrapCodeLines(it) },
                            codeLigatures = codeLigatures.value,
                            onCodeLigaturesChanged = { viewModel.setCodeLigatures(it) },
                            formattingBarEnabled = formattingBarEnabled.value,
                            onFormattingBarChanged = { viewModel.setFormattingBarEnabled(it) },
                            fullScreenReading = fullScreenReading.value,
                            onFullScreenReadingChanged = { viewModel.setFullScreenReading(it) },
                            themeMode = themeMode.value,
                            onThemeSelected = { viewModel.setThemeMode(it) },
                            followSystemTheme = followSystemTheme.value,
                            onFollowSystemThemeSelected = { viewModel.setFollowSystemTheme() },
                            nightTheme = nightTheme.value,
                            onNightThemeSelected = { viewModel.setNightTheme(it) },
                            confirmExit = confirmExit.value,
                            onConfirmExitChanged = { viewModel.setConfirmExit(it) },
                            pdfColors = pdfColors.value,
                            onPdfColorsSelected = { viewModel.setPdfColors(it) },
                            pdfMargins = pdfMargins.value,
                            onPdfMarginsSelected = { viewModel.setPdfMargins(it) },
                            showStartTab = filePanelEnabled,
                            startTab = startTab.value ?: StartTab.RECENT,
                            onStartTabSelected = { viewModel.setStartTab(it) },
                            keepCopies = viewModel.keepCopies.collectAsStateWithLifecycle().value,
                            hasSavedCopies = recentFiles.value.any { it.hasCopy },
                            onKeepCopiesChanged = { viewModel.setKeepCopies(it) },
                            appLanguage = AppLanguage.fromTag(appLanguageTag.value),
                            onAppLanguageSelected = { viewModel.setAppLanguage(it.tag) },
                            appVersion = aboutVersion,
                            showRateCard = isPlayInstall.value,
                            onRate = { openStoreListing(context) },
                            onEmailUs = { openEmailUs(context) },
                            onReportIssue = { openIssueReport(context) },
                            onClose = { showSettings = false },
                            // Close Settings as we open Licenses — the modal blocks are checked
                            // showSettings-first, so leaving it true would keep Settings on top.
                            onOpenLicenses = {
                                showSettings = false
                                showLicenses = true
                            },
                        )
                    } else if (showLicenses) {
                        LicensesScreen(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            // Back from Licenses returns to Settings (where the user came from).
                            onClose = {
                                showLicenses = false
                                showSettings = true
                            },
                        )
                    } else if (showFiles && !panelBeside && notesFoldersViewModel != null) {
                        FilesRoute(
                            viewModel = notesFoldersViewModel,
                            openDocumentUri = currentDocument.value?.uri,
                            // The usual open: a document with unsaved edits asks first.
                            onOpenNote = { uri ->
                                filesReturn.picked(uri)
                                viewModel.loadFile(uri)
                                showFiles = false
                            },
                            onClose = { showFiles = false },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    } else {
                        // Main content area — weight(1f) gives it exactly the space BELOW the toolbar.
                        // clipToBounds() is essential: the preview hosts a RecyclerView via AndroidView, and
                        // interop views can paint outside their layout bounds (here, up over the toolbar).
                        // Clipping confines that draw to this box so content never overlaps the toolbar/search bar.
                        // M-309: with a document open the box is the Reader or Editor pane; with none, Welcome
                        // names itself.
                        val paneModifier = currentDocument.value?.let { doc ->
                            val paneName = documentPaneTitle(context, mode.value, doc.editorSupport, doc.displayName)
                            Modifier.semantics { paneTitle = paneName }
                        } ?: Modifier
                        Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds().then(paneModifier)) {
                            if (currentDocument.value == null && filePanelEnabled) {
                                // S8-A139: the file panel (no file open), flag on. S8-A144 T10: with two panes it
                                // stands at the left; S8-A154: this pane then says how to start.
                                if (panelLayout == PanelLayout.ONE_PANE) {
                                    filePanelPane(Modifier.fillMaxSize())
                                } else {
                                    ReadingPaneEmpty()
                                }
                            } else if (currentDocument.value == null) {
                                // Welcome screen (no file open)
                                WelcomeScreen(
                                    modifier = Modifier.fillMaxSize(),
                                    recentFiles = recentFiles.value,
                                    // M-115: a restore is in flight and will emit its document over
                                    // anything created or opened meanwhile.
                                    isLoading = fileLoadState.value is FileLoadState.Loading,
                                    // M-126: a failed open is otherwise invisible here. Null unless
                                    // the failure actually left the user on this screen.
                                    loadErrorMessage =
                                    stringResource(R.string.main_load_failed).takeIf { loadFailedWithNoDocument.value },
                                    notReopenedMessage =
                                    stringResource(R.string.welcome_last_file_not_reopened)
                                        .takeIf { lastFileNotReopened.value },
                                    onOpenFile = {
                                        // Default: soft-filter the picker to text/Markdown so document
                                        // files surface and binaries (PNG/PDF) don't. Providers that
                                        // mislabel .md as application/octet-stream are served by the
                                        // "Browse all files" fallback below (onOpenAnyFile).
                                        filePickerLauncher.launchPicker(
                                            context,
                                            arrayOf("text/markdown", "text/plain", "text/*"),
                                        )
                                    },
                                    // M-91: a blank document straight in the editor. No picker here
                                    // on purpose — it gets a file from Save-As when the writer wants
                                    // one, which is the whole point of the request.
                                    onCreateFile = { viewModel.newDocument() },
                                    onOpenAnyFile = {
                                        // Show-all fallback for a mislabeled .md (octet-stream/etc.).
                                        // Uses the no-MIME-filter contract so every file is selectable;
                                        // same read-only load path — opening never writes to the file.
                                        openAnyFileLauncher.launchPicker(context, Unit)
                                    },
                                    onOpenRecent = { uri -> viewModel.openRecent(uri) },
                                    onRemoveRecent = { uri -> viewModel.removeRecent(uri) },
                                    onFindFileAgain = fileFinder,
                                    onClearRecents = { viewModel.clearRecents() },
                                    onOpenSettings = { showSettings = true },
                                    showRatingCard = ratingCardVisible.value,
                                    onRatingNotNow = { prompts.dismissRatingCard() },
                                    showUpdateNote = updateNoteVisible.value,
                                    onDismissUpdateNote = { prompts.dismissUpdateNote() },
                                    onRatingRate = {
                                        openStoreListing(context)
                                        prompts.dismissRatingCard()
                                    },
                                    onOpenFiles = { if (notesFoldersViewModel != null) showFiles = true },
                                )
                            } else {
                                // File is open: show preview or editor based on mode
                                // Scroll position and edits preserved across mode toggles
                                // M-154: a document too large to edit stays in the reader in editor mode.
                                val editorSupport = currentDocument.value!!.editorSupport
                                when (shownViewMode(mode.value, editorSupport)) {
                                    ViewMode.READER -> {
                                        // Preview mode (block-level RecyclerView). Restores scroll
                                        // from previewScroll and reports changes via callback.
                                        // imePadding so the open search keyboard insets the preview
                                        // (like the editor already does) — otherwise a scrolled-to
                                        // search match near the document end is painted correctly but
                                        // hidden behind the keyboard with no room to scroll above it.
                                        MarkdownPreview(
                                            modifier = Modifier.fillMaxSize().imePadding(),
                                            model = readerModel.value?.takeIf {
                                                it.content === currentDocument.value!!.content
                                            },
                                            renderer = renderer,
                                            fontScale = previewFontScale.value,
                                            fontSet = fontSet,
                                            // S8-A144 T10, S8-A159: a tablet reads a column of the chosen width.
                                            maxTextWidthDp = readerTextWidthDpFor(
                                                filePanelEnabled,
                                                configuration.smallestScreenWidthDp,
                                                readingWidth.value,
                                            ),
                                            mermaidRenderer = mermaidRenderer,
                                            wrapCodeLines = wrapCodeLines.value,
                                            codeLigatures = drawsCodeLigatures,
                                            // S8-A180: read when the reader comes on screen and for
                                            // each document or file, as the reader itself does. Not
                                            // collected: the reader reports its place on every frame of a
                                            // scroll, and that composed this screen again each time.
                                            scrollPosition = remember(
                                                currentDocument.value!!.uri,
                                                currentDocument.value!!.id,
                                            ) { viewModel.previewScroll.value },
                                            onScrollChanged = { position ->
                                                viewModel.updatePreviewScroll(position)
                                            },
                                            // Pinch-to-zoom commits the new preview scale through the
                                            // same setting the Settings A−/A+ slider writes (stays in sync).
                                            onFontScaleChange = { viewModel.setPreviewFontScale(it) },
                                            searchMatches = searchMatches.value,
                                            currentMatchIndex = currentMatchIndex.value,
                                            jumpPosition = headingJump.value?.position ?: -1,
                                            jumpSeq = headingJump.value?.seq ?: 0,
                                            onJumpHandled = { viewModel.onHeadingJumpHandled(it) },
                                            caretRevealBlock = caretReveal.value?.blockIndex ?: -1,
                                            caretRevealSeq = caretReveal.value?.seq ?: 0,
                                            onCaretRevealHandled = { viewModel.onCaretRevealHandled(it) },
                                            onReaderMoved = {
                                                readingBars.onReaderScrolled()
                                                viewModel.onReaderMoved()
                                            },
                                            onReaderMiddleChanged = viewModel::updateReaderMiddle,
                                            imeVisible = WindowInsets.isImeVisible,
                                            documentUri = currentDocument.value!!.uri,
                                            documentKey = currentDocument.value!!.id,
                                            imageAccessKey = imageFolder?.value?.accessKey.orEmpty(),
                                            onImageTap = { imageFolderViewModel?.requestFolderAccess() },
                                            onNoteLink = { destination ->
                                                // Inside an added folder only; otherwise today's behaviour.
                                                val uri = currentDocument.value?.uri
                                                uri != null && noteLinksViewModel?.follow(uri, destination) == true
                                            },
                                            landOn = linkLanding?.value
                                                ?.takeIf { it.uri == currentDocument.value!!.uri }
                                                ?.let { it.heading.orEmpty() },
                                            onLanded = { noteLinksViewModel?.onLanded() },
                                            openFile = openFileLine(
                                                currentDocument.value!!.displayName,
                                                currentDocument.value!!.uri,
                                                noteFolderPath?.value,
                                                unsaved = currentDocument.value!!.dirty,
                                            ),
                                        )
                                    }
                                    ViewMode.EDITOR -> {
                                        // Editor mode: editable source with line numbers + One Dark highlighting.
                                        // Restores scroll from editorScroll.
                                        // key(id), not key(uri): the document's id survives Save-As (the
                                        // slot adopts the new location onto the same id), so the editor and
                                        // its undo history survive it too (M-23), including a new document's
                                        // first Save-As, where the uri goes null → real (M-112). Re-keying
                                        // rebuilds the node, whose factory setText()s a new Content and drops
                                        // the undo stack. A different document has a different id and still
                                        // gets a freshly seeded editor.
                                        key(currentDocument.value!!.id) {
                                            // The document this editor was composed for. Its edits and caret
                                            // moves carry this id, so one still arriving after another document
                                            // was published is dropped, not written into it.
                                            val editedDocument = currentDocument.value!!.id
                                            // TalkBack names the editor after the open file (M-265).
                                            val editorFileName = currentDocument.value?.displayName.orEmpty()
                                            androidx.compose.runtime.LaunchedEffect(editorFileName) {
                                                soraCodeEditor.fileName = editorFileName
                                            }
                                            MarkdownEditor(
                                                modifier = Modifier.fillMaxSize(),
                                                content = currentDocument.value!!.content,
                                                onContentChange = { newContent ->
                                                    // Update ViewModel: marks content dirty, flows to UI
                                                    viewModel.updateContent(editedDocument, newContent)
                                                },
                                                lineNumbersEnabled = lineNumbersEnabled.value,
                                                fontScale = editorFontScale.value,
                                                fontSet = fontSet,
                                                codeLigatures = drawsCodeLigatures,
                                                themeMode = shownTheme,
                                                plainText = plainToggleAvailable.value,
                                                scrollPosition = editorScroll.value,
                                                onScrollChanged = { position ->
                                                    viewModel.updateEditorScroll(position)
                                                },
                                                initialCursor = editorCursor.value,
                                                documentId = editedDocument,
                                                onCursorChange = { offset ->
                                                    viewModel.updateEditorCursor(editedDocument, offset)
                                                },
                                                codeEditorInstance = soraCodeEditor,
                                                onUndo = { soraCodeEditor.undo() },
                                                onRedo = { soraCodeEditor.redo() },
                                                undoRedo = undoRedo.value,
                                                formattingBarEnabled = formattingBarEnabled.value,
                                                syntaxHighlighting = editorSupport == EditorSupport.HIGHLIGHTED,
                                                openFile = openFileLine(
                                                    editorFileName,
                                                    currentDocument.value?.uri,
                                                    noteFolderPath?.value,
                                                    unsaved = currentDocument.value?.dirty == true,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Unsaved-changes guard. Closing a dirty file asks to Save or Discard
                    // rather than silently dropping edits. Save-then-close happens in one VM
                    // coroutine; a failed save keeps the file open and surfaces the error
                    // (Safeguard 1: never lose the user's content).
                    if (showCloseConfirm) {
                        AlertDialog(
                            onDismissRequest = {
                                showCloseConfirm = false
                                returnAfterClose = false
                            },
                            containerColor = mdColors().secondarySurface,
                            titleContentColor = mdColors().primaryText,
                            textContentColor = mdColors().secondaryText,
                            title = { Text(stringResource(R.string.main_dialog_unsaved_title)) },
                            text = { Text(stringResource(R.string.main_dialog_unsaved_close_text)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    showCloseConfirm = false
                                    // Neither a transient doc nor a never-saved one (M-91) can save
                                    // in place → route to Save-As (adopts a persistable location; the
                                    // user can then close it normally). Otherwise the atomic
                                    // save-then-close. Without the unsaved case here, tapping Save on
                                    // the close prompt for a brand-new document would close it and
                                    // DISCARD the text (Safeguard 1).
                                    if (savesOnlyAsCopy()) {
                                        returnAfterClose = false // the copy stays open; Back decides again
                                        launchSaveAs()
                                    } else {
                                        viewModel.saveAndClose()
                                    }
                                }) {
                                    Text(stringResource(R.string.main_action_save), color = mdColors().primaryText)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    showCloseConfirm = false
                                    viewModel.discardAndClose() // the user chose to lose the edits
                                }) {
                                    Text(stringResource(R.string.main_action_discard), color = mdColors().secondaryText)
                                }
                            },
                        )
                    }

                    // S8-A46: Reload over unsaved edits, only once the user agrees to lose them.
                    if (showEditChoice) {
                        EditChoiceDialog(
                            onAllowEditing = {
                                showEditChoice = false
                                showAllowEditing = true
                            },
                            onSaveCopy = {
                                showEditChoice = false
                                launchSaveAs()
                            },
                            onDismiss = { showEditChoice = false },
                        )
                    }
                    if (showAllowEditing) {
                        AllowEditingDialog(
                            onContinue = {
                                showAllowEditing = false
                                launchAllowEditing()
                            },
                            onDismiss = { showAllowEditing = false },
                        )
                    }
                    if (showNotSameFile) {
                        NotSameFileDialog(
                            onPickAgain = {
                                showNotSameFile = false
                                launchAllowEditing()
                            },
                            onDismiss = { showNotSameFile = false },
                        )
                    }

                    // S8-A90: any in-place Save (toolbar, close prompt, open-another prompt) of a file another
                    // app changed asks first; Overwrite runs that same Save, confirmed.
                    overwriteQuestion.value?.let { save ->
                        OverwriteChangedFileDialog(
                            onSaveACopy = {
                                viewModel.dismissOverwriteQuestion()
                                launchSaveAs()
                            },
                            onOverwrite = {
                                viewModel.dismissOverwriteQuestion()
                                when (save) {
                                    OverwriteFor.SAVE -> viewModel.saveFile(overwriteConfirmed = true)
                                    OverwriteFor.CLOSE -> viewModel.saveAndClose(overwriteConfirmed = true)
                                    OverwriteFor.OPEN_PENDING -> viewModel.saveAndOpenPending(overwriteConfirmed = true)
                                }
                            },
                            onDismiss = { viewModel.dismissOverwriteQuestion() },
                        )
                    }

                    if (showReloadConfirm) {
                        AlertDialog(
                            onDismissRequest = { showReloadConfirm = false },
                            containerColor = mdColors().secondarySurface,
                            titleContentColor = mdColors().primaryText,
                            textContentColor = mdColors().secondaryText,
                            title = { Text(stringResource(R.string.main_dialog_reload_title)) },
                            text = { Text(stringResource(R.string.main_dialog_reload_text)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    showReloadConfirm = false
                                    viewModel.reloadChangedFile(discardEdits = true) // the user chose to lose the edits
                                }) {
                                    Text(stringResource(R.string.main_action_reload), color = mdColors().primaryText)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showReloadConfirm = false }) {
                                    Text(
                                        stringResource(R.string.main_dialog_reload_cancel),
                                        color = mdColors().secondaryText,
                                    )
                                }
                            },
                        )
                    }

                    // Warm-intent open while the current file has unsaved edits. Same
                    // Save/Discard guard as Close, so switching files can't silently drop edits.
                    // Shared text asks the same question with the same words: it opens as a new file.
                    if (opensPending) {
                        AlertDialog(
                            onDismissRequest = {
                                filesReturn.forget()
                                viewModel.cancelPendingOpen()
                                noteLinksViewModel?.cancelPending()
                            },
                            containerColor = mdColors().secondarySurface,
                            titleContentColor = mdColors().primaryText,
                            textContentColor = mdColors().secondaryText,
                            title = { Text(stringResource(R.string.main_dialog_unsaved_title)) },
                            text = { Text(stringResource(R.string.main_dialog_unsaved_open_text)) },
                            confirmButton = {
                                // Neither a transient doc nor a never-saved one (M-91) can save in
                                // place → route to Save-As (adopts a persistable location); the prompt
                                // stays up so a second Save (now clean) proceeds to open the pending
                                // file. Otherwise the atomic save-then-open.
                                TextButton(onClick = {
                                    if (savesOnlyAsCopy()) {
                                        launchSaveAs()
                                    } else {
                                        viewModel.saveAndOpenPending()
                                    }
                                }) {
                                    Text(stringResource(R.string.main_action_save), color = mdColors().primaryText)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { viewModel.discardAndOpenPending() }) {
                                    Text(stringResource(R.string.main_action_discard), color = mdColors().secondaryText)
                                }
                            },
                        )
                    }

                    // S8-A177 (#51): the Statistics dialog. Nothing is drawn for the first 300 ms of a
                    // count, so a small file opens with its numbers and a large one says "Counting…".
                    statistics.value?.takeIf { it.stats != null || it.counting }?.let { shown ->
                        StatisticsDialog(stats = shown.stats, onDismiss = { viewModel.dismissStatistics() })
                    }

                    // Stranded-WAL-slot dialog (escape hatch): lists 1..N stranded slots, each with its
                    // own "Save a copy" (rescue raw bytes to a new file) and "Discard". Auto-popped on a
                    // cold launcher start with slots; otherwise opened from the persistent indicator.
                    // Closes itself when the last slot is rescued/discarded (list goes empty). Never
                    // auto-discards — dismiss leaves every slot intact.
                    val anyToRecover = strandedSlots.value.isNotEmpty() || orphanDrafts.value.isNotEmpty()
                    if (strandedDialogVisible.value && anyToRecover) {
                        StrandedSlotsDialog(
                            slots = strandedSlots.value,
                            onRescue = { slot -> launchRescue(slot) },
                            onDiscard = { slot -> viewModel.discardStrandedSlot(slot.key) },
                            onDismiss = { viewModel.dismissStrandedDialog() },
                            orphans = orphanDrafts.value,
                            onRescueOrphan = { orphan -> launchOrphanCopy(orphan.uri, orphan.displayName) },
                            onDiscardOrphan = { orphan -> viewModel.discardOrphanDraft(orphan.uri) },
                        )
                    } else {
                        // Unsaved edits kept from before the app was ended. Modal on purpose: typing
                        // under it would start replacing the very text it asks about. One dialog at a
                        // time, so the stranded-slot one above goes first.
                        // S8-A178: a note with no file asks the same, after the open file's own question.
                        val fileOffer = recoveryOffer.value
                        (fileOffer ?: newNoteOffer.value)?.let { offer ->
                            val context = LocalContext.current
                            DraftRecoveryDialog(
                                info = remember(offer) {
                                    DraftDialogInfo(
                                        offer.displayName,
                                        draftTime(context, offer.savedAt),
                                        offer.diskChanged,
                                    )
                                },
                                onRestore = {
                                    if (fileOffer != null) viewModel.restoreDraft() else viewModel.restoreNewNote(offer)
                                },
                                onSaveCopy = {
                                    if (fileOffer != null) {
                                        launchDraftCopy(offer)
                                    } else {
                                        launchOrphanCopy(offer.uri, offer.displayName)
                                    }
                                },
                                onDiscard = {
                                    if (fileOffer != null) viewModel.discardDraft() else viewModel.discardNewNote(offer)
                                },
                            )
                        }
                    }
                }
            }
            // Full-screen reading: a swiped-in top bar overlays the text, so nothing moves under the
            // reader's eyes. It sits below the status bar the system just drew.
            if (readingBarsOn && readingBars.revealed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        // S8-A144 T10: beside the panel, the bar stays in the document's pane, which starts after
                        // a start-side cutout, the panel and the divider.
                        .then(
                            if (panelBeside) {
                                Modifier
                                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                                    .padding(start = PANEL_PANE_WIDTH + 1.dp)
                            } else {
                                Modifier
                            },
                        )
                        .background(mdColors().primaryBackground)
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .restartsRevealOnTouch(readingBars),
                ) { toolbar() }
            }

            // Transient centered save-status message. Lives at the Box level (sibling of the
            // Column above) so it overlays the content instead of displacing it. Accent
            // background on success, red on failure — clearly visible over the editor.
            AnimatedVisibility(
                visible = statusToastVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Text(
                    text = statusToastText,
                    color = if (statusToastError) mdColors().onError else mdColors().onAccent,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .background(
                            if (statusToastError) mdColors().error else mdColors().accent,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                        .then(
                            if (statusToastAnnounced) {
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        }
    }
}

/**
 * Banner shown below the toolbar when the open document is transient — opened read-only via
 * "Open with", so it holds no persisted write grant: it can't be saved in place. A calm strip: the
 * secondary surface with primary text and an accent info icon, so it informs rather than alarms; the
 * trailing "…" signals it's tappable. Tapping the text (like the Save button and the overflow
 * "Save a copy") launches Save-As; it never auto-pops the picker (deliberate UX decision). Colours
 * come only from the token layer (Safeguard 4).
 *
 * [onClose] adds a close button at the end (48 dp target); null leaves it out. The same banner, with
 * its own [text] and no [onClose], marks a document read from a file that is not UTF-8 (NEW-12): that
 * one explains why saving in place is refused, so it cannot be dismissed.
 */
@Composable
internal fun TransientBanner(
    onClick: () -> Unit,
    enabled: Boolean = true,
    text: String = stringResource(R.string.main_banner_transient),
    onClose: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val c = mdColors()
    // Dim the icon + text while disabled (a save is in flight) so the temporarily-inert banner
    // reads as deactivated rather than a live tap target.
    val dim = if (enabled) 1f else TRANSIENT_BANNER_DISABLED_ALPHA
    Column(modifier = Modifier.fillMaxWidth().background(c.border)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(c.secondarySurface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = enabled, onClickLabel = onClickLabel, onClick = onClick)
                    .padding(start = 12.dp, end = if (onClose == null) 12.dp else 0.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = c.accent.copy(alpha = dim),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(text = text, color = c.primaryText.copy(alpha = dim), fontSize = 13.sp)
            }
            if (onClose != null) {
                ButtonName(stringResource(R.string.main_banner_close)) {
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.main_banner_close),
                            tint = c.secondaryText,
                        )
                    }
                }
            }
        }
        // The 1 dp line under the strip, in the border token.
        Spacer(Modifier.height(1.dp))
    }
}

private const val TRANSIENT_BANNER_DISABLED_ALPHA = 0.5f

/**
 * The mode the open document is SHOWN in: a document too large to edit (M-154) stays in the reader
 * when the mode is Editor.
 */
internal fun shownViewMode(mode: ViewMode, editorSupport: EditorSupport): ViewMode =
    if (editorSupport == EditorSupport.READ_ONLY) ViewMode.READER else mode

/** M-309: the pane title TalkBack speaks as a document opens or switches mode, e.g. "Reader, notes.md". */
internal fun documentPaneTitle(
    context: Context,
    mode: ViewMode,
    editorSupport: EditorSupport,
    displayName: String,
): String {
    val shown = context.getString(
        if (shownViewMode(mode, editorSupport) == ViewMode.READER) {
            R.string.main_pane_reader
        } else {
            R.string.main_pane_editor
        },
    )
    return context.getString(R.string.main_pane_title, shown, displayName)
}

/**
 * The notice for a document the reader shows as plain text for [reason] (M-179), or null for none: the
 * user's own plain view, and a document nested too deeply to render (NEW-11, silent as it always was).
 */
@StringRes
internal fun plainFallbackNoticeText(reason: PlainReason?): Int? = when (reason) {
    PlainReason.TOO_LARGE -> R.string.main_plain_notice_too_large
    PlainReason.UNRENDERABLE -> R.string.main_plain_notice_unrenderable
    PlainReason.PLAIN_TEXT, PlainReason.TOO_DEEP, null -> null
}

/** Why the reader shows a Markdown document as plain text (M-179). Informational; token colours only. */
@Composable
private fun PlainFallbackNotice(text: String) {
    val c = mdColors()
    Text(
        text = text,
        color = c.secondaryText,
        fontSize = 13.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(c.secondarySurface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Why editor mode shows the reader: the document is too large to edit (M-154). Token colours only. */
@Composable
private fun EditorReadOnlyNotice() {
    val c = mdColors()
    Text(
        text = stringResource(R.string.main_editor_too_large),
        color = c.secondaryText,
        fontSize = 13.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(c.secondarySurface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * Persistent bar shown on every screen while stranded WAL slots exist (the escape hatch) — saves
 * that couldn't reach their original location and need the user to save a copy or discard. Tapping it
 * opens the recovery dialog. Uses the error token so it's clearly distinct from the accent transient
 * banner (Safeguard 4 — colours only from the token layer). Content is never at risk; this just makes
 * the otherwise-silent stranded state actionable.
 */
@Composable
private fun StrandedSlotIndicator(count: Int, onClick: () -> Unit) {
    val c = mdColors()
    val label = pluralStringResource(R.plurals.main_recovered_files_to_save, count, count)
    Text(
        text = label,
        color = c.onError,
        fontSize = 13.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(c.error)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * The "Recover unsaved files" dialog, extracted from [MainScreen] unchanged so it can be
 * screenshot-tested (M-221). Each slot's name is one line, shortened in the middle when it does
 * not fit.
 */
@Suppress("LongParameterList") // Slots and orphan drafts are two lists with two callbacks each, plus dismiss.
@Composable
internal fun StrandedSlotsDialog(
    slots: List<StrandedSlot>,
    onRescue: (StrandedSlot) -> Unit,
    onDiscard: (StrandedSlot) -> Unit,
    onDismiss: () -> Unit,
    orphans: List<OrphanDraft> = emptyList(),
    onRescueOrphan: (OrphanDraft) -> Unit = {},
    onDiscardOrphan: (OrphanDraft) -> Unit = {},
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = mdColors().secondarySurface,
        titleContentColor = mdColors().primaryText,
        textContentColor = mdColors().secondaryText,
        title = { Text(stringResource(R.string.main_recover_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (slots.isNotEmpty()) {
                    Text(stringResource(R.string.main_recover_text))
                    Spacer(modifier = Modifier.height(12.dp))
                }
                slots.forEach { slot ->
                    RecoverRow(slot.displayName, null, { onRescue(slot) }, { onDiscard(slot) })
                }
                if (orphans.isNotEmpty()) {
                    Text(stringResource(R.string.main_recover_orphans_text))
                    Spacer(modifier = Modifier.height(12.dp))
                }
                orphans.forEach { orphan ->
                    RecoverRow(
                        orphan.displayName,
                        draftTime(context, orphan.savedAt),
                        { onRescueOrphan(orphan) },
                        { onDiscardOrphan(orphan) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.main_action_close), color = mdColors().primaryText)
            }
        },
    )
}

/** One entry of the recovery dialog: the name, the time the edits were kept (drafts only), and the two actions. */
@Composable
private fun RecoverRow(name: String, time: String?, onSaveCopy: () -> Unit, onDiscard: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        FileNameText(name = name, color = mdColors().primaryText)
        if (time != null) Text(time, color = mdColors().secondaryText, fontSize = 13.sp)
        Row {
            TextButton(onClick = onSaveCopy) {
                Text(stringResource(R.string.main_action_save_a_copy), color = mdColors().primaryText)
            }
            TextButton(onClick = onDiscard) {
                Text(stringResource(R.string.main_action_discard), color = mdColors().secondaryText)
            }
        }
    }
}
