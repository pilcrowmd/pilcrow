// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.annotation.FontRes
import androidx.annotation.VisibleForTesting
import androidx.core.content.res.ResourcesCompat
import com.pilcrowmd.domain.markdown.AdmonitionFences
import com.pilcrowmd.domain.markdown.EmojiShortcode
import com.pilcrowmd.domain.markdown.EmojiShortcodes
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.rendering.selection.CopyMarkersPlugin
import com.pilcrowmd.rendering.selection.ReaderSelectionSwitch
import com.pilcrowmd.repository.RelativeImageResolver
import com.pilcrowmd.ui.theme.AmoledColorScheme
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.PilcrowTypography
import com.pilcrowmd.ui.theme.PrintCodeColorScheme
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.RenderProps
import io.noties.markwon.ext.latex.JLatexMathBlock
import io.noties.markwon.ext.latex.JLatexMathNode
import io.noties.markwon.ext.latex.JLatexMathPlugin
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.html.HtmlTag
import io.noties.markwon.html.tag.SimpleTagHandler
import io.noties.markwon.inlineparser.BackslashInlineProcessor
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import io.noties.markwon.syntax.Prism4jSyntaxHighlight
import io.noties.markwon.syntax.Prism4jTheme
import io.noties.markwon.syntax.SyntaxHighlightPlugin
import io.noties.prism4j.GrammarLocator
import io.noties.prism4j.Prism4j
import org.commonmark.node.Code
import org.commonmark.node.Node

/**
 * Singleton Markwon renderer configured with all rendering plugins.
 * Renders markdown to native Spannables (no WebView).
 * Handles CommonMark + GFM + per-language syntax highlighting + LaTeX math.
 * Gracefully degrades on unsupported syntax (Mermaid, wiki-links, etc.).
 * Emoji `:shortcodes:` paint as their emoji when [emoji] has the name (M-247, [EmojiShortcodePlugin]).
 *
 * Features:
 * - JLatexMathPlugin (ext-latex 4.6.2): renders math as native JLatexMath bitmaps, both as a
 *   standalone block and inline within a paragraph. Async executor prevents main-thread ANR;
 *   parse errors fall back gracefully to raw source (Safeguard 3).
 * - MarkwonInlineParserPlugin: registered before JLatexMathPlugin so the latter can hook its
 *   inline `$$…$$` processor into the inline parser (order matters). Also carries our
 *   [SingleDollarMathInlineProcessor] for inline `$…$`.
 * - FrontmatterPlugin: emits a styled `yaml` code block for leading `---...---` via a custom
 *   commonmark BlockParser — no source mutation, so char offsets stay aligned with the editor
 *   See Frontmatter.kt.
 * - Math delimiter policy: `$$…$$` (display, library) AND `$…$` (inline, our
 *   [SingleDollarMathInlineProcessor]). Single-`$` uses currency-disambiguation
 *   rules so `$`-prices stay literal; `\$` escapes a literal `$`. Both delimiters emit the same
 *   `JLatexMathNode`, so render/theme/async/PDF are shared. Parse-time only — never mutates
 *   source (Safeguard 2; preserves search/editor offset parity). `\(…\)` (inline) and `\[…\]`
 *   (display) come from [BracketMathInlineProcessor] and [BracketMathPlugin], by the same rules object
 *   (S8-A181).
 *
 * Copy affordance is NOT a plugin here — it is a pinned overlay button rendered by
 * FencedCodeBlockEntry. The old CodeBlockCopyPlugin overrode the FencedCodeBlock visitor and
 * dropped the code content (rendered only "[Copy]"), so it was removed.
 */
