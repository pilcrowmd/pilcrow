// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.di

import android.content.Context
import android.net.Uri
import com.pilcrowmd.BuildConfig
import com.pilcrowmd.domain.markdown.EmojiShortcodes
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.export.PdfExporter
import com.pilcrowmd.rendering.EmojiGlyphs
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.mermaid.MermaidDiagramRenderer
import com.pilcrowmd.rendering.mermaid.WebViewMermaidRenderer
import com.pilcrowmd.rendering.readerFormulaSource
import com.pilcrowmd.rendering.readerWords
import com.pilcrowmd.repository.AssetEmojiTable
import com.pilcrowmd.repository.DraftRepository
import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.FolderAccessRepository
import com.pilcrowmd.repository.KeptFiles
import com.pilcrowmd.repository.LocalDraftRepository
import com.pilcrowmd.repository.LocalFileRepository
import com.pilcrowmd.repository.LocalFolderAccessRepository
import com.pilcrowmd.repository.LocalNoteLinkRepository
import com.pilcrowmd.repository.LocalNotesFolderRepository
import com.pilcrowmd.repository.NoteLinkRepository
import com.pilcrowmd.repository.NotesFolderRepository
import com.pilcrowmd.repository.ProviderDocumentTree
import com.pilcrowmd.repository.SaveReportingFileRepository
import com.pilcrowmd.repository.SavedCopies
import com.pilcrowmd.repository.SavedCopyFileRepository
import com.pilcrowmd.repository.SavedCopyFiles
import com.pilcrowmd.storage.AppCompatLanguageStore
import com.pilcrowmd.storage.AppLanguageStore
import com.pilcrowmd.storage.FavoritesStore
import com.pilcrowmd.storage.FileAliases
import com.pilcrowmd.storage.LocalFavoritesStore
import com.pilcrowmd.storage.LocalNoteMarksStore
import com.pilcrowmd.storage.LocalNotesFolderStore
import com.pilcrowmd.storage.LocalPanelHintStore
import com.pilcrowmd.storage.LocalStorageManager
import com.pilcrowmd.storage.MediaStoreFileAliases
import com.pilcrowmd.storage.NoteMarksStore
import com.pilcrowmd.storage.NotesFolderStore
import com.pilcrowmd.storage.PackageManagerProviderLabels
import com.pilcrowmd.storage.PanelHintStore
import com.pilcrowmd.storage.ProviderLabels
import com.pilcrowmd.storage.StorageManager
import com.pilcrowmd.storage.recentCapFor
import kotlinx.coroutines.flow.Flow

/**
 * Default AppContainer implementation. All dependencies are built lazily from
 * the application context. Lazy singletons ensure one instance per process
 * and defer initialization until first use.
 */
class DefaultAppContainer(private val appContext: Context) : AppContainer {
    /**
     * File repository: ContentResolver-based file I/O for single-URI (v1).
     * Built from applicationContext, safe for retained ViewModels.
     */
    override val fileRepository: FileRepository by lazy { SavedCopyFileRepository(saveReporting, savedCopyFiles) }

    // M-162b (M4): the same repository, reporting each finished save; the save itself is unchanged.
    private val saveReporting by lazy {
        // noBackupFilesDir: durable and non-evictable, so the crash-recovery write-ahead log
        // survives storage pressure (cacheDir can be wiped by the OS) and is not cloud-backed up.
        SaveReportingFileRepository(LocalFileRepository(appContext.contentResolver, appContext.noBackupFilesDir))
    }

    // noBackupFilesDir like the save journal: excluded from Auto Backup, and Android never clears it.
    override val draftRepository: DraftRepository by lazy {
        LocalDraftRepository(appContext.noBackupFilesDir)
    }

    // noBackupFilesDir again: what other apps lent must not travel in a backup (S8-A210).
    private val savedCopyFiles by lazy { SavedCopyFiles(appContext.noBackupFilesDir) }
    override val savedCopies: SavedCopies by lazy { SavedCopies(savedCopyFiles, storageManager, fileRepository) }

    override val savedDocuments: Flow<Uri> get() = saveReporting.savedDocuments
    override val saveStarts: Flow<Uri> get() = saveReporting.saveStarts

    /**
     * Storage manager: DataStore persistence for preferences, scroll state, recents.
     * Built from applicationContext, safe for retained ViewModels.
     */
    override val storageManager: StorageManager by lazy {
        // S8-A139 T3: the file panel's Recent tab holds 30; Welcome keeps its 8.
        LocalStorageManager(
            appContext,
            maxRecents = recentCapFor(BuildConfig.FILE_PANEL),
        )
    }

    /**
     * Markdown renderer: Markwon configured once with plugins (tables, code highlighting,
     * LaTeX, frontmatter). One instance per process, reused across
     * all Preview blocks and previews (stateless renderer, state in the block entries).
     * Built from applicationContext context for theme/resource resolution, safe for retained ViewModels.
     */
    override val markwonRenderer: MarkwonRenderer by lazy {
        MarkwonRenderer(appContext, readerWords, relativeImages = folderAccessRepository, emoji = emojiShortcodes)
    }

