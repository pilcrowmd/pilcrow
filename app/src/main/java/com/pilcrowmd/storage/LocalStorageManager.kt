// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.preferencesDataStoreFile
import com.pilcrowmd.domain.model.PdfColors
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.ReadingWidth
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

// Top-level (process-singleton) DataStore. DataStore requires exactly one active
// instance per file per process; declaring this inside the class made every
// LocalStorageManager open a second DataStore on the same file, which crashed the
// app on Activity recreation (e.g. device rotation).
//
// The store was renamed (older builds used a different file name); on first access
// [LegacyPrefsRenameMigration] copies any prefs from the old file into this one, so
// upgrading users never lose their settings.
private const val PREFS_NAME = "pilcrow_prefs"
private const val LEGACY_PREFS_NAME = "mdeasyreader_prefs"

// Corrupt prefs degrade to empty defaults instead of throwing. Preferences are read eagerly at
// startup, so an unguarded CorruptionException would crash-loop the app on launch with no escape;
// resetting settings to defaults is the safe failure (Safeguard 3 spirit applied to prefs).
private fun prefsCorruptionHandler() = ReplaceFileCorruptionHandler { emptyPreferences() }

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = PREFS_NAME,
    corruptionHandler = prefsCorruptionHandler(),
    produceMigrations = { context ->
        listOf(LegacyPrefsRenameMigration(context.preferencesDataStoreFile(LEGACY_PREFS_NAME)))
    },
)

/**
 * One-shot, no-loss migration for the preferences-store rename. Copies every preference from the
 * legacy file into the new store (an existing new-store value wins on any shared key), then deletes
 * the legacy file so it runs at most once. Only runs while the legacy file still exists.
 */
internal class LegacyPrefsRenameMigration(private val legacyFile: File) : DataMigration<Preferences> {

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = legacyFile.exists()

    override suspend fun migrate(currentData: Preferences): Preferences {
        // Read the legacy file through a DataStore whose scope we OWN and cancel, so this one-shot
        // migration never abandons a live SupervisorJob/Dispatchers.IO actor that would leak until
        // process death. Nothing else holds the legacy file (production now opens the renamed store),
        // so this transient reader is the only instance on it — safe per DataStore's one-instance rule.
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        return try {
            val legacy = PreferenceDataStoreFactory.create(
                corruptionHandler = prefsCorruptionHandler(),
                scope = scope,
                produceFile = { legacyFile },
            ).data.first()
            mergeLegacyPreferences(legacy, currentData)
        } finally {
            scope.cancel()
        }
    }

    override suspend fun cleanUp() {
        // The legacy prefs are now durably in the new store; drop the old file so we never re-migrate.
        legacyFile.delete()
    }
}

/**
 * Merge [legacy] preferences into [current], keeping [current]'s value on any key both define (the
 * renamed store is authoritative for anything written since the rename). Pure — unit-tested directly.
 */
internal fun mergeLegacyPreferences(legacy: Preferences, current: Preferences): Preferences =
    current.toMutablePreferences().apply {
        legacy.asMap().forEach { (key, value) ->
            @Suppress("UNCHECKED_CAST")
            val typedKey = key as Preferences.Key<Any>
            if (!contains(typedKey)) set(typedKey, value)
        }
    }.toPreferences()

/** The Recent cap of every build without the file panel (S8-A139 T3). */
const val DEFAULT_MAX_RECENTS = 8

/** The Recent cap with the file panel on (spec cofounder/file-panel.md: limit 30). */
const val PANEL_MAX_RECENTS = 30

/** The Recent cap for a build: [PANEL_MAX_RECENTS] with the file panel on, [DEFAULT_MAX_RECENTS] without. */
fun recentCapFor(filePanel: Boolean): Int = if (filePanel) PANEL_MAX_RECENTS else DEFAULT_MAX_RECENTS