class MarkwonRenderer(
    private val context: Context,
    // The words the reader paints that are not in the document; the same instance search is given.
    val words: ReaderWords,
    // M-93: resolves `images/x.png` against the note's granted folder. Null: relative images never load.
    private val relativeImages: RelativeImageResolver? = null,
    // M-247: the `:shortcode:` table, the same instance search is given. NONE leaves every name literal.
    private val emoji: EmojiShortcodes = EmojiShortcodes.NONE,
) {

    /** M-93: the note on screen, which relative image paths are read against. Set by the reader. */
    val imageBase = ImageBase()

    /** S8-A89: which pictures the PDF export can print; set by the exporter. Shared by the export's instances. */
    internal val printPictures = PrintPictures()

    // Lazy singleton: configure once, reuse for all renders.
    // The plugin chain is built by [buildPilcrowMarkwon] so a test can construct an identical,
    // pre-warm-free instance. Markwon's InlineProcessors are stateful and shared by every parse on an
    // instance, so concurrent parses on one instance race; the init{} pre-warm below never parses (M-114).
    //
    // M-135: a Markwon instance bakes its code colours in when it is built, so there is one instance
    // per screen theme, each built once. [markwon] is the Dark one. The screen asks for the instance
    // matching the active scheme through [markwonFor]; nothing is shared or mutated between them, so
    // a theme toggle only switches which instance the adapter is built with.
    val markwon: Markwon by lazy {
        buildPilcrowMarkwon(
            context,
            DarkColorScheme,
            images = images,
            emoji = emoji,
            words = words,
            formulaSizes = formulaSizes,
        )
    }

    /**
     * M-136: TextMate colours for the languages Prism4j has no grammar for. One per process, shared by
     * the reader and the PDF, so each grammar loads once and the run cache serves both.
     */
    val codeHighlighter: TextMateCodeHighlighter by lazy { TextMateCodeHighlighter(context.assets::open) }

    /**
     * Issue #17: Prism4j colours, off Main, for a Prism4j-language block Markwon leaves plain: a piece of
     * a long block in the reader, a block over [MAX_HIGHLIGHT_CHARS] in the PDF. Shared like [codeHighlighter].
     */
    val prism4jHighlighter: Prism4jCodeHighlighter by lazy { Prism4jCodeHighlighter() }
    private val lightMarkwon: Markwon by lazy {
        buildPilcrowMarkwon(
            context,
            LightColorScheme,
            images = images,
            emoji = emoji,
            words = words,
            formulaSizes = formulaSizes,
        )
    }

    // M-92: AMOLED's own instance, since its page (the task-list tick) differs from Dark's.
    private val amoledMarkwon: Markwon by lazy {
        buildPilcrowMarkwon(
            context,
            AmoledColorScheme,
            images = images,
            emoji = emoji,
            words = words,
            formulaSizes = formulaSizes,
        )
    }

    // M-93: one image loader for every screen instance, so its memory cap covers them all. The PDF
    // export's instances get none and keep the alt text, as before.
    private val images: ReaderImages by lazy {
        ReaderImages(MarkdownImageLoader.createImageLoader(context, relativeImages = relativeImages), imageBase)
    }

    /** S8-A200: reads the sizes of a note's pictures ([destinations]) before the reader comes to them. */
    suspend fun measurePictures(noteUri: Uri?, destinations: List<String>) {
        if (destinations.isNotEmpty()) images.measure(context, noteUri, destinations)
    }

    // S8-A201: one for every screen instance, so a change of theme or text size keeps every formula's height.
    private val formulaSizes = FormulaSizes()

    /** S8-A201: measures a note's [formulas] at the reading scale [fontScale] before the reader comes to them. */
    suspend fun measureFormulas(formulas: List<String>, fontScale: Float) {
        if (formulas.isNotEmpty()) formulaSizes.measure(formulas, mathTextSizePx(context, fontScale))
    }

    // The PDF export's instance: code in Light's code colours, whatever the app theme (M-178; see
    // [buildPrintMarkwon]). Built lazily, on the first export.
    val printMarkwon: Markwon by lazy {
        buildPrintMarkwon(context, emoji = emoji, words = words, pictures = printPictures)
    }

    // M-121: the export's instance for the last non-default reading size. One is enough: an export
    // runs at one size, and the next export at that size reuses it.
    private var scaledPrint: Pair<Float, Markwon>? = null

    // The export's instance for the last "Match app theme" colours and size; one is enough, as above.
    private var themedPrint: Pair<Pair<PilcrowColorScheme, Float>, Markwon>? = null

    // S8-A176: the export's instance for the last colours and size with code ligatures off, likewise.
    private var plainCodePrint: Pair<Pair<PilcrowColorScheme, Float>, Markwon>? = null

    /**
     * The export's instance with its maths sized for [fontScale]. The plugin starts its own render of
     * each formula when a block is bound, and it can land after the export's synchronous one, so its
     * size must be the reading size too, or which of the two wins would decide the size in the PDF.
     */
    fun printMarkwonFor(
        fontScale: Float,
        codeColors: PilcrowColorScheme = PrintCodeColorScheme,
        // S8-A176: false draws the code as typed, with no ligatures.
        codeLigatures: Boolean = true,
    ): Markwon {
        if (!codeLigatures) {
            val key = codeColors to fontScale
            return synchronized(this) {
                plainCodePrint?.takeIf { it.first == key }?.second
                    ?: buildPrintMarkwon(
                        context,
                        fontScale,
                        emoji,
                        words,
                        codeColors,
                        printPictures,
                        codeLigatures = false,
                    ).also { plainCodePrint = key to it }
            }
        }
        if (codeColors !== PrintCodeColorScheme) {
            val key = codeColors to fontScale
            return synchronized(this) {
                themedPrint?.takeIf { it.first == key }?.second
                    ?: buildPrintMarkwon(context, fontScale, emoji, words, codeColors, printPictures)
                        .also { themedPrint = key to it }
            }
        }
        if (fontScale == 1f) return printMarkwon
        return synchronized(this) {
            scaledPrint?.takeIf { it.first == fontScale }?.second
                ?: buildPrintMarkwon(
                    context,
                    mathScale = fontScale,
                    emoji = emoji,
                    words = words,
                    pictures = printPictures,
                )
                    .also { scaledPrint = fontScale to it }
        }
    }

    /**
     * M-121: instances for reading sizes other than 100%, and for a code font other than the default
     * set's (pilcrow#52), a few kept. JLatexMath takes its text size once, when the plugin is built, so an
     * equation can only follow the reading size from an instance built for that size; the code font is
     * baked in the same way. Every other block sizes itself from the adapter's font scale and is
     * unaffected by which instance renders it. Access-ordered, so the ones in use stay cached.
     */
    private val otherInstances = object : LinkedHashMap<InstanceKey, Markwon>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<InstanceKey, Markwon>) =
            size > OTHER_INSTANCES_KEPT
    }

    private data class InstanceKey(
        val scheme: PilcrowColorScheme,
        val fontScale: Float,
        @FontRes val codeFont: Int,
        val codeLigatures: Boolean,
    )

    /**
     * The instance whose code colours match [colorScheme], whose maths is sized for [fontScale] and whose
     * code is in [codeFont], with its ligatures on or off ([codeLigatures], S8-A176) — the reader's entry
     * point. At 100% in the default code font with ligatures on it is the same instance as before M-121. A
     * scheme that is not one of the three screen schemes gets Dark's, as it always has.
     */
    fun markwonFor(
        colorScheme: PilcrowColorScheme,
        fontScale: Float = 1f,
        @FontRes codeFont: Int = FontSets.DEFAULT.monoRegular,
        codeLigatures: Boolean = true,
    ): Markwon {
        val scheme = when {
            colorScheme === LightColorScheme -> LightColorScheme
            colorScheme === AmoledColorScheme -> AmoledColorScheme
            else -> DarkColorScheme
        }
        if (fontScale == 1f && codeFont == FontSets.DEFAULT.monoRegular && codeLigatures) {
            return when {
                scheme === LightColorScheme -> lightMarkwon
                scheme === AmoledColorScheme -> amoledMarkwon
                else -> markwon
            }
        }
        return synchronized(otherInstances) {
            otherInstances.getOrPut(InstanceKey(scheme, fontScale, codeFont, codeLigatures)) {
                buildPilcrowMarkwon(
                    context,
                    scheme,
                    mathScale = fontScale,
                    images = images,
                    emoji = emoji,
                    words = words,
                    codeFont = codeFont,
                    codeLigatures = codeLigatures,
                    formulaSizes = formulaSizes,
                )
            }
        }
    }

    // M-172: the reader's whole-document parse runs off Main, on an instance of its OWN. Markwon's
    // inline processors are stateful, so this instance must never parse concurrently with anything
    // (the pre-warm below, the export, a second reader parse) — hence a dedicated instance and the
    // lock. The parse tree does not depend on the colour scheme or the maths size (those are render
    // time), so the one Dark-built instance serves every theme and scale.
    // M-247: with the emoji table, since `:shortcode:` becomes a node at parse time.
    private val readerParseMarkwon: Markwon by lazy { buildPilcrowMarkwon(context, emoji = emoji, words = words) }

    /** Parse [content] for the reader, with the reader's full plugin chain. Thread-safe; blocking. */
    fun parseForReader(content: String): Node = synchronized(readerParseMarkwon) { readerParseMarkwon.parse(content) }

    /**
     * [parseForReader] for the [start] of a document whose `:::` openers close as [fences] says: a fence may
     * be closed past the end of [start] (S8-A180, `ParseMarkdownHeadingsUseCase.readerBlockForOffset`).
     */
    fun parseStartForReader(start: String, fences: AdmonitionFences): Node =
        CalloutPlugin.withFences(fences) { parseForReader(start) }

    /**
     * How the TOC reads an inline node of [parseForReader]'s tree: an inline formula (`$…$`, `\(…\)`, …)
     * as its source without the delimiters, so `## The $O(n)$ bound` lists as "The O(n) bound"; an
     * emoji shortcode as the name written in the source, so `# Done :tada:` lists as "Done :tada:"
     * (M-247). Anything else: null, read through its children.
     */
    fun readerInlineText(node: Node): String? = when (node) {
        is JLatexMathNode -> node.latex()
        is EmojiShortcode -> ":${node.alias}:"
        else -> null
    }

    // The font pre-warm (see init) runs on this thread. Retained ONLY so a test can deterministically
    // await it ([awaitFontPreWarm]). Production never joins it: the warm-up stays fully asynchronous.
    //
    // M-114: it must never PARSE on an instance the reader uses. Markwon hands one set of inline
    // processors to every parse on an instance, and each keeps the text and position of the parse in
    // progress in its own fields, so a warm-up parse here could swap them under a reader parse on the
    // main thread (StringIndexOutOfBounds in SingleDollarMathInlineProcessor). So it builds [markwon]
    // off the main thread, as before (the lazy holder is synchronized; building is not parsing), and
    // warms JLatexMath by building one formula directly. Equivalent: the only JLatexMath work the old
    // `toMarkdown("$$1$$")` did synchronously was the same TeXFormula parse, behind the same check.
    private val preWarmThread = Thread {
        try {
            // Build first: the build installs the macro limit, which must precede any formula.
            markwon
            MathSourceFallbackPlugin.warmUp()
            // M-247: read the shortcode table here too, so the first `:name:` on screen does not
            // read the asset on the main thread.
            emoji.matchAt(":smile:", 0)
        } catch (e: Exception) {
            Log.w("MarkwonRenderer", "font pre-warm failed (acceptable): ${e.message}")
        }
    }

    init {
        // Font pre-warm: build a dummy formula on a background thread at app init
        // to load JLatexMath fonts (~100-300ms). Prevents first real formula from stuttering.
        preWarmThread.start()
    }

    /**
     * Test-only: block until the init{} font pre-warm has finished, so a test starts with [markwon]
     * built and JLatexMath warmed. No-op in production (never called there); the warm-up itself
     * remains asynchronous.
     */
    @VisibleForTesting
    internal fun awaitFontPreWarm(timeoutMillis: Long = PRE_WARM_JOIN_TIMEOUT_MS) {
        preWarmThread.join(timeoutMillis)
        // Fail fast + clearly if the pre-warm hasn't finished (e.g. a bogged CI machine), rather than
        // letting a test proceed against a half-warmed renderer.
        check(!preWarmThread.isAlive) { "Font pre-warm did not complete within $timeoutMillis ms" }
    }

    private companion object {
        const val PRE_WARM_JOIN_TIMEOUT_MS = 5_000L

        /** The size and font in use and the ones just left, so a pinch back is instant. */
        const val OTHER_INSTANCES_KEPT = 4
    }
}

