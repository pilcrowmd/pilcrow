// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import com.pilcrowmd.R
import com.pilcrowmd.domain.folders.OpenFileLine
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.ui.theme.FontSet
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.PilcrowTypography
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.DocumentId
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.subscribeAlways

/**
 * Native markdown editor using Sora CodeEditor library (LGPL-2.1, native Android).
 *
 * Replaces hand-rolled native EditText to fix:
 * - Large-file editor drag-lag (Sora handles virtualization natively)
 * - Undo/redo support (Sora has built-in incremental undo/redo)
 * - Scroll smoothness and line-number gutter correctness
 *
 * Key behaviors preserved:
 * - Markdown syntax highlighting (now via TextMate grammar, native)
 * - Line-number gutter (built-in to Sora, auto-aligns with soft wrap)
 * - Soft-wrap (no horizontal scroll via setWordwrap(true)); a line too long for the editor is shown cut
 *   into display lines (S8-A64, PilcrowCodeEditor), so every line can wrap
 * - Scroll preservation
 * - Cursor preservation across mode toggles
 * - Round-trip fidelity (Safeguard 2: CRLF preserved via ViewModel)
 *
 * Undo/redo:
 * - Sora's CodeEditor has native incremental undo/redo (canUndo/redo, undo/redo methods)
 * - Stack persists if the same CodeEditor instance is retained across mode toggles
 * - Hoisted to MainScreen level (via remember) and passed to MarkdownEditor
 * - Toolbar undo/redo buttons call onUndo()/onRedo() callbacks; so do the formatting bar's
 *
 * Formatting bar (M-217): with `formattingBarEnabled`, a `FormattingBar` sits under the editor,
 * inside the same imePadding, so it rides right above the keyboard.
 *
 * Font scaling:
 * - fontScale multiplier applied to 14sp editor base
 * - Applied to editor.textSize (in pixels via density conversion)
 * - JetBrains Mono typeface set via setTypefaceText
 */
// Horizontal gap (dp) on each side of the line-number divider. Right (divider→content) gives the
// caret a reliable column-0 target; left (digits→divider) keeps the numbers off the divider line.
private const val GUTTER_DIVIDER_MARGIN_LEFT_DP = 6f
private const val GUTTER_DIVIDER_MARGIN_RIGHT_DP = 8f

