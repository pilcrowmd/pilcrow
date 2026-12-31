// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.net.Uri
import com.pilcrowmd.domain.model.PdfColors
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.ReadingWidth
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

/** A recently-opened file entry. */
data class RecentFile(val uri: Uri, val displayName: String, val lastOpened: Long)

/**
 * Preview reading position: the adapter [index] of the first visible block plus
 * the [offset] in pixels of that block's top relative to the viewport top (negative when the block
 * is partially scrolled above the fold). Restored via `LinearLayoutManager.scrollToPositionWithOffset`
 * — robust to block heights changing between sessions (async images, font swaps), unlike a single
 * absolute pixel offset.
 */
data class ScrollAnchor(val index: Int = 0, val offset: Int = 0)

/**
 * Abstraction for persistence (preferences, content, etc.).
 * v1 implements local DataStore. vNext hook: cloud sync/multi-device.
 */
interface StorageManager {
    /**
     * Flow of the last opened file URI. Persists across restarts.
     * v1: DataStore. vNext: could sync across devices.
     */
    val lastFileUri: Flow<Uri?>

    /**
     * Flow of the line-numbers-enabled toggle.
     * v1: DataStore. vNext: could sync user preferences.
     */
    val lineNumbersEnabled: Flow<Boolean>

    /**
     * Flow of the "open documents in edit mode" preference. Default: false (open in the reader).
     *
     * When true, opening a document starts it in [com.pilcrowmd.viewmodel.ViewMode.EDITOR]
     * instead of the reader. When false the view mode is left exactly as it was, which preserves
     * the pre-existing behaviour of the mode being sticky within a session.
     */
    val openInEditMode: Flow<Boolean>

    /**
     * Flow of recently-opened files, most-recent first, capped at the manager's `maxRecents`
     * (8, or 30 with the file panel on).
     */
    val recentFiles: Flow<List<RecentFile>>

    /**
     * Persist the last opened file URI.
     */
    suspend fun saveLastFileUri(uri: Uri)

    /**
     * Clear the persisted last-opened file URI so the app does not auto-reopen it
     * (used by Close, for privacy).
     */
    suspend fun clearLastFileUri()

    /**
     * Whether a cold-start restore of [lastFileUri] was begun and has not yet been marked finished.
     * If the process dies in between, the flag is still set on the next start, which is how a
     * remembered file that crashes the app is told apart from one that opened (crash-loop guard).
     */
    suspend fun isRestoreInProgress(): Boolean

    /**
     * Set or clear the restore-in-progress flag. Returns once the write is committed, so a caller
     * that sets it and then reads the remembered file has the flag on disk before the read starts.
     */
    suspend fun setRestoreInProgress(inProgress: Boolean)

    /**
     * Persist the line-numbers toggle state.
     */
    suspend fun setLineNumbersEnabled(enabled: Boolean)

    /** Persist the "open documents in edit mode" preference. */
    suspend fun setOpenInEditMode(enabled: Boolean)

    /** Add (or move to top, updating timestamp) a recent file. Caps the list at `maxRecents`. */
    suspend fun addRecent(file: RecentFile)

    /** Remove a single recent entry. */
    suspend fun removeRecent(uri: Uri)

    /**
     * S8-A197 (#58): what is kept per file goes with each moved file, in one write: its Recent row (same
     * place, same time), its reading position, its own render mode and the pointer to the last file.
     */
    suspend fun moveFiles(moves: List<FileMove>)

    /** Clear the entire recents list. */
    suspend fun clearRecents()

    /**
     * Flow of per-file preview scroll anchors. Persists reading position across restarts.
     */
    val scrollPositions: Flow<Map<Uri, ScrollAnchor>>

    /**
     * Save the preview scroll anchor for a file URI. Only the newest [MAX_SCROLL_POSITIONS] files keep one.
     */
    suspend fun saveScrollPosition(uri: Uri, anchor: ScrollAnchor)