/** How many files keep their reading position (S8-A180): the ones read last. */
const val MAX_SCROLL_POSITIONS = 200

/** Last field of a Recent record whose name is percent-encoded; an older record has a time in that place. */
private const val ENCODED_NAME = "e"

/**
 * Local DataStore-based preferences manager.
 * Persists: last-opened file URI, line-numbers toggle, and recent files.
 * vNext hook: could be swapped for a cloud-sync implementation.
 */
class LocalStorageManager(
    context: Context,
    // Injected for testability: production uses the process-singleton above; tests pass an
    // ephemeral, per-test DataStore (temp file) for full isolation. Default keeps call sites simple.
    private val dataStore: DataStore<Preferences> = context.applicationContext.dataStore,
    // How many recent files addRecent keeps (S8-A139 T3). The container passes it; the default is the
    // long-standing cap of 8, which keeps every other call site as it was.
    private val maxRecents: Int = DEFAULT_MAX_RECENTS,
) : StorageManager {

    init {
        require(maxRecents > 0) { "maxRecents must be positive, was $maxRecents" }
    }

    private val lastFileUriKey = stringPreferencesKey("last_file_uri")
    private val restoreInProgressKey = booleanPreferencesKey("restore_in_progress")
    private val lineNumbersEnabledKey = booleanPreferencesKey("line_numbers_enabled")
    private val openInEditModeKey = booleanPreferencesKey("open_in_edit_mode")
    private val recentFilesKey = stringPreferencesKey("recent_files")
    private val scrollPositionsKey = stringPreferencesKey("scroll_positions")
    private val renderModeOverridesKey = stringPreferencesKey("render_mode_overrides")
    private val fontScaleKey = floatPreferencesKey("font_scale") // legacy, pre-split scale
    private val previewFontScaleKey = floatPreferencesKey("preview_font_scale")
    private val editorFontScaleKey = floatPreferencesKey("editor_font_scale")
    private val fontSetIdKey = stringPreferencesKey("font_set_id")
    private val wrapCodeLinesKey = booleanPreferencesKey("wrap_code_lines")
    private val codeLigaturesKey = booleanPreferencesKey("code_ligatures")
    private val fullScreenReadingKey = booleanPreferencesKey("full_screen_reading")
    private val formattingBarEnabledKey = booleanPreferencesKey("formatting_bar_enabled")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val followSystemThemeKey = booleanPreferencesKey("follow_system_theme")
    private val nightThemeKey = stringPreferencesKey("night_theme")
    private val confirmExitKey = booleanPreferencesKey("confirm_exit")
    private val keepCopiesKey = booleanPreferencesKey("keep_copies")
    private val pdfColorsKey = stringPreferencesKey("pdf_colors")
    private val pdfMarginsKey = stringPreferencesKey("pdf_margins")
    private val startTabKey = stringPreferencesKey("start_tab")
    private val landscapePanelShownKey = booleanPreferencesKey("landscape_panel_shown")
    private val readingWidthKey = stringPreferencesKey("reading_width")
    private val dismissedImageFoldersKey = stringSetPreferencesKey("dismissed_image_folders")
    private val documentsOpenedKey = intPreferencesKey("documents_opened")
    private val ratingCardDismissedKey = booleanPreferencesKey("rating_card_dismissed")
    private val updateNoteDismissedAtKey = longPreferencesKey("update_note_dismissed_at")

    // Tab separates fields, newline separates records. Neither occurs in a content URI; a file name
    // can hold both, so Recent percent-encodes it ([encodeRecents]).
    private val fieldSep = "\t"
    private val recordSep = "\n"

    // distinctUntilChanged: DataStore emits the whole Preferences on every write, so without
    // this an unrelated write (scroll position, recents) would re-emit the same URI and could
    // re-trigger a file reload. Only emit when the last-file URI actually changes.
    override val lastFileUri: Flow<Uri?> = dataStore.data.map { prefs ->
        prefs[lastFileUriKey]?.let { Uri.parse(it) }
    }.distinctUntilChanged()

    override val openInEditMode: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[openInEditModeKey] ?: false // Default: OFF - documents open in the reader
    }

    override val lineNumbersEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[lineNumbersEnabledKey] ?: true // Default: enabled
    }

    // Distinct (S8-A165, F-06): DataStore emits on every prefs write, a scroll position included;
    // a list that did not change must not make each collector redo its work.
    override val recentFiles: Flow<List<RecentFile>> = dataStore.data.map { prefs ->
        decodeRecents(prefs[recentFilesKey])
    }.distinctUntilChanged()

    override val scrollPositions: Flow<Map<Uri, ScrollAnchor>> = dataStore.data.map { prefs ->
        decodeScrollPositions(prefs[scrollPositionsKey])
    }

    override val fontScale: Flow<Float> = dataStore.data.map { prefs ->
        prefs[fontScaleKey] ?: 1.0f // Default: no scaling
    }.distinctUntilChanged()

    // Preview/Edit scales fall back to the legacy single scale when unset, so an
    // upgrading user's current size carries over to both until they change one explicitly.
    override val previewFontScale: Flow<Float> = dataStore.data.map { prefs ->
        prefs[previewFontScaleKey] ?: prefs[fontScaleKey] ?: 1.0f
    }.distinctUntilChanged()

    override val editorFontScale: Flow<Float> = dataStore.data.map { prefs ->
        prefs[editorFontScaleKey] ?: prefs[fontScaleKey] ?: 1.0f
    }.distinctUntilChanged()

    override val fontSetId: Flow<String> = dataStore.data.map { prefs ->
        prefs[fontSetIdKey] ?: "source" // Default: Source Serif 4 + JetBrains Mono
    }.distinctUntilChanged()

    override val wrapCodeLines: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[wrapCodeLinesKey] ?: false // Default: OFF — long lines side-scroll (M-134)
    }.distinctUntilChanged()

    override val codeLigatures: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[codeLigaturesKey] ?: true // Default: ON — the code font has always drawn them (GitHub #53)
    }.distinctUntilChanged()

    override val fullScreenReading: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[fullScreenReadingKey] ?: false // Default: OFF (S8-A41)
    }

    override val formattingBarEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[formattingBarEnabledKey] ?: true // Default: ON (M-217)
    }.distinctUntilChanged()

    override val pdfColors: Flow<PdfColors> = dataStore.data.map { prefs ->
        runCatching { PdfColors.valueOf(prefs[pdfColorsKey].orEmpty()) }
            .getOrDefault(PdfColors.LIGHT_FOR_PRINTING) // unset, corrupt or unknown: the default
    }

    override val pdfMargins: Flow<PdfMargins> = dataStore.data.map { prefs ->
        runCatching { PdfMargins.valueOf(prefs[pdfMarginsKey].orEmpty()) }
            .getOrDefault(PdfMargins.NORMAL) // unset, corrupt or unknown: the default
    }

    override val startTab: Flow<StartTab> = dataStore.data.map { prefs ->
        runCatching { StartTab.valueOf(prefs[startTabKey].orEmpty()) }
            .getOrDefault(StartTab.RECENT) // unset, corrupt or unknown: the default
    }

    override val landscapePanelShown: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[landscapePanelShownKey] ?: true // Default: shown, as before S8-A214
    }.distinctUntilChanged()

    override val readingWidth: Flow<ReadingWidth> = dataStore.data.map { prefs ->
        runCatching { ReadingWidth.valueOf(prefs[readingWidthKey].orEmpty()) }
            .getOrDefault(ReadingWidth.MEDIUM) // unset, corrupt or unknown: the default (S8-A159)
    }.distinctUntilChanged()

    override val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        val modeStr = prefs[themeModeKey] ?: "DARK"
        runCatching { ThemeMode.valueOf(modeStr) }
            .getOrDefault(ThemeMode.DARK) // fallback to Dark on corrupt/unknown value
    }.distinctUntilChanged()

    override val followSystemTheme: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[followSystemThemeKey] ?: false
    }.distinctUntilChanged()

    override val nightTheme: Flow<ThemeMode> = dataStore.data.map { prefs ->
        // Light is not a night theme: unset, corrupt or unknown all read as Dark.
        val mode = runCatching { ThemeMode.valueOf(prefs[nightThemeKey] ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        if (mode == ThemeMode.LIGHT) ThemeMode.DARK else mode
    }.distinctUntilChanged()

    override val confirmExit: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[confirmExitKey] ?: true
    }.distinctUntilChanged()

    override val keepCopies: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[keepCopiesKey] ?: true // Default: ON (S8-A210)
    }.distinctUntilChanged()

    override val documentsOpened: Flow<Int> = dataStore.data.map { prefs ->
        prefs[documentsOpenedKey] ?: 0
    }.distinctUntilChanged()

    override val ratingCardDismissed: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[ratingCardDismissedKey] ?: false
    }.distinctUntilChanged()

    override val updateNoteDismissedAt: Flow<Long?> = dataStore.data.map { prefs ->
        prefs[updateNoteDismissedAtKey]
    }.distinctUntilChanged()

    override suspend fun isRestoreInProgress(): Boolean = dataStore.data.first()[restoreInProgressKey] ?: false

    override suspend fun setRestoreInProgress(inProgress: Boolean) {
        dataStore.edit { prefs ->
            if (inProgress) prefs[restoreInProgressKey] = true else prefs.remove(restoreInProgressKey)
        }
    }

    override suspend fun saveLastFileUri(uri: Uri) {
        dataStore.edit { prefs -> prefs[lastFileUriKey] = uri.toString() }
    }

    override suspend fun clearLastFileUri() {
        dataStore.edit { prefs -> prefs.remove(lastFileUriKey) }
    }

    override suspend fun setLineNumbersEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[lineNumbersEnabledKey] = enabled }
    }

    override suspend fun setOpenInEditMode(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[openInEditModeKey] = enabled }
    }

    override suspend fun addRecent(file: RecentFile) {
        dataStore.edit { prefs ->
            val current = decodeRecents(prefs[recentFilesKey])
                .filterNot { it.uri == file.uri } // de-dupe by uri
            val updated = (listOf(file) + current).take(maxRecents) // newest first, capped at maxRecents
            prefs[recentFilesKey] = encodeRecents(updated)
        }
    }

    override suspend fun removeRecent(uri: Uri) {
        dataStore.edit { prefs ->
            val updated = decodeRecents(prefs[recentFilesKey]).filterNot { it.uri == uri }
            if (updated.isEmpty()) {
                prefs.remove(recentFilesKey)
            } else {
                prefs[recentFilesKey] = encodeRecents(updated)
            }
        }
    }

    override suspend fun moveFiles(moves: List<FileMove>) {
        dataStore.edit { prefs ->
            prefs[recentFilesKey]?.let { raw ->
                val moved = decodeRecents(raw).withMoved(moves, { it.uri }) { row, move ->
                    row.copy(uri = move.to, displayName = move.name)
                }
                prefs[recentFilesKey] = encodeRecents(moved)
            }
            prefs[scrollPositionsKey]?.let { raw ->
                prefs[scrollPositionsKey] = encodeScrollPositions(decodeScrollPositions(raw).withMovedKeys(moves))
            }
            prefs[renderModeOverridesKey]?.let { raw ->
                val moved = decodeRenderModeOverrides(raw).withMovedKeys(moves)
                prefs[renderModeOverridesKey] = encodeRenderModeOverrides(moved)
            }
            moves.firstOrNull { it.from.toString() == prefs[lastFileUriKey] }
                ?.let { prefs[lastFileUriKey] = it.to.toString() }
        }
    }

    override suspend fun clearRecents() {
        dataStore.edit { prefs -> prefs.remove(recentFilesKey) }
    }

    override suspend fun saveScrollPosition(uri: Uri, anchor: ScrollAnchor) {
        dataStore.edit { prefs ->
            val current = decodeScrollPositions(prefs[scrollPositionsKey]).toMutableMap()
            current.remove(uri) // so it goes in last: the map keeps its order, oldest first
            current[uri] = anchor
            current.keys.take(current.size.minus(MAX_SCROLL_POSITIONS).coerceAtLeast(0)).forEach(current::remove)
            prefs[scrollPositionsKey] = encodeScrollPositions(current)
        }
    }

    override suspend fun getScrollPosition(uri: Uri): ScrollAnchor {
        return dataStore.data.map { prefs ->
            decodeScrollPositions(prefs[scrollPositionsKey])[uri] ?: ScrollAnchor()
        }.first()
    }

    override suspend fun getRenderModeOverride(uri: Uri): RenderMode? {
        return dataStore.data.map { prefs ->
            decodeRenderModeOverrides(prefs[renderModeOverridesKey])[uri]
        }.first()
    }

    override suspend fun setRenderModeOverride(uri: Uri, mode: RenderMode?) {
        dataStore.edit { prefs ->
            val current = decodeRenderModeOverrides(prefs[renderModeOverridesKey]).toMutableMap()
            if (mode == null) current.remove(uri) else current[uri] = mode
            prefs[renderModeOverridesKey] = encodeRenderModeOverrides(current)
        }
    }

    private fun encodeRenderModeOverrides(map: Map<Uri, RenderMode>): String =
        map.entries.joinToString(recordSep) { "${it.key}$fieldSep${it.value.name}" }

    private fun decodeRenderModeOverrides(raw: String?): Map<Uri, RenderMode> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split(recordSep).mapNotNull { record ->
            val parts = record.split(fieldSep)
            if (parts.size != 2) return@mapNotNull null
            val mode = RenderMode.entries.firstOrNull { it.name == parts[1] } ?: return@mapNotNull null
            Uri.parse(parts[0]) to mode
        }.toMap()
    }

    override suspend fun saveFontScale(scale: Float) {
        dataStore.edit { prefs ->
            val clamped = scale.coerceIn(0.85f, 1.6f)
            prefs[fontScaleKey] = clamped
        }
    }

    override suspend fun savePreviewFontScale(scale: Float) {
        dataStore.edit { prefs -> prefs[previewFontScaleKey] = scale.coerceIn(0.85f, 1.6f) }
    }

    override suspend fun saveEditorFontScale(scale: Float) {
        dataStore.edit { prefs -> prefs[editorFontScaleKey] = scale.coerceIn(0.85f, 1.6f) }
    }

    override suspend fun saveFontSetId(id: String) {
        dataStore.edit { prefs -> prefs[fontSetIdKey] = id }
    }

    override suspend fun setWrapCodeLines(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[wrapCodeLinesKey] = enabled }
    }

    override suspend fun setCodeLigatures(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[codeLigaturesKey] = enabled }
    }

    override suspend fun setFullScreenReading(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[fullScreenReadingKey] = enabled }
    }

    override suspend fun setFormattingBarEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[formattingBarEnabledKey] = enabled }
    }

    override suspend fun setPdfColors(colors: PdfColors) {
        dataStore.edit { prefs -> prefs[pdfColorsKey] = colors.name }
    }

    override suspend fun setPdfMargins(margins: PdfMargins) {
        dataStore.edit { prefs -> prefs[pdfMarginsKey] = margins.name }
    }

    override suspend fun setStartTab(tab: StartTab) {
        dataStore.edit { prefs -> prefs[startTabKey] = tab.name }
    }

    override suspend fun setLandscapePanelShown(shown: Boolean) {
        dataStore.edit { prefs -> prefs[landscapePanelShownKey] = shown }
    }

    override suspend fun setReadingWidth(width: ReadingWidth) {
        dataStore.edit { prefs -> prefs[readingWidthKey] = width.name }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        // One edit, so a fixed theme can never be stored with Follow system still on (S8-A116).
        dataStore.edit { prefs ->
            prefs[themeModeKey] = mode.name
            prefs[followSystemThemeKey] = false
        }
    }

    override suspend fun setFollowSystemTheme(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[followSystemThemeKey] = enabled }
    }

    override suspend fun setConfirmExit(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[confirmExitKey] = enabled }
    }

    override suspend fun setKeepCopies(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[keepCopiesKey] = enabled }
    }

    override suspend fun setNightTheme(mode: ThemeMode) {
        require(mode != ThemeMode.LIGHT) { "Light is not a night theme" }
        dataStore.edit { prefs -> prefs[nightThemeKey] = mode.name }
    }

    override val dismissedImageFolders: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[dismissedImageFoldersKey].orEmpty()
    }.distinctUntilChanged()

    override suspend fun setImageFolderDismissed(folderKey: String, dismissed: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[dismissedImageFoldersKey].orEmpty()
            prefs[dismissedImageFoldersKey] = if (dismissed) current + folderKey else current - folderKey
        }
    }

    override suspend fun incrementDocumentsOpened() {
        // Read-modify-write inside one edit, so two opens finishing together cannot lose a count.
        dataStore.edit { prefs -> prefs[documentsOpenedKey] = (prefs[documentsOpenedKey] ?: 0) + 1 }
    }

    override suspend fun dismissRatingCard() {
        dataStore.edit { prefs -> prefs[ratingCardDismissedKey] = true }
    }

    override suspend fun dismissUpdateNote(atMillis: Long) {
        dataStore.edit { prefs -> prefs[updateNoteDismissedAtKey] = atMillis }
    }

    /**
     * S8-A168 (F-18): uri, percent-encoded name, time, [ENCODED_NAME]. The fourth field tells such a
     * record from the older three-field one, whose name is stored as it is and may itself hold a `%`.
     */
    private fun encodeRecents(list: List<RecentFile>): String = list.joinToString(recordSep) {
        listOf(it.uri, Uri.encode(it.displayName), it.lastOpened, ENCODED_NAME).joinToString(fieldSep)
    }

    private fun decodeRecents(raw: String?): List<RecentFile> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(recordSep).mapNotNull { record ->
            val encoded = record.endsWith(fieldSep + ENCODED_NAME)
            val parts = record.removeSuffix(fieldSep + ENCODED_NAME).split(fieldSep)
            if (parts.size != 3) return@mapNotNull null
            val ts = parts[2].toLongOrNull() ?: return@mapNotNull null
            val name = if (encoded) Uri.decode(parts[1]) else parts[1]
            RecentFile(uri = Uri.parse(parts[0]), displayName = name, lastOpened = ts)
        }
    }

    private fun encodeScrollPositions(map: Map<Uri, ScrollAnchor>): String =
        map.entries.joinToString("\n") { "${it.key}\t${it.value.index}\t${it.value.offset}" }

    private fun decodeScrollPositions(raw: String?): Map<Uri, ScrollAnchor> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split("\n").mapNotNull { record ->
            // "uri \t index \t offset". Legacy 2-field records (absolute pixel offset, older format)
            // are dropped — that representation was the bug, so falling back to top is correct.
            val parts = record.split("\t")
            if (parts.size == 3) {
                val index = parts[1].toIntOrNull() ?: return@mapNotNull null
                val offset = parts[2].toIntOrNull() ?: return@mapNotNull null
                Uri.parse(parts[0]) to ScrollAnchor(index, offset)
            } else {
                null
            }
        }.toMap()
    }
}