@Composable
// Baselined before S8-A40; the signature is the baseline key, so the new openFile
// parameter needs this suppress.
@Suppress("LongParameterList", "CyclomaticComplexMethod")
fun MarkdownEditor(
    modifier: Modifier = Modifier,
    content: String,
    onContentChange: (String) -> Unit,
    lineNumbersEnabled: Boolean = true,
    fontScale: Float = 1.0f,
    fontSet: FontSet = FontSets.DEFAULT,
    // GitHub #53: false draws the code as typed. The caller passes what the font set allows (drawsCodeLigatures).
    codeLigatures: Boolean = true,
    themeMode: ThemeMode = ThemeMode.DARK,
    plainText: Boolean = false,
    scrollPosition: Int = 0,
    onScrollChanged: (Int) -> Unit = {},
    initialCursor: Int = 0,
    // Issue #15 / M-340: the document this editor shows. With it the editor can tell it still holds
    // this document's unchanged text and keep it, with its undo history, caret and scroll.
    documentId: DocumentId? = null,
    onCursorChange: (Int) -> Unit = {},
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    // GitHub #19: the formatting bar greys Undo and Redo out while there is no step.
    undoRedo: UndoRedoState = UndoRedoState(canUndo = true, canRedo = true),
    codeEditorInstance: CodeEditor? = null,
    formattingBarEnabled: Boolean = false,
    syntaxHighlighting: Boolean = true,
    // The line that names the open file, pinned above the editor (Sora has no header row to scroll
    // away); null shows none.
    openFile: OpenFileLine? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // Sora's setTextSize(float) takes SP (it applies display density internally), so pass sp directly.
    // (Passing px here double-applied density and made the text far too large.)
    // Base 13sp (intentionally smaller than the 14sp design baseline); fontScale
    // scales it live in the 0.85-1.6 range.
    val editorFontSizeSp = PilcrowTypography.EDITOR_BASE_FONT_SIZE_SP * fontScale

    // Reference to the native Sora CodeEditor for updates
    var codeEditor by remember { mutableStateOf<CodeEditor?>(null) }
    var lastAppliedFontSizeSp by remember { mutableStateOf(0f) }
    var suppressContentChange by remember { mutableStateOf(false) }
    // S8-A180: the text last reported from the editor. The document comes back as this very String, so
    // the update below knows the editor holds it without copying the whole note out again to compare.
    val reported = remember { ReportedText() }

    // Keep the latest callbacks so the (long-lived) event subscriptions always call current lambdas.
    val currentOnContentChange by rememberUpdatedState(onContentChange)
    val currentOnCursorChange by rememberUpdatedState(onCursorChange)

    // CRITICAL: wire Sora's content + selection events back to the ViewModel so edits actually
    // propagate (mark dirty / save). Subscribe per editor instance and unsubscribe on dispose to
    // avoid duplicate callbacks across Reader<->Editor mode toggles (the editor instance is hoisted).
    // The ViewModel's dirty-baseline (dirty = content != originalContent) guards against a
    // programmatic setText being treated as a user edit; suppressContentChange is a second guard.
    DisposableEffect(codeEditor) {
        val editor = codeEditor
        val receipts = mutableListOf<SubscriptionReceipt<*>>()
        if (editor != null) {
            receipts += editor.subscribeAlways<ContentChangeEvent> {
                if (!suppressContentChange) {
                    // S8-A64: the file's text, without the editor's display breaks.
                    val fileText = editor.currentFileText()
                    reported.text = fileText
                    currentOnContentChange(fileText)
                }
            }
            receipts += editor.subscribeAlways<SelectionChangeEvent> { event ->
                if (!suppressContentChange) {
                    try {
                        val idx = editor.text.indexer.getCharIndex(event.left.line, event.left.column)
                        currentOnCursorChange(editor.fileOffsetOf(idx))
                    } catch (e: Exception) {
                        Log.w("MarkdownEditor", "cursor index failed: ${e.message}")
                    }
                }
            }
            receipts += editor.continueListsOnEnter()
        }
        onDispose { receipts.forEach { it.unsubscribe() } }
    }

    // GitHub #41: the editor leaves the screen (Edit -> Reader, or the file is closed) but the
    // hoisted instance lives on, so the keyboard it asked for would stay up. Its own effect above
    // is keyed on codeEditor, which also disposes once on mount (null -> editor), so the hide has
    // its own effect that ends only when this composable does. Hide against the host view's
    // window: by now the editor is detached, so its own token is null and Sora's hideSoftInput()
    // would do nothing.
    val hostView = LocalView.current
    DisposableEffect(hostView) {
        onDispose {
            val token = hostView.windowToken ?: return@onDispose
            val imm = hostView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    val c = mdColors()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.primaryBackground)
            .imePadding(),
    ) {
        if (openFile != null) OpenFileCaption(openFile)
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                // Use hoisted CodeEditor instance to retain undo stack across mode toggles.
                // If codeEditorInstance is provided (from MainScreen-level remember), reuse it.
                // Otherwise, create a new one (fallback for dev/testing).
                val editor = codeEditorInstance ?: AccessibleCodeEditor(context)

                // DETACH BEFORE ATTACH. `AndroidView` hands this straight to `AndroidViewHolder`,
                // which calls `addView(...)`; `ViewGroup.addViewInner` THROWS if the child still has
                // a parent. Because the instance is hoisted it outlives its holder, so whenever a
                // node is recreated while the previous holder still owns the view - the shape a SAF
                // picker return produces - the second attach used to kill the process
                // (IllegalStateException "The specified child already has a parent"; Play cluster
                // 51756ead17b727a9731a2f8baf99cff3, present since 1.0.1).
                //
                // Detaching is deliberately the ONLY remedy applied here: creating a fresh editor
                // would also stop the crash and would silently DROP THE USER'S UNDO STACK, which
                // lives on this instance and is the entire reason it is hoisted.
                // MarkdownEditorReattachTest pins both halves.
                // ⚠️ TRIPWIRE — READ THIS BEFORE ADDING A SECOND EDITOR SURFACE.
                // This line is safe ONLY while exactly ONE editor instance is active at a time,
                // which is true of the app as built (one MarkdownEditor, one hoisted instance owned
                // by MainScreen). **If you introduce a second CONCURRENTLY-ACTIVE editor — split
                // view, tabs, side-by-side preview, a second pane of any kind — this becomes a P1.**
                // With two live holders sharing one hoisted instance, detach-before-attach stops
                // being a repair and starts SILENTLY STEALING the view from the holder that is still
                // using it: the other pane goes blank with no exception and no log line, which is a
                // strictly worse failure than the crash this line was added to fix.
                // This is not speculative — a probe with two AndroidViews sharing one hoisted
                // instance reproduced the original production exception, so the mechanism is
                // demonstrated (a review raised it as LOW).
                // If that day comes: give each surface its own CodeEditor, or key the hoisted
                // instance per surface. Do NOT simply delete this line - the crash returns.
                (editor.parent as? ViewGroup)?.removeView(editor)

                try {
                    // Language BEFORE content: setText on an editor still holding the previous
                    // document's Markdown grammar starts an analysis of the new text, and its
                    // styles land after the switch to plain text (M-31). M-154: a document too large
                    // to highlight takes the plain language too, or the analyzer copies and
                    // tokenizes the large text anyway.
                    applyEditorLanguage(editor, plainText || !syntaxHighlighting)

                    // Issue #15 / M-340: Sora's setText builds a new Content, which drops the undo
                    // history and puts the caret and the scroll back to the top. When the editor
                    // still holds this document's text unchanged (a switch back from Read), keep it.
                    // The id matters, not only the text: two documents with the same text must not
                    // share one undo history (Safeguard 2).
                    val keepsText = documentId != null &&
                        editor.getTag(R.id.editor_document) == documentId &&
                        editor.holdsFile(content)
                    // Wrapping BEFORE the text, so Sora lays a new text out once, wrapped.
                    if (!editor.isWordwrap) editor.setWordwrap(true, true, true)
                    if (!keepsText) editor.showFileText(content)
                    editor.setTag(R.id.editor_document, documentId)

                    // Configure editor appearance and behavior
                    editor.setTextSize(editorFontSizeSp)
                    // Soft wrap, no horizontal scroll, with right-aligned RTL rows.
                    // The three arguments are (wordwrap, antiWordBreaking, rtlDisplaySupport).
                    // The one-argument overload is exactly (true, true, false), so this changes
                    // ONLY the third: LTR wrapping behaviour is untouched. See M-94.
                    editor.setWordwrap(true, true, true)
                    editor.isLineNumberEnabled = lineNumbersEnabled

                    // Sora's default divider margins are too tight — the content text sits flush
                    // against the gutter divider, so a tap at the line start can't land the caret at
                    // column 0. Add a clear horizontal gap on both sides of the divider (left = gutter
                    // digits→divider, right = divider→content text). Direct editor property (not
                    // TextMate-theme-driven), so this single factory call is durable across themes.
                    val gutterDensity = context.resources.displayMetrics.density
                    editor.setDividerMargin(
                        GUTTER_DIVIDER_MARGIN_LEFT_DP * gutterDensity,
                        GUTTER_DIVIDER_MARGIN_RIGHT_DP * gutterDensity,
                    )

                    // Set the selected font set's monospace typeface
                    try {
                        val typeface = ResourcesCompat.getFont(context, fontSet.monoRegular)
                        if (typeface != null) {
                            editor.setTypefaceText(typeface)
                        }
                    } catch (e: Exception) {
                        Log.w("MarkdownEditor", "Failed to load JetBrains Mono font", e)
                    }

                    // Set TextMate color scheme for syntax highlighting
                    if (!syntaxHighlighting) {
                        // M-154: too large to highlight on a phone — the plain scheme, no analyzer.
                        editor.colorScheme = createFallbackColorScheme(c)
                    } else {
                        try {
                            setupTextMateHighlighting(context, editor, themeMode, c, plainText)
                        } catch (e: Exception) {
                            Log.w("MarkdownEditor", "TextMate highlighting setup failed, using default colors", e)
                            // Fallback: use a plain color scheme without highlighting (Safeguard 3)
                            editor.colorScheme = createFallbackColorScheme(c)
                        }
                    }

                    // Restore initial cursor position. The kept text's selection is read now: the screen may
                    // select a search match before the post runs (S8-A209).
                    val kept = if (keepsText) editor.cursor.left to editor.cursor.right else null
                    editor.post {
                        try {
                            // The ViewModel's caret is a file offset (S8-A64).
                            val clampedCursor = editor.editorOffsetOf(initialCursor.coerceAtLeast(0))
                                .coerceAtMost(editor.text.length)
                            // Kept text already has the caret and the scroll the user left; move them
                            // only if the ViewModel moved the caret meanwhile (Read was scrolled).
                            val caretNow = editor.fileOffsetOf(editor.cursor.left)
                            val untouched = kept == editor.cursor.left to editor.cursor.right
                            if (untouched && caretNow == editor.fileOffsetOf(clampedCursor)) return@post
                            val pos = editor.text.indexer.getCharPosition(clampedCursor)
                            // Such a match starts at this caret, and stays selected.
                            val matchSelected = editor.cursor.isSelected && editor.cursor.left == clampedCursor
                            if (!matchSelected) editor.setSelection(pos.line, pos.column)
                            // Issue #15: the caret's line in the middle, as it was in the reader.
                            editor.revealLineInMiddleWhenSettled(pos.line)
                        } catch (e: Exception) {
                            Log.w("MarkdownEditor", "Failed to restore initial cursor", e)
                        }
                    }

                    codeEditor = editor
                    editor
                } catch (e: Exception) {
                    Log.e("MarkdownEditor", "CodeEditor init failed: ${e.message}", e)
                    throw e
                }
            },
            update = { editor ->
                try {
                    // The document's kind can reach this node after its content does (the slot
                    // publishes the document first), so keep the language in step here too. It
                    // goes BEFORE the content: setText under the previous document's Markdown
                    // grammar starts an analysis whose styles land after the switch to plain
                    // text, so a .txt opened after a .md kept the Markdown colours (M-31).
                    applyEditorLanguage(editor, plainText)

                    // Update editor content only if it changed upstream (not on every recomposition)
                    if (content !== reported.text && !editor.holdsFile(content)) {
                        reported.text = null
                        suppressContentChange = true
                        editor.showFileText(content)
                        suppressContentChange = false

                        // Restore cursor position after setText
                        try {
                            val clampedCursor = initialCursor.coerceIn(0, content.length)
                            val pos = editor.text.indexer.getCharPosition(editor.editorOffsetOf(clampedCursor))
                            editor.setSelection(pos.line, pos.column)
                            onCursorChange(clampedCursor)
                        } catch (e: Exception) {
                            Log.w("MarkdownEditor", "Failed to restore cursor after setText", e)
                        }
                    }

                    // Update font size only when it changes (avoids spurious relayouts)
                    if (kotlin.math.abs(lastAppliedFontSizeSp - editorFontSizeSp) > 0.1f) {
                        editor.setTextSize(editorFontSizeSp)
                        lastAppliedFontSizeSp = editorFontSizeSp
                    }

                    // Update line numbers visibility
                    editor.isLineNumberEnabled = lineNumbersEnabled

                    // GitHub #53: Sora's own switch, written only on a change so ON leaves the editor as it was.
                    if (editor.isLigatureEnabled != codeLigatures) editor.isLigatureEnabled = codeLigatures
                } catch (e: Exception) {
                    Log.e("MarkdownEditor", "update failed: ${e.message}", e)
                }
            },
            // NO onRelease detach - deliberately, and the decision is test-driven rather than
            // stylistic. Detaching here was tried first and REGRESSED the fix: when a node is
            // recreated, Compose runs the NEW factory before releasing the OLD node, so an
            // unconditional removeView() in onRelease rips the editor back out of the holder that
            // just legitimately attached it, leaving it unparented and blank.
            // MarkdownEditorReattachTest caught exactly that (two tests flipped from the crash to
            // "editor must be attached after the node was recreated"). The factory's
            // detach-before-attach already covers every ordering, INCLUDING an abandoned
            // composition, which never runs onRelease at all. The editor's own lifecycle stays
            // where it was: MainScreen's DisposableEffect calls release() (D4-REVIEW-3).
        )
        if (formattingBarEnabled) {
            FormattingBar(
                onAction = { action -> codeEditor?.applyFormat(action) },
                onUndo = onUndo,
                onRedo = onRedo,
                undoRedo = undoRedo,
            )
        }
    }
}