/**
 * Build the Pilcrow Markwon instance (full plugin chain). Extracted from [MarkwonRenderer] so
 * tests can build an identical instance without the init{} font pre-warm thread. Production always goes
 * through [MarkwonRenderer.markwonFor] (or [MarkwonRenderer.printMarkwon] for the PDF).
 */
/**
 * The PDF export's instance: code in Light's colours on a light panel, with the same grammar names as
 * the screen, so `diff` and `patch` blocks are coloured too (M-178). It still reads the info string's
 * first word, so a fence with attributes keeps its colours (M-243). This instance reads only the code
 * colours of [PrintCodeColorScheme] and its link colour, which is Print's (M-219); every other PDF
 * colour comes from the export itself. Its level-1 and level-2 heading rules end at the text's edge
 * (M-191, [PrintHeadingRulePlugin]).
 */
@Suppress("LongParameterList") // One per way the export differs: maths size, emoji, words, colours, pictures.
internal fun buildPrintMarkwon(
    context: Context,
    mathScale: Float = 1f,
    emoji: EmojiShortcodes = EmojiShortcodes.NONE,
    // Production passes the container's words (MarkwonRenderer); English is for tests.
    words: ReaderWords = ReaderWords.ENGLISH,
    // "Match app theme" passes the theme here. Its maths must then not be left to the library's default
    // black, since the plugin's own render can land after the export's and would vanish on a dark page.
    codeColors: PilcrowColorScheme = PrintCodeColorScheme,
    // S8-A89: the export's pictures. Null (the default) prints every image as its alt text.
    pictures: PrintPictures? = null,
    // S8-A176: false draws the code as typed, with no ligatures.
    codeLigatures: Boolean = true,
): Markwon = buildPilcrowMarkwon(
    context,
    codeColors,
    AliasGrammarLocator(),
    mathScale,
    layoutWidthHeadingRule = true,
    emoji = emoji,
    words = words,
    mathTextColor = codeColors.primaryText.toArgb().takeIf { codeColors !== PrintCodeColorScheme },
    forPrint = true,
    printPictures = pictures,
    codeLigatures = codeLigatures,
)