    override val appLanguageStore: AppLanguageStore by lazy { AppCompatLanguageStore() }

    // Resolved from the application context: on Android 12 and lower a per-app language set through
    // AppCompat reaches Activity contexts only, so these words follow the system language there until
    // the words are resolved per screen (step 3 of the languages plan).
    override val readerWords: ReaderWords by lazy { readerWords(appContext.resources) }

    /**
     * M-247: the `:shortcode:` table, built once and given to both the renderer and search, so the
     * reader, the PDF and search always agree on which names paint as emoji. The asset is read on
     * first use; a name whose emoji this device's fonts cannot draw stays literal everywhere.
     */
    private val emojiShortcodes: EmojiShortcodes by lazy {
        val glyphs = EmojiGlyphs()
        EmojiShortcodes(AssetEmojiTable({ appContext.assets.open(AssetEmojiTable.ASSET_PATH) }, glyphs::canDraw))
    }

    /**
     * M-93: folder grants (Android's persisted tree grants) and the walk that turns `images/x.png`
     * in a note into a document inside a granted folder.
     */
    override val folderAccessRepository: FolderAccessRepository by lazy {
        LocalFolderAccessRepository(documentTree)
    }

    /** M-162b: the notes folders, over the same folder grants as [folderAccessRepository]. */
    override val notesFolderRepository: NotesFolderRepository by lazy {
        LocalNotesFolderRepository(documentTree, notesFolderStore, appContext.resources, favoritesStore, keptFiles)
    }

    /** M-160: links between notes, over the notes folders and the same folder grants. */
    override val noteLinkRepository: NoteLinkRepository by lazy {
        LocalNoteLinkRepository(documentTree, notesFolderRepository)
    }

    override val notesFolderStore: NotesFolderStore by lazy {
        LocalNotesFolderStore(appContext)
    }

    override val favoritesStore: FavoritesStore by lazy {
        LocalFavoritesStore(appContext)
    }

    override val keptFiles: KeptFiles by lazy {
        KeptFiles(favoritesStore, storageManager, fileRepository, draftRepository, fileAliases)
    }

    override val fileAliases: FileAliases by lazy {
        MediaStoreFileAliases(appContext)
    }

    override val panelHintStore: PanelHintStore by lazy { LocalPanelHintStore(appContext) }

    override val providerLabels: ProviderLabels by lazy { PackageManagerProviderLabels(appContext.packageManager) }

    override val noteMarksStore: NoteMarksStore by lazy {
        LocalNoteMarksStore(appContext)
    }

    private val documentTree by lazy {
        ProviderDocumentTree(appContext.contentResolver, appContext.packageManager)
    }

    /**
     * M-70: Mermaid diagrams drawn on the device, offline, in one hidden WebView used only as a
     * compiler. Built from applicationContext; the WebView itself is only created on first render.
     */
    override val mermaidRenderer: MermaidDiagramRenderer by lazy {
        WebViewMermaidRenderer(appContext)
    }

    /**
     * PDF exporter: off-screen rendering to PdfDocument with SAF write support.
     * Depends on markwonRenderer for markdown parsing and block rendering, and on mermaidRenderer to
     * draw diagrams (M-70).
     * Built once and reused for all exports.
     */
    override val pdfExporter: PdfExporter by lazy {
        PdfExporter(appContext, markwonRenderer, mermaidRenderer, folderAccessRepository)
    }

    /**
     * Domain UseCase for extracting headings and computing block offsets from markdown.
     * Stateless; encapsulates parsing logic. Built once and reused.
     */
    override val parseMarkdownHeadingsUseCase: ParseMarkdownHeadingsUseCase by lazy {
        ParseMarkdownHeadingsUseCase(readerParse = markwonRenderer::parseStartForReader)
    }

    /**
     * Domain UseCase for searching markdown content: it walks the reader's own blocks (no parse of its
     * own), so it is told which of their nodes are the reader's formulas.
     * Stateless; built once and reused.
     */
    override val searchMarkdownUseCase: SearchMarkdownUseCase by lazy {
        SearchMarkdownUseCase(readerWords, emojiShortcodes, formulaSource = ::readerFormulaSource)
    }

    /**
     * App metadata: versionName from the APK manifest.
     * Lazy-initialized once on first access; the PackageManager call happens once per process.
     */
    override val appInfo: AppInfo by lazy {
        DefaultAppInfo(appContext)
    }

    /** Installer and first-install time, read from PackageManager by the caller, off the main thread. */
    override val installSource: InstallSource by lazy {
        DefaultInstallSource(appContext)
    }

    override val clock: Clock = Clock { System.currentTimeMillis() }
}