    /**
     * Retrieve the saved preview scroll anchor for a file URI. Returns [ScrollAnchor] (0, 0) — top
     * of the document — if none is stored.
     */
    suspend fun getScrollPosition(uri: Uri): ScrollAnchor

    /**
     * The user's remembered render-mode override for a file URI, or null when none is
     * stored — null means "use the extension default". Overrides are explicit in BOTH directions
     * (a `.txt` toggled to Markdown stores MARKDOWN; toggled back stores PLAIN), so a future
     * default change never silently flips a user's chosen view.
     */
    suspend fun getRenderModeOverride(uri: Uri): RenderMode?

    /** Persist ([mode] non-null) or clear ([mode] null) the render-mode override for a file URI. */
    suspend fun setRenderModeOverride(uri: Uri, mode: RenderMode?)

    /**
     * Flow of font scale multiplier. Default: 1.0f (no scaling). Persists across app restarts.
     *
     * Legacy key. Retained so [previewFontScale]/[editorFontScale] can
     * fall back to it for users upgrading from the single-scale build.
     */
    val fontScale: Flow<Float>

    /**
     * Save the font scale multiplier to storage.
     * Clamped to [0.85, 1.6]; out-of-bounds values are rejected.
     */
    suspend fun saveFontScale(scale: Float)

    /**
     * Flow of the Preview (reader) font scale. Separate from the editor.
     * Falls back to the legacy [fontScale] value when unset (migration).
     */
    val previewFontScale: Flow<Float>

    /** Save the Preview font scale. Clamped to [0.85, 1.6]. */
    suspend fun savePreviewFontScale(scale: Float)

    /**
     * Flow of the Edit (source) font scale. Separate from the preview.
     * Falls back to the legacy [fontScale] value when unset (migration).
     */
    val editorFontScale: Flow<Float>

    /** Save the Edit font scale. Clamped to [0.85, 1.6]. */
    suspend fun saveEditorFontScale(scale: Float)

    /**
     * Flow of the selected font-set id. Default: "source".
     */
    val fontSetId: Flow<String>

    /** Persist the selected font-set id. */
    suspend fun saveFontSetId(id: String)

    /**
     * Flow of the reader's "Wrap long lines in code blocks" setting. Default: false — long lines
     * side-scroll, as they always have (M-134; the default is a public commitment on issue #8).
     */
    val wrapCodeLines: Flow<Boolean>

    /** Persist the code-block wrap setting. */
    suspend fun setWrapCodeLines(enabled: Boolean)

    /**
     * Flow of the "Code ligatures" setting (GitHub #53). Default: true, as the code font has always drawn
     * them. A font without ligatures shows it off whatever is stored here, and the value is kept.
     */
    val codeLigatures: Flow<Boolean>

    /** Persist the code-ligatures setting. */
    suspend fun setCodeLigatures(enabled: Boolean)

    /** Flow of the "PDF colors" setting. Default: light for printing, so nobody's PDF changes unasked. */
    val pdfColors: Flow<PdfColors>

    /** Persist the "PDF colors" setting. */
    suspend fun setPdfColors(colors: PdfColors)

    /** Flow of the "PDF margins" setting. Default: Normal, so nobody's PDF changes unasked (S8-A171). */
    val pdfMargins: Flow<PdfMargins>

    /** Persist the "PDF margins" setting. */
    suspend fun setPdfMargins(margins: PdfMargins)

    /** Flow of the "Start tab" setting. Default: Recent, the tab the app always started on (S8-A171). */
    val startTab: Flow<StartTab>

    /** Persist the "Start tab" setting. */
    suspend fun setStartTab(tab: StartTab)

    /**
     * Flow of whether a tablet held sideways shows the file panel beside the open note: the Files button's
     * last choice there. Default: true (S8-A214).
     */
    val landscapePanelShown: Flow<Boolean>