/**
 * The source of a formula of the reader's tree ([MarkwonRenderer.parseForReader]), inline or display, without
 * its delimiters; null for any other node. The reader draws a formula as a picture, so search counts no text
 * in it (S8-A94, it walks this tree). The Statistics count reads it too (issue #51): a formula is no words,
 * its characters add to the reading time. It is the text of the note also after the formula was drawn, which
 * rewrites some in the tree ([CeMacroShimPlugin]); search finds the formula in the note by it (S8-A209).
 */
fun readerFormulaSource(node: Node): String? {
    // Read before asking for what was written: that is kept before the node changes.
    val latex = when (node) {
        is JLatexMathNode -> node.latex()
        is JLatexMathBlock -> node.latex()
        else -> null
    }
    return latex?.let { CeMacroShimPlugin.sourceOf(node) ?: it }
}

/**
 * Task-list boxes (M-219): fill and outline from [PilcrowColorScheme.link], tick in the page colour.
 */
private fun taskListPlugin(colorScheme: PilcrowColorScheme): TaskListPlugin {
    val link = colorScheme.link.toArgb()
    return TaskListPlugin.create(link, link, colorScheme.primaryBackground.toArgb())
}

// One parameter per way the instances differ: theme, grammars, maths size, images, print.
@Suppress("LongParameterList", "LongMethod")
internal fun buildPilcrowMarkwon(
    context: Context,
    colorScheme: PilcrowColorScheme = DarkColorScheme,
    grammarLocator: GrammarLocator = AliasGrammarLocator(),
    // M-121: the reading size. Only JLatexMath needs it here; every other block is sized by its
    // adapter entry from the same scale.
    mathScale: Float = 1f,
    // M-93: draws markdown images through these. Null leaves them as alt text (the PDF).
    images: ReaderImages? = null,
    // M-191: the PDF's heading rule ends at the text's edge, not at the scaled page canvas's width.
    layoutWidthHeadingRule: Boolean = false,
    // M-247: `:shortcode:` names to paint as emoji. NONE (the default) leaves every name literal.
    emoji: EmojiShortcodes = EmojiShortcodes.NONE,
    // Production passes the container's words (MarkwonRenderer); English is for tests.
    words: ReaderWords = ReaderWords.ENGLISH,
    // The maths colour for the plugin's own render; null keeps the library's default.
    mathTextColor: Int? = null,
    // M-76: the PDF keeps superscript footnote markers; the reader draws them boxed.
    forPrint: Boolean = false,
    // S8-A89: set for the PDF only; images it can print become picture spans.
    printPictures: PrintPictures? = null,
    // pilcrow#52: the font set's code font. The PDF prints in the default set, so it keeps the default here.
    @FontRes codeFont: Int = FontSets.DEFAULT.monoRegular,
    // S8-A176: false sets the code's font features to none, so `->` is drawn as typed. True sets nothing.
    codeLigatures: Boolean = true,
    // S8-A201: the sizes of the formulas seen, for the reader to keep their place. Null keeps none (the PDF).
    formulaSizes: FormulaSizes? = null,
): Markwon {
    // Prism4j over the kapt-generated grammars, plus the diff/patch aliases unless told otherwise
    val prism4j = Prism4j(grammarLocator)

    // JLatexMath's text size in pixels: the 17sp body size at the reading scale (M-121)
    val baseFontSizePx = mathTextSizePx(context, mathScale)

    val builder = Markwon.builder(context)
        // NEW-11: passed first so its post-processor is the parser's first and sees the tree before any
        // recursive one (task lists) does. RegistryImpl still moves CorePlugin ahead of it, but CorePlugin
        // adds no post-processor.
        .usePlugin(NestingLimitPlugin())
        // GitHub #35: no CorePlugin here. Markwon.builder() already adds one; a second instance
        // re-registered every core visitor and ran its set-text hooks twice (it also hid the old autolink listener).
        // M-159 / M-173: "#heading" links jump in the reader; no link tap can leave the app wrongly or crash it.
        .usePlugin(ReaderLinkResolverPlugin())
        // M-119: CorePlugin's ListItem visitor MUTATES the parsed tree as it renders, advancing
        // each ordered list's start number by one per item. The reader re-renders the same Node
        // objects on every bind, so the numbers climbed. This plugin snapshots and restores them.
        // Registration order is IRRELEVANT here: Markwon runs every plugin's beforeRender, THEN
        // node.accept(visitor), THEN every plugin's afterRender (MarkwonImpl.render), so the
        // mutation always lands between the two phases whatever the order. Placed next to
        // CorePlugin because that is the plugin it compensates for, not because it must be.
        .usePlugin(OrderedListRebindPlugin())
        // M-232: a `1)` list draws `1)`, not `1.`. After CorePlugin, whose list factory it replaces.
        .usePlugin(OrderedListDelimiterPlugin())
        // S8-A106: the rest of a list item cut across blocks has the indent and no second marker.
        .usePlugin(ListContinuationPlugin())
        // M-164: heading sizes H1–H6 relative to the body size.
        .usePlugin(HeadingScalePlugin())
        // pilcrow#52: code in the font set's code font. After CorePlugin, whose code span factories it replaces.
        .usePlugin(
            CodeFontPlugin(
                ResourcesCompat.getFont(context, codeFont) ?: Typeface.MONOSPACE,
                codeLigatures,
                layoutWidthFrame = forPrint,
            ),
        )
        // M-191: after CorePlugin, whose heading span factory it replaces.
        .apply { if (layoutWidthHeadingRule) usePlugin(PrintHeadingRulePlugin()) }
        // Render leading `---…---` as a styled `yaml` code block via a custom
        // BlockParser (no source mutation → char offsets stay aligned with the editor).
        .usePlugin(FrontmatterPlugin())
        // Footnote definitions: `[^label]: body` becomes a container block instead of a stray
        // paragraph (or, for a single-token body, a bogus link reference definition).
        .usePlugin(FootnotePlugin(forPrint, context.resources.displayMetrics.density))
        // M-161: GitHub alerts (`> [!NOTE]`), already turned into CalloutBlocks by ReaderDocument;
        // M-251: also registers the `!!!`/`:::` admonition block parser, which builds them directly.
        .usePlugin(CalloutPlugin(words))
        // GFM: tables, strikethrough, task lists. M-17: wrapped so a single cell renders its own
        // content, for the reader's one-TextView-per-cell tables (TableBlockEntry).
        .usePlugin(TableCellRenderPlugin(TablePlugin.create(context)))
        .usePlugin(StrikethroughPlugin.create())
        .usePlugin(taskListPlugin(colorScheme))
        // M-163: what a copy across blocks writes for a list item's marker. The PDF copies nothing.
        .apply { if (ReaderSelectionSwitch.acrossBlocks && !forPrint) usePlugin(CopyMarkersPlugin()) }
        // Autolinks (GitHub #35): bare web and e-mail addresses only, never a link's own text.
        .usePlugin(BareUrlLinkPlugin())
        // M-93: local images. After CorePlugin, whose image visitor it replaces.
        .apply {
            if (images != null) {
                val loader =
                    MarkdownImageLoader(context, images.loader, colorScheme, mathScale, images.base, images.sizes)
                usePlugin(MarkdownImagesPlugin(loader))
            }
        }
        // Enable the inline parser so JLatexMathPlugin can hook its inline `$$…$$` processor in.
        // Must come before JLatexMathPlugin (order matters). We also register our own single-`$`
        // processor here (the lambda form keeps the default inline processors). The backslash-escape one,
        // which consumes `\$` before our processor sees it, is replaced by ours, which also reads
        // `\(…\)` and `\[…\]` (S8-A181).
        .usePlugin(
            MarkwonInlineParserPlugin.create {
                it.excludeInlineProcessor(BackslashInlineProcessor::class.java)
                it.addInlineProcessor(BracketMathInlineProcessor())
                it.addInlineProcessor(SingleDollarMathInlineProcessor())
            },
        )
        .usePlugin(BracketMathPlugin())
        // M-247: `:shortcode:` → emoji, a processor on `:` hooked into the inline parser above.
        .usePlugin(EmojiShortcodePlugin(emoji))
        // S8-A88: `==marked==`, a delimiter processor on the same inline parser.
        .usePlugin(HighlightPlugin(colorScheme))

    // LaTeX math rendering via JLatexMath
    // Async executor prevents main-thread ANR; error handler provides graceful fallback
    try {
        // mhchem \ce{…} shim: rewrites math-node latex payloads in beforeRender so chemistry
        // renders instead of raw-dumping the whole equation (JLaTeXMath has no mhchem).
        // Registered with JLatexMathPlugin — without it there are no math nodes to rewrite.
        builder.usePlugin(CeMacroShimPlugin())
        // Issue #9: `cases` columns get amsmath's \quad gap instead of the library's negative space.
        installJLatexMathEnvironments()
        // A recursive \newcommand would otherwise expand for ever; this makes it a parse error,
        // so the formula shows its source like any other that fails (Safeguard 3).
        MacroExpansionLimit.install()
        // M-260: a formula that fails to parse is shown as plain, wrapping source text instead of
        // the plugin's one-line placeholder, which runs off the screen.
        val mathPlugin =
            JLatexMathPlugin.create(baseFontSizePx) { jlatexBuilder ->
                mathTextColor?.let { jlatexBuilder.theme().textColor(it) }
                jlatexBuilder
                    .inlinesEnabled(true) // render `$$…$$` inline within a paragraph
                    .blocksEnabled(true) // Enable block $$…$$ (rendered via inline or LatexBlockEntry)
                    .blocksLegacy(false) // Use 4.3.0+ parsing
                    .errorHandler { latex, error ->
                        // Graceful fallback (Safeguard 3): return null to render raw $…$ text
                        // instead of crashing the adapter. The error is logged in the span layer.
                        Log.w("JLatexMath", mathRejectedLog(latex, error))
                        formulaSizes?.forget(latex) // its source shows again, not an empty place
                        null
                    }
                    // Async rendering: use a background executor (the common pool) to avoid ANR on main thread
                    // This prevents the app from freezing while JLatexMath renders math bitmaps.
                    .executorService(MathLibraryLock.executor)
                // Color: JLatexMath text must be primaryText, not default (black)
                // Use JLatexMathTheme or equivalent to set the color token
                // (theme API will be integrated when the plugin is called)
            }
        builder.usePlugin(MathSourceFallbackPlugin(mathPlugin, formulaSizes?.let { FormulaRoom(it, baseFontSizePx) }))
    } catch (e: Exception) {
        // If ext-latex is missing or incompatible, log and skip it
        Log.e("MarkwonRenderer", "failed to load JLatexMathPlugin: ${e.message}")
    }

    return builder
        // Per-language syntax highlighting, coloured from the scheme's code tokens
        .usePlugin(CappedSyntaxHighlightPlugin(prism4j, PilcrowTheme(colorScheme)))
        // Must follow SyntaxHighlightPlugin: overrides its single code background with separate
        // inline and fenced-block backgrounds.
        .usePlugin(CodeSurfacePlugin(colorScheme))
        // S8-A48: bold in the scheme's strong-text colour (Dark and AMOLED only; Light and the PDF add nothing).
        .usePlugin(StrongTextColourPlugin(colorScheme))
        .apply { if (printPictures != null) usePlugin(PrintPicturePlugin(printPictures)) }
        // Limited HTML (<br>, <sub>, <sup> and the like). `<details>` is NOT handled here: this plugin
        // would only strip its tags. The reader draws it as a collapsible section (M-161, DetailsState).
        // M-226: wrapped so a `<table>` block paints its caption and rows on lines of their own.
        .usePlugin(HtmlTablePlugin(htmlPlugin()))
        .build()
}