/** The file text the editor reported at its last edit; null once another text was put in it. */
private class ReportedText {
    var text: String? = null
}

/** The assets the TextMate file registry already reads from. Main thread only, as the editor's setup is. */
private var textMateAssets: android.content.res.AssetManager? = null

/**
 * Setup TextMate syntax highlighting for markdown.
 * Initializes the TextMate registry, grammar, and theme once per app.
 * Loads md-dark.json, md-amoled.json or md-light.json based on themeMode.
 * The colour scheme is installed for every document; [plainText] only picks the language.
 */
internal fun setupTextMateHighlighting(
    context: Context,
    editor: CodeEditor,
    themeMode: ThemeMode = ThemeMode.DARK,
    colorScheme: PilcrowColorScheme,
    plainText: Boolean = false,
) {
    try {
        // Initialize file provider for TextMate assets
        val fileProvider = io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry.getInstance()
        // S8-A168 (F-24): once per app, not on every editor mount; the registry keeps every provider it is given.
        val assets = context.applicationContext.assets
        if (textMateAssets !== assets) {
            fileProvider.addFileProvider(
                io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver(assets),
            )
            textMateAssets = assets
        }

        // Load the appropriate TextMate theme (dark, AMOLED or light) based on themeMode
        val themeRegistry = io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry.getInstance()
        val themeName = when (themeMode) {
            ThemeMode.DARK -> "md-dark"
            ThemeMode.AMOLED -> "md-amoled"
            ThemeMode.LIGHT -> "md-light"
        }
        val themeFileName = "$themeName.json"
        val themeInputStream = fileProvider.tryGetInputStream("textmate/$themeFileName")
        if (themeInputStream != null) {
            val themeModel = io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel(
                org.eclipse.tm4e.core.registry.IThemeSource.fromInputStream(
                    themeInputStream,
                    themeFileName,
                    null,
                ),
                themeName,
            )
            themeRegistry.loadTheme(themeModel)
        }

        // Load the markdown grammar
        val grammarRegistry = io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry.getInstance()
        grammarRegistry.loadGrammars(
            io.github.rosemoe.sora.langs.textmate.registry.dsl.languages {
                language("text.html.markdown") {
                    grammar = "textmate/markdown/markdown.tmLanguage.json"
                    // NOTE: do NOT call defaultScopeName() — it rewrites the scope to
                    // "source.text.html.markdown", which mismatches the grammar file's declared
                    // scope "text.html.markdown" and makes grammar loading throw (→ no highlighting).
                }
            },
        )

        // Apply the theme and grammar to the editor
        val textMateColorScheme = io.github.rosemoe.sora.langs.textmate.TextMateColorScheme.create(themeRegistry)
        applyEditorTokenColors(textMateColorScheme, colorScheme)
        editor.colorScheme = textMateColorScheme
        editor.dividerWidth = context.resources.displayMetrics.density // ~1dp gutter divider
        editor.setEditorLanguage(
            if (plainText) {
                EmptyLanguage()
            } else {
                io.github.rosemoe.sora.langs.textmate.TextMateLanguage.create("text.html.markdown", false)
            },
        )

        Log.d("MarkdownEditor", "TextMate highlighting configured successfully")
    } catch (e: Exception) {
        Log.w("MarkdownEditor", "TextMate highlighting setup failed: ${e.message}", e)
        throw e // Let the caller handle the fallback
    }
}