    /** Persist the Files button's choice for a tablet held sideways. */
    suspend fun setLandscapePanelShown(shown: Boolean)

    /** Flow of the tablet reader's "Reading width" setting. Default: Medium (S8-A159). */
    val readingWidth: Flow<ReadingWidth>

    /** Persist the "Reading width" setting. */
    suspend fun setReadingWidth(width: ReadingWidth)

    /** Flow of the editor's "Show formatting bar" setting. Default: true (M-217). */
    val formattingBarEnabled: Flow<Boolean>

    /** Persist the formatting-bar setting. */
    suspend fun setFormattingBarEnabled(enabled: Boolean)

    /** Flow of the "Full-screen reading" setting. Default: false (S8-A41). */
    val fullScreenReading: Flow<Boolean>

    /** Persist the full-screen reading setting. */
    suspend fun setFullScreenReading(enabled: Boolean)

    /**
     * Flow of the selected theme mode. Default: ThemeMode.DARK (ensures Dark remains default).
     * v1: DataStore. vNext: could sync across devices.
     */
    val themeMode: Flow<ThemeMode>

    /**
     * Persist the selected theme mode as a fixed theme: Follow system is turned off in the same write.
     */
    suspend fun setThemeMode(mode: ThemeMode)

    /** S8-A116: whether the theme follows the system's light/dark setting. Default: false (no change). */
    val followSystemTheme: Flow<Boolean>

    /** Persist the Follow system setting. */
    suspend fun setFollowSystemTheme(enabled: Boolean)

    /** S8-A116: the theme used at night while following the system: Dark (default) or AMOLED. */
    val nightTheme: Flow<ThemeMode>

    /** Persist the night theme; only Dark or AMOLED. */
    suspend fun setNightTheme(mode: ThemeMode)

    /**
     * S8-A210: whether the app keeps a copy of a note another app lent once, so it opens again from Recent.
     * Default: true.
     */
    val keepCopies: Flow<Boolean>

    /** Persist the setting. Off: no copy is saved from then on; `SavedCopies.setKept` also deletes them (S8-A211). */
    suspend fun setKeepCopies(enabled: Boolean)

    /** S8-A120 (#20): at the root, Back must be pressed twice to exit. Default: true (no change). */
    val confirmExit: Flow<Boolean>

    /** Persist the Confirm before exit setting. */
    suspend fun setConfirmExit(enabled: Boolean)

    /**
     * M-93: folders whose "show this note's pictures" banner the user answered with "Not now", by
     * folder key. The reader does not offer the banner for these again; "Tap to show" still works.
     */
    val dismissedImageFolders: Flow<Set<String>>

    /** Remember or forget a "Not now" for [folderKey]. */
    suspend fun setImageFolderDismissed(folderKey: String, dismissed: Boolean)

    /**
     * Documents the user has opened (M-177): every open they start that reaches a loaded document —
     * picker, "Open with", recents, Create. Re-opening a file counts again; a failed load and the
     * cold-start restore do not. Starts at 0, including for users upgrading to 1.0.13.
     */
    val documentsOpened: Flow<Int>

    /** Add one to [documentsOpened]. */
    suspend fun incrementDocumentsOpened()

    /** True once either button on the welcome-screen rating card was tapped; it never shows again (M-177). */
    val ratingCardDismissed: Flow<Boolean>

    /** Hide the welcome-screen rating card for good. */
    suspend fun dismissRatingCard()

    /** When the M-174 update note was last dismissed (epoch millis), or null if never. */
    val updateNoteDismissedAt: Flow<Long?>

    /** Record that the update note was dismissed at [atMillis]; it snoozes from then. */
    suspend fun dismissUpdateNote(atMillis: Long)

    // vNext hooks (not implemented in v1):
    // suspend fun syncPreferences(destination: SyncBackend): Result<Unit>
    // suspend fun uploadContent(uri: Uri, content: String): Result<CloudId>
}