/**
 * Issue #13: Markwon's Prism4j path colours a block on the main thread when the block is bound, and
 * building its spans grows faster than the block. Only a block of at most [MAX_HIGHLIGHT_CHARS] is
 * coloured here. The value is measured on the S24+: a 10,000-char json block held the main thread
 * about 0.6 s, 15,000 about 1.2 s and 19,000 about 2 s (NEW-99a).
 *
 * A longer block is still coloured in full, elsewhere (issue #17): the reader cuts it into pieces
 * ([com.pilcrowmd.domain.markdown.CodeBlockSplitter], which uses the same limit) and colours the whole
 * block off Main ([Prism4jCodeHighlighter]); the PDF colours it the same way on the export's thread.
 */
private class CappedSyntaxHighlightPlugin(private val prism4j: Prism4j, private val theme: Prism4jTheme) :
    SyntaxHighlightPlugin(prism4j, theme, null) {
    override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
        builder.syntaxHighlight(CappedPrism4jHighlight(prism4j, theme))
    }
}

private class CappedPrism4jHighlight(prism4j: Prism4j, theme: Prism4jTheme) :
    Prism4jSyntaxHighlight(prism4j, theme, null) {
    override fun highlight(info: String?, code: String): CharSequence =
        if (code.length > MAX_HIGHLIGHT_CHARS) code else super.highlight(info, code)
}