/**
 * Update-path counterpart of the factory's language choice: Markdown grammar for a Markdown
 * document, [EmptyLanguage] for plain text (M-31), so a `.txt` is drawn in the scheme's
 * TEXT_NORMAL (the theme's `editor.foreground`) with no token colours. The colour scheme is left
 * alone: plain text keeps the theme's text and background.
 * Runs on every update (every keystroke), so it changes nothing unless the language is wrong.
 * It never installs TextMate on an editor whose scheme is not a [TextMateColorScheme]: that means
 * TextMate setup failed in the factory, and the editor stays plain rather than retrying.
 * TextMateLanguage EXTENDS EmptyLanguage, hence the exact-class check for plain text.
 */
internal fun applyEditorLanguage(editor: CodeEditor, plainText: Boolean) {
    val current = editor.editorLanguage
    if (plainText && current.javaClass != EmptyLanguage::class.java) {
        editor.setEditorLanguage(EmptyLanguage())
    } else if (!plainText && current !is TextMateLanguage && editor.colorScheme is TextMateColorScheme) {
        editor.setEditorLanguage(TextMateLanguage.create("text.html.markdown", false))
    }
}

/**
 * Gutter polish: a divider colour + a subtle background tint so the line-number column reads
 * as a distinct gutter (Safeguard 4 — colours from the token layer, no hardcoded hex). Only keys
 * NOT driven by the TextMate theme are set here; theme-backed colours (foreground, selection,
 * line-number foreground) live in md-dark.json/md-amoled.json/md-light.json, since `applyVSCTheme`
 * overwrites any setColor for those.
 *
 * CRITICAL: These setColor calls must happen AFTER the TextMate theme is loaded via
 * applyVSCTheme, so they override any theme-backed keys. Non-theme keys like LINE_NUMBER_BACKGROUND
 * will survive, ensuring the gutter is legible on Light.
 */