internal const val MAX_HIGHLIGHT_CHARS = com.pilcrowmd.domain.markdown.CodeBlockSplitter.LONG_BLOCK_CHARS

/**
 * HtmlPlugin with its default handlers, plus `<code>` (M-246) and `<kbd>` (M-245) drawn as inline code, and the
 * rows of a table marked for the PDF (S8-A192).
 */
private fun htmlPlugin(): HtmlPlugin = HtmlPlugin.create {
    it.addHandler(InlineCodeTagHandler("code")).addHandler(InlineCodeTagHandler("kbd"))
        .addHandler(HtmlTableRowTagHandler())
}

/**
 * M-246 / M-245: an HTML [tagName] gets exactly the span(s) Markdown inline code gets, so its typeface,
 * size and background match `` `x` `` (the background is [PilcrowColorScheme.inlineCodeBg]). No
 * colour of its own.
 */
private class InlineCodeTagHandler(private val tagName: String) : SimpleTagHandler() {
    override fun getSpans(configuration: MarkwonConfiguration, renderProps: RenderProps, tag: HtmlTag): Any? =
        configuration.spansFactory().get(Code::class.java)?.getSpans(configuration, renderProps)

    override fun supportedTags(): Collection<String> = listOf(tagName)
}

/** JLatexMath's text size: the body size at the reading scale [mathScale] (M-121). */
private fun mathTextSizePx(context: Context, mathScale: Float) =
    PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * context.resources.displayMetrics.density * mathScale

/** M-93: what the reader's images need — the shared Coil instance, and the note they are relative to. */
class ReaderImages(val loader: coil.ImageLoader, val base: ImageBase) {
    /** S8-A200: shared too, so a change of theme or text size keeps every picture's height. */
    internal val sizes = PictureSizes()
}