private fun applyEditorTokenColors(scheme: EditorColorScheme, colorScheme: PilcrowColorScheme) {
    scheme.setColor(EditorColorScheme.LINE_DIVIDER, colorScheme.border.toArgb())
    scheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, colorScheme.gutterBg.toArgb())
    // The CURRENT line's number is drawn in the app accent so it stands out from the dim
    // others (pairs with the current-line band from `editor.lineHighlightBackground`). Like the
    // keys above, LINE_NUMBER_CURRENT is not driven by the TextMate VSC theme, so this setColor —
    // run AFTER applyVSCTheme — survives.
    scheme.setColor(EditorColorScheme.LINE_NUMBER_CURRENT, colorScheme.accent.toArgb())
}

/**
 * Fallback color scheme for the editor (no syntax highlighting).
 * Used if TextMate setup fails. Colors read from the active colorScheme.
 */
private fun createFallbackColorScheme(colorScheme: PilcrowColorScheme): EditorColorScheme {
    val scheme = EditorColorScheme()
    // Source colors from the token layer (Safeguard 4) — no hardcoded hex.
    scheme.setColor(
        io.github.rosemoe.sora.widget.schemes.EditorColorScheme.WHOLE_BACKGROUND,
        colorScheme.primaryBackground.toArgb(),
    )
    scheme.setColor(
        io.github.rosemoe.sora.widget.schemes.EditorColorScheme.TEXT_NORMAL,
        colorScheme.editorText.toArgb(),
    )
    scheme.setColor(
        io.github.rosemoe.sora.widget.schemes.EditorColorScheme.LINE_NUMBER,
        colorScheme.lineNumbers.toArgb(),
    )
    scheme.setColor(
        io.github.rosemoe.sora.widget.schemes.EditorColorScheme.LINE_NUMBER_BACKGROUND,
        colorScheme.gutterBg.toArgb(),
    )
    scheme.setColor(
        io.github.rosemoe.sora.widget.schemes.EditorColorScheme.SELECTION_INSERT,
        colorScheme.accent.toArgb(),
    )
    return scheme
}
