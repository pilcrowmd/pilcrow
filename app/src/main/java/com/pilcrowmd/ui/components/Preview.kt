// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.net.Uri
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.R
import com.pilcrowmd.domain.folders.OpenFileLine
import com.pilcrowmd.domain.markdown.FootnoteDefinitionBlock
import com.pilcrowmd.domain.markdown.HeadingAnchors
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.ScrollPercent
import com.pilcrowmd.domain.model.SearchMatch
import com.pilcrowmd.rendering.AnchorTargets
import com.pilcrowmd.rendering.ButtonNameHandler
import com.pilcrowmd.rendering.CodeHighlighting
import com.pilcrowmd.rendering.DetailsDecoration
import com.pilcrowmd.rendering.DetailsState
import com.pilcrowmd.rendering.MarkwonRenderer
import com.pilcrowmd.rendering.MermaidDiagrams
import com.pilcrowmd.rendering.NoteLinkHandler
import com.pilcrowmd.rendering.ParagraphSeamState
import com.pilcrowmd.rendering.ReaderLayoutManager
import com.pilcrowmd.rendering.RecyclerAdapterEntries
import com.pilcrowmd.rendering.SearchHighlight
import com.pilcrowmd.rendering.SecondFingerEndsSelection
import com.pilcrowmd.rendering.applyReaderJumpBehaviour
import com.pilcrowmd.rendering.cancelReaderJump
import com.pilcrowmd.rendering.clearReaderHighlight
import com.pilcrowmd.rendering.documentOverflowsViewport
import com.pilcrowmd.rendering.endBlockSelection
import com.pilcrowmd.rendering.mermaid.MermaidDiagramRenderer
import com.pilcrowmd.rendering.mermaid.MermaidDiagramRequest
import com.pilcrowmd.rendering.mermaid.MermaidStyle
import com.pilcrowmd.rendering.readerBodyLineHeightPx
import com.pilcrowmd.rendering.revealBlockInViewport
import com.pilcrowmd.rendering.scrollToDocumentEnd
import com.pilcrowmd.rendering.selection.ReaderSelectionController
import com.pilcrowmd.rendering.selection.ReaderSelectionSwitch
import com.pilcrowmd.rendering.setFootnoteTapHandler
import com.pilcrowmd.rendering.setImageTapHandler
import com.pilcrowmd.rendering.setReaderBodyLineHeight
import com.pilcrowmd.rendering.smoothJumpTo
import com.pilcrowmd.storage.ScrollAnchor
import com.pilcrowmd.ui.theme.FontSet
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.PilcrowTypography
import com.pilcrowmd.ui.theme.mdColors
import io.noties.markwon.Markwon
import io.noties.markwon.recycler.MarkwonAdapter
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Block-level Markdown preview.
 *
 * Each top-level Markdown block is its own RecyclerView item (markwon-recycler / MarkwonAdapter):
 * prose blocks wrap to the viewport, while wide tables and fenced code blocks each render into
 * their own HorizontalScrollView and pan sideways independently. View recycling keeps
 * very large files (~5,000 lines) scrolling smoothly.
 *
 * Scroll preservation: the RecyclerView owns vertical scrolling. Position is
 * reported as a [ScrollAnchor] (first-visible-item index + that item's pixel offset) through
 * `onScrollChanged`, and restored via `LinearLayoutManager.scrollToPositionWithOffset` — robust to
 * block heights changing between sessions, unlike a single absolute pixel offset.
 *
 * IMPORTANT: `update` runs on EVERY recomposition. So every side effect here is guarded to fire
 * ONLY when its own input actually changes — otherwise a recomposition while scrolling would re-run
 * setMarkdown / smoothScroll and destroy the scroll experience.
 *
 * Search highlighting is applied at BIND time by ProseBlockEntry via a shared
 * [SearchHighlight] (survives recycling); this composable just updates it and calls
 * notifyDataSetChanged when the search state changes.
 */
@Composable
// Baselined before S8-A40; the signature is the baseline key, so the new openFile
// parameter needs this suppress.
@Suppress("LongParameterList", "CyclomaticComplexMethod")
fun MarkdownPreview(
    modifier: Modifier = Modifier,
    // What to paint, prepared off the main thread by the ViewModel (M-172): this composable never
    // parses. Null = not ready yet (the reader shows its background, then a progress indicator).
    model: ReaderModel?,
    renderer: MarkwonRenderer,
    mermaidRenderer: MermaidDiagramRenderer,
    fontScale: Float = 1.0f,
    fontSet: FontSet = FontSets.DEFAULT,
    wrapCodeLines: Boolean = false,
    // GitHub #53: false draws the code as typed. The caller passes what the font set allows (drawsCodeLigatures).
    codeLigatures: Boolean = true,
    scrollPosition: ScrollAnchor = ScrollAnchor(),
    onScrollChanged: (ScrollAnchor) -> Unit = {},
    onFontScaleChange: (Float) -> Unit = {},
    searchMatches: List<SearchMatch> = emptyList(),
    currentMatchIndex: Int = 0,
    jumpPosition: Int = -1,
    jumpSeq: Int = 0,
    // M-184: called with [jumpSeq] once that jump has been performed, so the caller can drop it.
    onJumpHandled: (Int) -> Unit = {},
    // Edit to Read with the keyboard open: the block the caret sat in, to bring above the keyboard
    // once per [caretRevealSeq]. Acknowledged through [onCaretRevealHandled] whether or not the
    // keyboard turned out to be open ([imeVisible]), so a reader composed later never replays it.
    caretRevealBlock: Int = -1,
    caretRevealSeq: Int = 0,
    onCaretRevealHandled: (Int) -> Unit = {},
    imeVisible: Boolean = false,
    // Issue #15: the user moved the reader (a drag or fling, a jump button, a heading or search
    // jump), and what sits under the middle of the screen (block, how far down it, screen height).
    onReaderMoved: () -> Unit = {},
    onReaderMiddleChanged: (block: Int, fraction: Float, viewportHeight: Int) -> Unit = { _, _, _ -> },
    // M-93: the note on screen, which `images/x.png` is read against; null leaves relative images
    // as placeholders. [imageAccessKey] changes when the granted folders do, which re-renders the
    // pictures; [onImageTap] is a tap on a relative-image placeholder ("Tap to show").
    documentUri: Uri? = null,
    // S8-A90: the open document's identity. A reload of the same file is a new document: it lands on
    // the place stored when it was read again (the live position), not on the one from the first open.
    documentKey: Any? = null,
    imageAccessKey: String = "",
    onImageTap: () -> Unit = {},
    // M-160: a tap on a scheme-less link; true when the screen handles it (a note in an added folder).
    onNoteLink: (String) -> Boolean = { false },
    // M-160: this note was opened by a followed link: land on this heading (raw fragment), or at the
    // top when it is empty or names no heading (K3). [onLanded] is called once it has been applied.
    landOn: String? = null,
    onLanded: () -> Unit = {},
    // The line that names the open file, above the first block; scrolls away with the text. Null shows none.
    openFile: OpenFileLine? = null,
    // S8-A144 T10, S8-A159: the width of the text, in dp, on a wide screen; the list keeps its whole width
    // (a swipe in the margins still scrolls) and the text is centred in it. Null: the full width.
    maxTextWidthDp: Int? = null,
) {
    val currentOnImageTap = rememberUpdatedState(onImageTap)
    val currentOnNoteLink = rememberUpdatedState(onNoteLink)
    val currentOnJumpHandled = rememberUpdatedState(onJumpHandled)
    val currentOnCaretRevealHandled = rememberUpdatedState(onCaretRevealHandled)
    val currentImeVisible = rememberUpdatedState(imeVisible)
    val currentOnReaderMoved = rememberUpdatedState(onReaderMoved)
    val currentOnReaderMiddleChanged = rememberUpdatedState(onReaderMiddleChanged)
    // Captured once per composition-entry, so re-entering Reader mode (or rotating) restores the
    // saved offset without fighting live scroll updates. Again for each document (M-160): a note opened
    // in place of another (a followed link, Back) restores ITS saved place, not the first note's.
    val initialScroll = remember(documentUri, documentKey) { scrollPosition }
    // The model the adapter currently shows, by identity (a model is never compared by value).
    val lastModel = remember { mutableStateOf<ReaderModel?>(null) }
    // M-160: a restore or landing posted but not yet run. The model of the same text being swapped
    // (the bare links arriving) re-applies it; once it has run, the swap keeps the live position.
    val pendingRestore = remember { PendingRestore() }

    // Shared with ProseBlockEntry; colors come from the token layer (Safeguard 4).
    val c = mdColors()
    val searchHighlight = remember {
        SearchHighlight(
            otherColor = c.searchHighlight.toArgb(),
            focusedColor = c.searchHighlightFocused.toArgb(),
        )
    }
    // M-161: which <details> sections are open. One per screen; the adapters built here read it.
    val detailsState = remember { DetailsState() }
    val seamState = remember { ParagraphSeamState() }
    // M-159: which heading anchor is which block; the link resolver reads it off the RecyclerView's tag.
    val anchorTargets = remember { AnchorTargets() }
    // M-76: the block of the note open in the sheet (null = no sheet). Saveable, so a rotation keeps the
    // sheet open; keyed on the text, so another document closes it and the same text re-prepared does not.
    var openNoteBlock by rememberSaveable(model?.content) { mutableStateOf<Int?>(null) }
    val openNoteAt = rememberUpdatedState<(Int) -> Unit> { openNoteBlock = it }
    var pressedViewButton by remember { mutableStateOf<PressedViewButton?>(null) }
    val lastSearchKey = remember { mutableStateOf<String?>(null) }
    val lastJumpSeq = remember { mutableStateOf(0) }
    val lastCaretRevealSeq = remember { mutableStateOf(0) }
    // Set once the user's finger has dragged this list; the caret reveal then leaves it alone.
    val userDragged = remember { mutableStateOf(false) }
    // Tracks the font/scale/wrap config the current adapter was built with, so the adapter
    // is rebuilt if a preference loads/changes after the file opened (cold-start race: prefs
    // arrive from DataStore slightly after the auto-reopened file renders).
    val lastConfig = remember { mutableStateOf<String?>(null) }

    // M-136: code-colouring jobs run in this scope, so they are cancelled when the Preview leaves composition.
    // M-70: so do the Mermaid renders.
    val codeHighlightScope = rememberCoroutineScope()
    val codeHighlighting = remember(renderer, codeHighlightScope) {
        CodeHighlighting(renderer.codeHighlighter, codeHighlightScope, renderer.prism4jHighlighter)
    }
    // S8-A7: the drawn diagram open full screen, if any; kept across rotation.
    var openDiagram by rememberSaveable(stateSaver = MermaidDiagramRequestSaver) {
        mutableStateOf<MermaidDiagramRequest?>(null)
    }
    val mermaidDiagrams = remember(mermaidRenderer, codeHighlightScope) {
        MermaidDiagrams(mermaidRenderer, codeHighlightScope, onOpen = { openDiagram = it })
    }

    // S8-A200: the heights of the pictures the reader has not come to yet; again when a folder is granted.
    LaunchedEffect(renderer, model, documentUri, imageAccessKey) {
        renderer.measurePictures(documentUri, (model as? ReaderModel.Markdown)?.pictures.orEmpty())
    }
    // S8-A201: and of its formulas. A size serves every text size, so a zoom does not start this again.
    LaunchedEffect(renderer, model) {
        renderer.measureFormulas((model as? ReaderModel.Markdown)?.formulas.orEmpty(), fontScale)
    }

    // Handle to the RecyclerView so the jump-to-top/bottom controls can scroll it.
    val recyclerView = remember { mutableStateOf<RecyclerView?>(null) }
    // Only show the jump controls when the content overflows the viewport (not on short docs).
    val canScroll = remember { mutableStateOf(false) }
    // M-195: the jump controls show only while the list is being scrolled (see [JumpControls]).
    val scrolling = remember { mutableStateOf(false) }
    // The scroll percent badge: the number, whether the document is long enough to show it, and the
    // model and scale that decision was made for (see [refreshLongDocument]).
    val currentModel = rememberUpdatedState(model)
    val scrollPercent = remember { mutableIntStateOf(0) }
    val longDocument = remember { mutableStateOf(false) }
    val decided = remember { LongDocumentDecision() }
    // How wide a character and how tall a line of body text are, measured once per font set and
    // scale (not per frame): what the row estimate for "more than 6 screens" is made of.
    val textMetrics = remember { mutableStateOf<ReaderTextMetrics?>(null) }
    val currentFontSet = rememberUpdatedState(fontSet)
    // The model's text weights with the blocks of closed details sections counted as nothing; what
    // the percent is read against. Refreshed together with [longDocument], never per frame.
    val effectiveStarts = remember { mutableStateOf<IntArray?>(null) }

    // The scale the adapter is built at. The live pinch reflows the visible TextViews directly (no
    // rebuild mid-gesture); this is bumped ONCE on gesture end to trigger the single crisp rebuild,
    // and synced from the `fontScale` param when it changes externally (Settings slider). The adapter
    // config-key (below) reads THIS, not the param, so the end-of-pinch commit re-renders every block.
    val liveFontScale = remember { mutableStateOf(fontScale) }
    // Last `fontScale` param value seen, so we sync it INTO liveFontScale only when the persisted
    // scale changes externally (Settings A−/A+ slider, or the round-trip after a pinch persists) —
    // never overwriting an in-flight pinch, since the param stays constant during the gesture.
    val lastParamScale = remember { mutableStateOf(fontScale) }

    // M-163: the selection across blocks; null while the switch is off. Back ends it before anything else.
    var selectionActive by remember { mutableStateOf(false) }
    val selectionController = remember { mutableStateOf<ReaderSelectionController?>(null) }
    val shownMarkwon = rememberUpdatedState {
        renderer.markwonFor(c, liveFontScale.value, fontSet.monoRegular, codeLigatures)
    }
    if (selectionActive) BackHandler { selectionController.value?.end() }
    DisposableEffect(Unit) { onDispose { selectionController.value?.end() } }

    // Works out which text takes room and whether the document is long, from its text rows at the
    // list's current width and the current text size (see [ScrollPercent.isLong]); no layout sample.
    // Runs at the first layout of a document or text size (the first scroll callback), whenever the
    // list starts to scroll and when its size changes, so a section opened or closed, a changed
    // font or a rotation is picked up. Not per frame.
    val metricsFor = { context: Context ->
        val font = currentFontSet.value
        val scale = liveFontScale.value
        textMetrics.value?.takeIf { it.matches(font, scale) }
            ?: ReaderTextMetrics.measure(context, font, scale).also { textMetrics.value = it }
    }
    val refreshLongDocument = { rv: RecyclerView, shown: ReaderModel ->
        val blocks = shown.textStarts.size - 1
        val closed = if (detailsState.sections.isEmpty()) null else BooleanArray(blocks) { detailsState.isHidden(it) }
        val isHidden: (Int) -> Boolean = if (closed == null) NONE_HIDDEN else { i -> closed[i] }
        val starts = if (closed == null) shown.textStarts else ScrollPercent.withoutHidden(shown.textStarts, isHidden)
        effectiveStarts.value = starts
        val font = currentFontSet.value
        val scale = liveFontScale.value
        decideLongDocument(rv, shown.rowCounts, isHidden, metricsFor(rv.context))?.let {
            longDocument.value = it
            decided.record(shown, scale, font.id, detailsState.version, rv)
        }
    }

    // S8-A144 T10, S8-A159: the text column. Side padding that centres [maxTextWidthDp] of text (and the
    // page margins around them) in a list [listWidth] px wide, set again when the list changes size (its
    // onMeasure, below), the font or the scale. `clipToPadding` is off so the margins still scroll and fling;
    // the padding is written only when it changes. The open-file line is a sibling of the list, so it gets
    // the same margin to start with the text.
    val currentMaxTextWidthDp = rememberUpdatedState(maxTextWidthDp)
    val applyTextColumn = { rv: RecyclerView, listWidth: Int ->
        val textWidthDp = currentMaxTextWidthDp.value
        val side = if (textWidthDp == null) {
            0
        } else {
            val density = rv.resources.displayMetrics.density
            val margin = (READER_PAGE_MARGIN_DP * density).roundToInt()
            readerSidePaddingPx(listWidth, (textWidthDp * density).roundToInt(), margin)
        }
        if (rv.paddingLeft != side) {
            rv.clipToPadding = side == 0
            rv.setPadding(side, rv.paddingTop, side, rv.paddingBottom)
            (rv.parent as? ReaderFrame)?.caption?.let { caption ->
                val params = caption.layoutParams as FrameLayout.LayoutParams
                params.marginStart = side
                params.marginEnd = side
                caption.layoutParams = params
            }
        }
    }

    // M-220: one traversal group, so the jump controls' negative traversalIndex orders them ahead of
    // the list only within the reader, never ahead of the toolbar above it.
    Box(modifier = modifier.fillMaxSize().background(c.primaryBackground).semantics { isTraversalGroup = true }) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                // S8-A144 T10: the text column is set from the width the list is about to be measured at. Not
                // from a layout listener: a layout asked for inside a layout is dropped, and the blocks
                // would stay at the old width.
                object : RecyclerView(context) {
                    private val place = ReaderPlaceKeeper(this)

                    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                        val newWidth = MeasureSpec.getSize(widthSpec)
                        if (isLaidOut && newWidth > 0 && newWidth != width) place.keepThroughNewWidth()
                        applyTextColumn(this, newWidth)
                        super.onMeasure(widthSpec, heightSpec)
                    }
                }.apply {
                    recyclerView.value = this // Capture the handle once (factory runs once)
                    layoutManager = ReaderLayoutManager(context) // M-157: no jump when a tap focuses a block
                    setBackgroundColor(c.primaryBackground.toArgb())
                    // No item add/remove/change animations: a live pinch-zoom swaps the adapter many
                    // times a second, and the default cross-fade would read as a flicker/blink.
                    itemAnimator = null
                    // M-06: two body lines of headroom below the last block, so a footnote
                    // definition — always the document's final block — can come to rest fully in view
                    // instead of being clamped against the edge of the screen.
                    applyReaderJumpBehaviour(
                        this,
                        c.searchHighlightFocused.toArgb(),
                        readerBodyLineHeightPx(
                            context,
                            fontScale,
                            ResourcesCompat.getFont(context, fontSet.readingRegular),
                        ),
                    )
                    setTag(R.id.details_state, detailsState)
                    setTag(R.id.anchor_targets, anchorTargets)
                    setImageTapHandler { currentOnImageTap.value() }
                    setTag(R.id.note_link_handler, NoteLinkHandler { currentOnNoteLink.value(it) })
                    // M-76: a marker tap opens its note in the sheet below.
                    setFootnoteTapHandler { openNoteAt.value(it) }
                    // S8-A174: a long-press on a note's back arrow, a View, shows its name in the tooltip below.
                    // Its place is measured in the list's frame, which fills this Box as the tooltip's anchor does.
                    setTag(
                        R.id.button_name_handler,
                        ButtonNameHandler { pressedViewButton = PressedViewButton.of(it, parent as View) },
                    )
                    addItemDecoration(DetailsDecoration(context, detailsState, c))
                    adapter = RecyclerAdapterEntries.buildMarkdownAdapter(
                        context,
                        renderer.markwonFor(c, fontScale, fontSet.monoRegular, codeLigatures),
                        fontScale,
                        fontSet,
                        searchHighlight,
                        c,
                        wrapCodeLines,
                        codeLigatures,
                        detailsState,
                        codeHighlighting,
                        mermaidDiagrams,
                        seams = seamState,
                        words = renderer.words,
                    )
                    addOnScrollListener(object : RecyclerView.OnScrollListener() {
                        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                            // Reported to be stored (S8-A219): not from a list with no block on it, nor from the
                            // layout a new model can get at the top before the list is sent to its place.
                            if (rv.childCount > 0 && pendingRestore.anchor == null) {
                                onScrollChanged(rv.currentScrollAnchor())
                            }
                            canScroll.value = documentOverflowsViewport(rv)
                            rv.middleItem()?.let { (block, fraction) ->
                                currentOnReaderMiddleChanged.value(block, fraction, rv.height)
                            }
                            val shown = currentModel.value ?: return
                            val fresh = decided.matches(
                                shown,
                                liveFontScale.value,
                                currentFontSet.value.id,
                                detailsState.version,
                                rv,
                            )
                            if (!fresh) refreshLongDocument(rv, shown)
                            if (!longDocument.value) return
                            val starts = effectiveStarts.value ?: return
                            val percent = scrollPercentOf(rv, starts) ?: return
                            if (percent != scrollPercent.intValue) scrollPercent.intValue = percent
                        }

                        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                            val startsScrolling = !scrolling.value && newState != RecyclerView.SCROLL_STATE_IDLE
                            scrolling.value = newState != RecyclerView.SCROLL_STATE_IDLE
                            if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                                userDragged.value = true
                                currentOnReaderMoved.value()
                            }
                            if (startsScrolling) currentModel.value?.let { refreshLongDocument(rv, it) }
                        }
                    })

                    // Pinch-to-zoom (Fix #6), with two fingers only. ScaleGestureDetector would also zoom for
                    // one pointer: a double tap and a drag (a tap that stops the page and then a swipe is one
                    // too), or a pen with its button down. Both are turned off below, so one finger only
                    // scrolls and selects. The TEXT resizes and reflows LIVE and
                    // smoothly during the pinch — no bitmap/view zoom — by setting `textSize` directly on
                    // the visible TextViews each frame (cheap: a native reflow, NO Markwon re-parse; the
                    // adapter is NOT rebuilt mid-gesture). Markwon heading spans are RelativeSizeSpans, so
                    // they scale off the new base automatically. The pinch FOCAL point is held stationary
                    // (anchor the block under the fingers by its fractional offset, re-scroll after the
                    // reflow lays out) so the text grows/shrinks around the fingers instead of jumping.
                    // The gesture is DAMPED (ReaderZoom.dampedScale) so the zoom is gradual across the
                    // narrow 0.85–1.6 range; the value is continuous (un-quantised) for a smooth resize.
                    // On gesture END the real font scale (quantised) is applied ONCE — a single crisp
                    // adapter rebuild (`liveFontScale`, see `update`) re-renders every block perfectly and
                    // is PERSISTED via onFontScaleChange → the same setting the Settings slider writes
                    // (single source of truth). View-only — never touches saved content (Safeguard 2).
                    val scaleDetector = ScaleGestureDetector(
                        context,
                        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            private var gestureScale = 1f
                            private var startScale = 1f

                            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                                gestureScale = 1f
                                startScale = liveFontScale.value
                                recyclerView.value?.let {
                                    beginPinchScaleGesture(it)
                                    // Take the point of text under the fingers where they land, at the start scale.
                                    applyPinchFrameKeepingFocus(it, detector.focusX, detector.focusY, 1f)
                                }
                                return true
                            }

                            override fun onScale(detector: ScaleGestureDetector): Boolean {
                                gestureScale *= detector.scaleFactor
                                val target = ReaderZoom.dampedScale(startScale, gestureScale)
                                val rv = recyclerView.value ?: return true
                                // Every event, also one that leaves the scale where it was: the fingers may
                                // still have moved, and the text under them moves with them.
                                applyPinchFrameKeepingFocus(rv, detector.focusX, detector.focusY, target / startScale)
                                return true
                            }

                            override fun onScaleEnd(detector: ScaleGestureDetector) {
                                // Commit the final scale ONCE (quantised to the Settings slider's 1% step):
                                // a single crisp adapter rebuild re-renders every block at the new size and
                                // persists it. The live-scaled views ≈ the rebuilt size, so the reset is
                                // seamless.
                                val finalScale = ReaderZoom.clampScale(ReaderZoom.dampedScale(startScale, gestureScale))
                                if (finalScale != startScale) {
                                    liveFontScale.value = finalScale
                                    onFontScaleChange(finalScale)
                                } else {
                                    // Quantising landed back on the scale we started at, so NO rebuild
                                    // will happen — and the views are still showing the last continuous
                                    // (un-quantised) frame. Put them back on their bases explicitly, or
                                    // the next gesture records that drift as its base.
                                    recyclerView.value?.let { endPinchScaleGestureWithoutRebuild(it) }
                                }
                            }
                        },
                    ).apply {
                        isQuickScaleEnabled = false
                        isStylusScaleEnabled = false
                    }
                    // M-163: before the pinch below, so a finger that drags a handle never reaches it.
                    if (ReaderSelectionSwitch.acrossBlocks) {
                        selectionController.value = ReaderSelectionController(
                            list = this,
                            details = detailsState,
                            words = renderer.words,
                            scope = codeHighlightScope,
                            markwon = { shownMarkwon.value() },
                            open = { startedSafely { context.startActivity(it) } },
                            onActive = { selectionActive = it },
                            onScrolledByEdge = { currentOnReaderMoved.value() },
                        )
                    }
                    // M-157: a second finger is a pinch, never a long-press selection.
                    addOnItemTouchListener(SecondFingerEndsSelection)
                    addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                        // Feed every event to the detector; intercept (steal from scrolling) only while
                        // an actual scale gesture is in progress, so single-finger scroll still works.
                        override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                            scaleDetector.onTouchEvent(e)
                            return scaleDetector.isInProgress
                        }

                        override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                            scaleDetector.onTouchEvent(e)
                        }
                    })
                }.let { list -> ReaderFrame(context, list) } // the list, with the open-file line over its top
            },
            update = { frame ->
                val rv = frame.list
                // M-93: set before any render below, so a relative image binds against this note.
                renderer.imageBase.noteUri = documentUri
                selectionController.value?.show(model, c)
                // Sync the persisted scale INTO the live render scale ONLY when the param itself
                // changes (Settings slider, or the round-trip after a pinch persists). During a pinch
                // the param is constant, so this never overwrites the gesture-driven liveFontScale.
                if (fontScale != lastParamScale.value) {
                    lastParamScale.value = fontScale
                    liveFontScale.value = fontScale
                }

                // Where the list goes when it is built again, below. The same text (the note's bare links arriving,
                // M-160): where the reader is, or where it was asked to go. Another text, the first included
                // (S8-A219: it can arrive together with the granted folders): its entry-time anchor.
                val restoreFor = { shown: ReaderModel? ->
                    val sameText = shown === model ||
                        shown is ReaderModel.Markdown &&
                        model is ReaderModel.Markdown &&
                        shown.content === model.content
                    if (shown != null && sameText) pendingRestore.anchor ?: rv.currentScrollAnchor() else initialScroll
                }

                // (0) Rebuild the adapter if the font set, scale, wrap toggle, or theme changed since it
                // was built (e.g. after file open, user toggled theme, or a pinch moved the live scale).
                // Font size is baked into each holder at createHolder, so a scale change needs new holders
                // — i.e. a fresh adapter. To do that WITHOUT a flicker during a live pinch: hand the
                // SAME prepared blocks to the new adapter BEFORE attaching it (no parse, M-172), swap it in
                // already-populated (swapAdapter keeps the recycled-view pool), then restore the anchor
                // synchronously so the first layout of the new adapter lands in place — no blank frame,
                // no reposition flash. A render-mode toggle arrives as a new model instead (path 1).
                val configKey = "${liveFontScale.value}|${fontSet.id}|$wrapCodeLines|$codeLigatures|" +
                    "${c.primaryBackground}|$imageAccessKey"
                if (configKey != lastConfig.value) {
                    // Keep the user's place across the rebuild: the live anchor mid-reading (e.g. the
                    // commit at the end of a pinch lands where the live reflow left the viewport), or the
                    // entry-time initialScroll on the very first build (no prior place yet).
                    val firstBuild = lastConfig.value == null
                    cancelReaderJump(rv) // a jump's glide would carry the list off the place restored below
                    val restore = if (firstBuild) initialScroll else restoreFor(lastModel.value)
                    lastConfig.value = configKey
                    // A tint is an index into the document being replaced; carried across a swap it
                    // would light some unrelated block. A pinch-zoom rebuilds this many times a
                    // second (M-06).
                    clearReaderHighlight(rv)
                    val newAdapter = RecyclerAdapterEntries.buildMarkdownAdapter(
                        rv.context,
                        // M-121: the instance matches the scale, so the maths is sized with the text.
                        renderer.markwonFor(c, liveFontScale.value, fontSet.monoRegular, codeLigatures),
                        liveFontScale.value,
                        fontSet,
                        searchHighlight,
                        c,
                        wrapCodeLines,
                        codeLigatures,
                        detailsState,
                        codeHighlighting,
                        mermaidDiagrams,
                        seams = seamState,
                        words = renderer.words,
                    )
                    // Populate before attaching → no empty frame.
                    val markwon = renderer.markwonFor(c, liveFontScale.value, fontSet.monoRegular, codeLigatures)
                    newAdapter.show(markwon, model, detailsState, anchorTargets, seamState)
                    rv.detailsDecoration()?.scheme = c
                    // The tail is two body lines, so it follows the scale and the font the blocks were built at.
                    setReaderBodyLineHeight(
                        rv,
                        readerBodyLineHeightPx(
                            rv.context,
                            liveFontScale.value,
                            ResourcesCompat.getFont(rv.context, fontSet.readingRegular),
                        ),
                    )
                    lastModel.value = model // the model is now shown; the (1) re-render is skipped this pass
                    rv.swapAdapter(newAdapter, false)
                    (rv.layoutManager as? LinearLayoutManager)
                        ?.scrollToPositionWithOffset(restore.index, restore.offset)
                    // M-160: until the first layout, the list cannot report this place itself. S8-A219: and a
                    // restore still queued for the note before this one must not have the last word. One for this
                    // note is not queued again: it would run after a jump asked for since.
                    val queued = pendingRestore.anchor
                    if (firstBuild || queued != null && queued != restore) pendingRestore.post(rv, restore)
                    // Re-evaluate scrollability after the new content lays out (short-doc guard).
                    rv.post { canScroll.value = documentOverflowsViewport(rv) }
                }

                // After the rebuild above has read the anchor: the line's room above block 0 follows the text
                // size, and the anchor counts from the top of that room (see currentScrollAnchor), so it must
                // be read while the room still has the size the list was laid out with. The place the rebuild
                // asked for is the top of the room, so it lands right once the room has its new size.
                frame.showOpenFile(openFile, c, liveFontScale.value)
                applyTextColumn(rv, rv.width) // S8-A144 T10, S8-A159: also when only the reading width changed

                val adapter = rv.adapter as MarkwonAdapter

                // (1) Re-render when a new model arrives WITHOUT a config change (the prepared document
                // landing after the first build, a new file, a render-mode toggle) — the config-change
                // path above already showed it otherwise. Restore the entry-time anchor after layout
                // settles; scrollToPositionWithOffset survives block-height changes that an absolute
                // pixel offset could not.
                if (model !== lastModel.value) {
                    val restore = restoreFor(lastModel.value)
                    lastModel.value = model
                    // A tint is an index into the blocks being replaced (M-06).
                    clearReaderHighlight(rv)
                    val markwon = renderer.markwonFor(c, liveFontScale.value, fontSet.monoRegular, codeLigatures)
                    adapter.show(markwon, model, detailsState, anchorTargets, seamState)
                    adapter.notifyDataSetChanged()
                    pendingRestore.post(rv, restore)
                    // Re-evaluate scrollability after the new content lays out (short-doc guard).
                    rv.post { canScroll.value = documentOverflowsViewport(rv) }
                }

                // (1b) M-160: a note opened by a followed link opens at its heading or at the top, never at
                // the place it was last read. Posted after (0)/(1), so it lands after their restore. Only
                // with this note's model on screen: the heading is looked up in the model's own anchors.
                // Once per landing: this block runs on every update until the caller drops [landOn].
                if (landOn == null) {
                    pendingRestore.landed = false
                } else if (model != null && !pendingRestore.landed) {
                    pendingRestore.landed = true
                    val anchors = (model as? ReaderModel.Markdown)?.anchors.orEmpty()
                    val index = HeadingAnchors.blockIndexOf(anchors, "#$landOn") ?: 0
                    pendingRestore.post(rv, ScrollAnchor(index, 0))
                    onLanded()
                }

                // (2) Update search highlights only when the search state changes.
                val focusedMatch = searchMatches.getOrNull(currentMatchIndex)
                val query = searchMatches.firstOrNull()?.content ?: ""
                val focusedPos = focusedMatch?.adapterPosition ?: -1
                val focusedOccurrence = focusedMatch?.occurrenceInBlock ?: 0
                val searchKey = "$query|${searchMatches.size}|$currentMatchIndex"
                if (searchKey != lastSearchKey.value) {
                    lastSearchKey.value = searchKey
                    searchHighlight.query = query
                    searchHighlight.focusedPosition = focusedPos
                    searchHighlight.focusedOccurrence = focusedOccurrence
                    // A match inside a closed <details> section opens it, as a browser's find does.
                    if (focusedPos >= 0) detailsState.reveal(focusedPos)
                    adapter.notifyDataSetChanged()
                    // Bring the focused match into view. scrollToPositionWithOffset only tops
                    // the BLOCK, so a match deep in a tall block stays below the fold — after the block
                    // is at the top, scroll down to the focused occurrence's line (nested post: the
                    // holder must be laid out before its TextView line geometry can be measured).
                    if (focusedPos >= 0) {
                        val lm = rv.layoutManager as? LinearLayoutManager
                        rv.post {
                            cancelReaderJump(rv)
                            currentOnReaderMoved.value()
                            lm?.scrollToPositionWithOffset(focusedPos, 0)
                            rv.post {
                                val delta = rv.intraBlockMatchDelta(focusedPos, query, focusedOccurrence)
                                if (delta > 0) rv.scrollBy(0, delta)
                            }
                        }
                    }
                }

                // (3) Jump to a heading only on a NEW tap. Guarding on jumpSeq (not the position)
                // lets the user re-tap the same heading after scrolling away.
                // Position the heading at the TOP of the viewport, not the bottom.
                if (jumpSeq != lastJumpSeq.value && jumpPosition >= 0) {
                    lastJumpSeq.value = jumpSeq
                    rv.post {
                        // A heading inside a closed <details> section opens it first (M-161).
                        detailsState.reveal(jumpPosition)?.let { adapter.notifyItemRangeChanged(it.first, it.count()) }
                        // Eases the heading to the top of the viewport (instantly when animations are off).
                        currentOnReaderMoved.value()
                        smoothJumpTo(rv, jumpPosition)
                        // M-184: performed, so it is acknowledged; a reader composed later never replays it.
                        currentOnJumpHandled.value(jumpSeq)
                    }
                }

                // (4) Edit to Read with the keyboard open. The restore above put the list back at the
                // anchor saved when it was full height; the keyboard has since shortened the list, so
                // the line the user was typing can sit below its bottom edge. Once per switch (the seq),
                // after the restore's posts and the layout they ask for, bring that block into view.
                // With no keyboard open nothing is wrong, so nothing moves.
                if (caretRevealSeq != lastCaretRevealSeq.value && caretRevealBlock >= 0) {
                    lastCaretRevealSeq.value = caretRevealSeq
                    rv.post {
                        val reveal = {
                            // The reveal arrives after a parse; a reader already scrolling must not be yanked back.
                            if (currentImeVisible.value && !userDragged.value) {
                                cancelReaderJump(rv) // a glide would carry the list off the block placed here
                                revealBlockInViewport(rv, caretRevealBlock)
                            }
                            currentOnCaretRevealHandled.value(caretRevealSeq)
                        }
                        if (rv.isLaidOut && !rv.isLayoutRequested) reveal() else rv.doOnNextLayout { reveal() }
                    }
                }
            },
        )

        // M-172: the model is prepared off Main. Until it lands the reader shows its background, and a
        // progress indicator only once the wait is long enough to notice (no flash on small files).
        if (model == null) PreparingIndicator(Modifier.align(Alignment.Center))

        // Floating jump-to-top / jump-to-bottom controls (preview only). Subtle, token-colored.
        JumpControls(
            recyclerView = recyclerView.value,
            visible = canScroll.value,
            scrolling = scrolling.value,
            onJump = { currentOnReaderMoved.value() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        )

        // Where the reader is in a long document, top right, only while scrolling (see [ScrollPercentOverlay]).
        ScrollPercentOverlay(
            percent = scrollPercent,
            longDocument = longDocument,
            scrolling = scrolling,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 12.dp),
        )

        pressedViewButton?.let { ViewButtonName(it) }

        // S8-A7: the style the entry drew the diagram with (same token object [c]), so the cached picture answers.
        openDiagram?.let { OpenDiagramViewer(it, mermaidRenderer, MermaidStyle.from(c)) { openDiagram = null } }

        // M-76: an orphan or stale index finds no note, so no sheet (Safeguard 3).
        (openNoteBlock?.let { model?.blocks?.getOrNull(it) } as? FootnoteDefinitionBlock)?.let { note ->
            FootnoteSheet(
                note = note,
                markwon = renderer.markwonFor(c, liveFontScale.value, fontSet.monoRegular, codeLigatures),
                fontScale = liveFontScale.value,
                fontSet = fontSet,
                onDismiss = { openNoteBlock = null },
            )
        }
    }
}

/**
 * One live pinch frame: scale the visible blocks to [factor] of their recorded bases and put the
 * point of text that was under the fingers when the gesture began back under them, at ([focusX],
 * [focusY]). The text grows and shrinks around the fingers and travels with them when they move.
 *
 * The point is taken once per gesture, on its first frame (where the fingers land, before any
 * reflow), and kept until [beginPinchScaleGesture] clears it. Re-taking it on every frame would
 * only cancel the growth: the text would stay put while the fingers slide away from it.
 *
 * The correction runs at the next pre-draw: after the reflow has laid the block out at its new
 * height, before that frame is drawn. Not from the block's own layout callback: that fires inside
 * the list's layout pass, and a scroll requested there is dropped when the pass completes, so the
 * block slid down by however much the text above it grew. See PreviewPinchFocalAnchorTest.
 */
internal fun applyPinchFrameKeepingFocus(rv: RecyclerView, focusX: Float, focusY: Float, factor: Float) {
    val anchor = rv.getTag(R.id.pinch_focal_anchor) as? PinchFocalAnchor
        ?: pinchFocalAnchorUnder(rv, focusX, focusY)?.also { rv.setTag(R.id.pinch_focal_anchor, it) }
    applyPinchTextScale(rv, factor)
    if (anchor == null) return
    val holdAnchor = {
        rv.layoutManager?.findViewByPosition(anchor.position)?.let { block ->
            rv.scrollBy(0, (block.top + block.height * anchor.fraction - focusY).roundToInt())
        }
    }
    // A reflow is pending: correct once it is laid out. A frame that only moved the fingers changed
    // no size, so there is nothing to wait for.
    if (rv.isLayoutRequested) rv.doOnPreDraw { holdAnchor() } else holdAnchor()
}

/** A point of text: the block at adapter [position], [fraction] of the way down its height. */
private class PinchFocalAnchor(val position: Int, val fraction: Float)

/**
 * The point of text under ([x], [y]), or null when no block is there (a gap, or past the end). A pinch
 * that starts beside the text (the side margin on a tablet) takes the block at its height (S8-A168, F-28).
 */
private fun pinchFocalAnchorUnder(rv: RecyclerView, x: Float, y: Float): PinchFocalAnchor? {
    val columnCentre = (rv.paddingLeft + rv.width - rv.paddingRight) / 2f
    val block = rv.findChildViewUnder(x, y) ?: rv.findChildViewUnder(columnCentre, y) ?: return null
    val position = rv.getChildAdapterPosition(block)
    if (position == RecyclerView.NO_POSITION || block.height <= 0) return null
    return PinchFocalAnchor(position, (y - block.top) / block.height)
}

/**
 * M-160: the scroll target last posted for the reader, until it has run, so a model swapped in between
 * re-applies it instead of reading a position not yet reached. From then until the list has laid out,
 * [RecyclerView.currentScrollAnchor] answers it.
 */
private class PendingRestore {
    var anchor: ScrollAnchor? = null

    /** The current landing has been applied and reported; reset when the caller drops it. */
    var landed = false

    fun post(rv: RecyclerView, target: ScrollAnchor) {
        anchor = target
        rv.post {
            cancelReaderJump(rv) // a jump's glide would carry the list off the place restored here
            (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(target.index, target.offset)
            if (anchor == target) anchor = null
        }
    }
}

/**
 * Set the `textSize` of every TextView under [root] (recursing into nested containers — a
 * table's/code block's HorizontalScrollView) to its **base size × [factor]**. Used for live
 * pinch-zoom: scaling the paint size in place reflows each block instantly with no Markwon
 * re-parse, and Markwon's relative heading spans scale off the new base automatically. Off-screen
 * blocks are fixed up by the single adapter rebuild on gesture end.
 *
 * **Absolute, not relative — this is M-04's fix.** The base size (what the view measures at the
 * *committed* scale) is recorded in a view tag the first time the view is seen during a gesture,
 * and every later frame overwrites the size from that base. Multiplying the view's *current* size
 * by a per-frame ratio instead made the result depend on how many frames the view happened to be
 * attached for — and the focal-anchor re-scroll creates and recycles holders mid-gesture, so
 * survivors, newly created holders and rebound recycled holders each ended up at a different size.
 * Setting from the base is idempotent, so all three converge.
 *
 * First sight is the only moment the current size is read, and it is sound because a view can only
 * reach a gesture at the committed scale: everything attached when the gesture began was laid out
 * by the last adapter rebuild, and anything created during it is built by `createHolder` at the
 * same committed scale. [clearPinchTextScaleBases] plus the pool clear in `onScaleBegin` are what
 * keep that true across gestures.
 */
internal fun applyPinchTextScale(root: View, factor: Float) {
    fun scale(view: View) {
        // Skip hidden subtrees, and do NOT record a base for them. A GONE TextView's size is not
        // guaranteed to be the committed one: `FencedCodeBlockEntry.bindMermaid` hides `codeScroll`
        // WITHOUT setting `codeView`'s size, and the source fallback (which runs when the async
        // render answers "no picture", so it can land mid-gesture) is what makes it visible and sets
        // that size. Recording a base while it was hidden would capture whatever the holder last carried
        // and then scale the now-visible block from it. Left untagged instead, it is treated exactly
        // like a holder created mid-gesture: already at the committed scale, so the next frame
        // records the right base. Note the deliberate asymmetry with [clearPinchTextScaleBases],
        // which clears hidden views too.
        if (view.visibility == View.GONE) return
        // Chrome and the LaTeX formula opt out: their resting size is not derived from the reader's
        // font scale, so nothing re-applies it on bind and a PX size written here would survive at
        // rest forever. Marked at the view, not matched by id here, so each entry decides for itself
        // which of its views are document text.
        if (view.getTag(R.id.pinch_excluded) != null) return
        if (view is TextView) {
            val base = view.getTag(R.id.pinch_base_text_size) as? Float
                ?: view.textSize.also { view.setTag(R.id.pinch_base_text_size, it) }
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, base * factor)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) scale(view.getChildAt(i))
        }
    }
    scale(root)
}

/**
 * Put [rv] into a known state for a new pinch: drop every pooled holder, then forget every recorded
 * base size. Both halves are load-bearing and neither replaces the other.
 *
 * **The pool clear.** `swapAdapter` deliberately KEEPS the recycled-view pool across the
 * end-of-gesture rebuild, so a holder stashed part-way through the PREVIOUS pinch is still carrying
 * that gesture's size. [clearPinchTextScaleBases] cannot reach it — it walks the attached view tree,
 * and a pooled holder is detached — so it would return untagged and have its wrong size recorded as
 * this gesture's base. With the pool empty, every view seen during the gesture is either attached
 * now (laid out by the last rebuild) or freshly created by `createHolder`, and both are at the
 * committed scale, which is exactly what a recorded base is required to mean.
 */
internal fun beginPinchScaleGesture(rv: RecyclerView) {
    // M-157: a pinch ends any text selection, so no block carries handles into the reflow.
    endBlockSelection(rv)
    rv.recycledViewPool.clear()
    clearPinchTextScaleBases(rv)
    rv.setTag(R.id.pinch_focal_anchor, null) // the next frame takes the point under the fingers afresh
}

/**
 * End a pinch whose quantised scale landed back on the one it started at, so no adapter rebuild will
 * reset the sizes: put every attached view back on its recorded base, and send every row that is not
 * attached through a rebind.
 *
 * **The rebind is for the item cache.** A row scrolled just off-screen during the gesture is parked
 * there, and the cache hands it back WITHOUT a rebind, still at the gesture's size; it is unreachable
 * from the attached tree. Marking the positions that are not on screen as changed moves cached holders
 * to the pool, where the bind re-sets the size; on-screen rows are not touched. Not an attach listener
 * that re-applies the recorded base: after a rebuild that base belongs to the old scale, so it would
 * shrink freshly bound rows back. Not a cache flush either: there is no getter to restore its size.
 */
internal fun endPinchScaleGestureWithoutRebuild(rv: RecyclerView) {
    applyPinchTextScale(rv, 1f)
    val adapter = rv.adapter ?: return
    val attached = (0 until rv.childCount)
        .map { rv.getChildAdapterPosition(rv.getChildAt(it)) }
        .filter { it != RecyclerView.NO_POSITION }
    val first = attached.minOrNull() ?: 0
    val end = attached.maxOrNull()?.plus(1) ?: 0
    if (first > 0) adapter.notifyItemRangeChanged(0, first)
    if (end < adapter.itemCount) adapter.notifyItemRangeChanged(end, adapter.itemCount - end)
}

/**
 * Forget the recorded base sizes under [root], so the next [applyPinchTextScale] re-reads them
 * from what the views currently measure. Called at the START of a pinch: the previous gesture
 * committed a new scale, so the bases from that gesture no longer describe the resting size.
 */
internal fun clearPinchTextScaleBases(root: View) {
    // Deliberately clears HIDDEN views too, unlike [applyPinchTextScale]. If a GONE view kept a tag
    // from an earlier gesture, becoming visible mid-gesture would hand that stale base straight to
    // the next frame — which is the very defect the visibility skip exists to prevent.
    fun clear(view: View) {
        if (view is TextView) view.setTag(R.id.pinch_base_text_size, null)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) clear(view.getChildAt(i))
        }
    }
    clear(root)
}

/** How long the jump controls stay after the list stops scrolling, before they fade out (M-195). */
internal const val JUMP_CONTROLS_LINGER_MS = 1_500L

/**
 * True while the list is [scrolling] and for [JUMP_CONTROLS_LINGER_MS] after it stops (M-195): the
 * time the jump controls and the scroll percent stay on screen.
 */
@Composable
private fun rememberLingering(scrolling: Boolean): Boolean {
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            lingering = true
        } else if (lingering) {
            // Only once they are showing: a reader that is never scrolled schedules nothing.
            delay(JUMP_CONTROLS_LINGER_MS)
            lingering = false
        }
    }
    return lingering
}

/**
 * Stacked up/down buttons that jump the preview to the very top / bottom. Subtle and
 * token-colored (Safeguard 4); preview-only (this composable is only used by [MarkdownPreview]).
 * Owns the scroll actions so [MarkdownPreview] stays simple.
 *
 * **M-195: hidden until the user scrolls.** They are drawn over the text, so at rest they would
 * cover whatever is under the corner. They fade in while the list is [scrolling] (a drag or a
 * fling, the reader's own scroll state) and fade out [JUMP_CONTROLS_LINGER_MS] after it stops. The
 * jumps themselves do not change the scroll state, so a tap does not restart the timer.
 *
 * With touch exploration on (TalkBack) they stay shown whenever the document scrolls, as before
 * M-195: the covered text is not being read by eye, and a control that vanishes 1.5 s after a
 * scroll is one a TalkBack user cannot find.
 *
 * M-220, also only with touch exploration on: they appear without a fade-in, come before the
 * document in TalkBack's order, and a jump says where it landed. The fade-in starts at alpha 0;
 * Compose reports a node at alpha 0 as not visible to the user, and sends no event when only the
 * alpha changes, which fits the device, where the buttons were missing until the list scrolled.
 */
@Composable
private fun JumpControls(
    recyclerView: RecyclerView?,
    visible: Boolean,
    scrolling: Boolean,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lingering = rememberLingering(scrolling)
    val touchExploration = rememberTouchExplorationEnabled()
    // `visible` still gates both paths: hidden on short docs that don't scroll.
    AnimatedVisibility(
        visible = visible && (lingering || touchExploration),
        enter = if (touchExploration) EnterTransition.None else fadeIn(),
        exit = fadeOut(),
        modifier = if (touchExploration) {
            // Read right after the toolbar rather than after the last paragraph: the list ahead of
            // them is the whole document. Scoped by the reader's traversal group in [MarkdownPreview].
            modifier.semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            }
        } else {
            modifier
        },
    ) {
        JumpButtons(recyclerView, announce = touchExploration, onJump = onJump)
    }
}

/** [announce]: say where a jump landed, for TalkBack (M-220); a scroll alone is silent there. */
@Composable
private fun JumpButtons(recyclerView: RecyclerView?, announce: Boolean, onJump: () -> Unit) {
    // `announceForAccessibility` is deprecated since API 36 in favour of live regions and pane
    // titles, which describe a state that stays on screen. A jump's result is a one-off with no node
    // whose text changes to carry it, and Compose 1.7 has no announcement API of its own.
    @Suppress("DEPRECATION")
    val sayWhereItLanded: (String) -> Unit = { if (announce) recyclerView?.announceForAccessibility(it) }
    // Resolved here, not in the click lambdas: those run outside composition.
    val topOfDocument = stringResource(R.string.preview_landed_top)
    val endOfDocument = stringResource(R.string.preview_landed_bottom)
    Column {
        JumpButton(
            icon = Icons.Filled.KeyboardArrowUp,
            description = stringResource(R.string.preview_scroll_to_top_description),
        ) {
            recyclerView?.let { cancelReaderJump(it) }
            onJump()
            (recyclerView?.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
            sayWhereItLanded(topOfDocument)
        }
        Spacer(modifier = Modifier.height(10.dp))
        JumpButton(
            icon = Icons.Filled.KeyboardArrowDown,
            description = stringResource(R.string.preview_scroll_to_bottom_description),
        ) {
            // NOT `scrollToPosition(last)`: that asks for the last block at the TOP, and only the
            // end-of-list clamp turned it into "the end of the document at the bottom of the
            // screen". M-06's spacer removes that clamp, so the resting position is now stated
            // rather than inherited — see `scrollToDocumentEnd`.
            recyclerView?.let {
                cancelReaderJump(it)
                onJump()
                scrollToDocumentEnd(it)
            }
            sayWhereItLanded(endOfDocument)
        }
    }
}

/** Marks the scroll percent for tests. The badge itself has no semantics, so TalkBack never reads it. */
internal const val SCROLL_PERCENT_TAG = "scroll_percent"

/**
 * The number the badge shows, as a custom semantics property so a test can read what the screen
 * shows. Accessibility services are not given custom properties, so TalkBack still hears nothing.
 */
internal val ScrollPercentValue = SemanticsPropertyKey<Int>("ScrollPercentValue")

/**
 * What the row estimate needs of the body text at one font set and scale: the average width of a
 * character and the height of a line, measured with the reader's own typeface and size.
 */
private class ReaderTextMetrics(
    private val fontSetId: String,
    private val scale: Float,
    val avgCharWidthPx: Float,
    val lineHeightPx: Int,
) {
    fun matches(fontSet: FontSet, scale: Float) = fontSetId == fontSet.id && this.scale == scale

    companion object {
        private const val SAMPLE = "The quick brown fox jumps over the lazy dog, and then it rests a while. "

        fun measure(context: Context, fontSet: FontSet, scale: Float): ReaderTextMetrics {
            val typeface = ResourcesCompat.getFont(context, fontSet.readingRegular)
            val paint = TextPaint()
            paint.typeface = typeface
            paint.textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * scale,
                context.resources.displayMetrics,
            )
            return ReaderTextMetrics(
                fontSetId = fontSet.id,
                scale = scale,
                avgCharWidthPx = paint.measureText(SAMPLE) / SAMPLE.length,
                lineHeightPx = shortestLineHeightPx(readerBodyLineHeightPx(context, scale, typeface)),
            )
        }
    }
}

/**
 * The shortest line the reader paints, from the body line: code is set smaller than prose, and the
 * estimate of the document's height must not come out taller than the document is.
 */
private fun shortestLineHeightPx(bodyLineHeightPx: Int): Int =
    (bodyLineHeightPx * PilcrowTypography.CODE_BLOCK_FONT_SIZE_SP / PilcrowTypography.PROSE_BODY_FONT_SIZE_SP).toInt()

private val NONE_HIDDEN: (Int) -> Boolean = { false }

/** The side padding of a prose block, in dp: adapter_default_prose.xml's paddingStart and paddingEnd. */
internal const val READER_PAGE_MARGIN_DP = 20f

/**
 * S8-A144 T10, S8-A159: the padding, in px, to put on each side of a list [listWidthPx] wide so that
 * [textWidthPx] of text, plus the [pageMarginPx] a block keeps on both sides of its text, are centred in
 * it. 0 when the list is no wider than that column. The font is not an input: a smaller or larger text
 * changes how many words fit on a line, never the column's width.
 */
internal fun readerSidePaddingPx(listWidthPx: Int, textWidthPx: Int, pageMarginPx: Int): Int {
    val column = textWidthPx + 2 * pageMarginPx
    return ((listWidthPx - column) / 2).coerceAtLeast(0)
}

/**
 * What the long-document decision was made for. Plain fields, read only from the list's scroll
 * callbacks; [matches] is the per-frame check, with no allocation.
 */
private class LongDocumentDecision {
    private var model: ReaderModel? = null
    private var scale = 0f
    private var fontSetId = ""
    private var detailsVersion = -1
    private var width = 0
    private var height = 0
    private var sidePadding = 0

    fun record(model: ReaderModel, scale: Float, fontSetId: String, detailsVersion: Int, rv: RecyclerView) {
        this.model = model
        this.scale = scale
        this.fontSetId = fontSetId
        this.detailsVersion = detailsVersion
        width = rv.width
        height = rv.height
        sidePadding = rv.paddingLeft // S8-A159: a new Reading width changes only the text column's padding
    }

    fun matches(model: ReaderModel, scale: Float, fontSetId: String, detailsVersion: Int, rv: RecyclerView): Boolean {
        if (this.model !== model || this.scale != scale) return false
        if (this.fontSetId != fontSetId || this.detailsVersion != detailsVersion) return false
        return width == rv.width && height == rv.height && sidePadding == rv.paddingLeft
    }
}

/**
 * Whether the document is taller than 6 screens at the list's current width and text size (see
 * [ScrollPercent.isLong], a lower bound). Null while the list has no size yet, so the caller asks
 * again later. Not called per frame.
 */
private fun decideLongDocument(
    rv: RecyclerView,
    counts: ScrollPercent.RowCounts,
    hidden: (Int) -> Boolean,
    metrics: ReaderTextMetrics,
): Boolean? {
    val usableWidth = rv.width - rv.paddingLeft - rv.paddingRight
    if (usableWidth <= 0 || rv.height <= 0 || metrics.avgCharWidthPx <= 0f) return null
    val charsPerLine = (usableWidth / metrics.avgCharWidthPx).toInt().coerceAtLeast(1)
    return ScrollPercent.isLong(counts, hidden, charsPerLine, metrics.lineHeightPx, rv.height)
}

/**
 * The percent for the list's current position over the text weights [starts], or null while the
 * first visible block is not laid out.
 */
private fun scrollPercentOf(rv: RecyclerView, starts: IntArray): Int? {
    val lm = rv.layoutManager as? LinearLayoutManager ?: return null
    val first = lm.findFirstVisibleItemPosition()
    if (first == RecyclerView.NO_POSITION) return null
    val firstView = lm.findViewByPosition(first) ?: return null
    val past = (rv.paddingTop - firstView.top).coerceAtLeast(0).toFloat() / firstView.height.coerceAtLeast(1)
    return ScrollPercent.percent(
        starts,
        first,
        past,
        atTop = !rv.canScrollVertically(-1),
        atEnd = !rv.canScrollVertically(1),
    )
}

/**
 * Reads the badge's state in a scope of its own, so a changing number recomposes only this and not
 * the whole reader. Shown on a long document while the list scrolls and for the same linger as the
 * jump controls ([rememberLingering]).
 */
@Composable
private fun ScrollPercentOverlay(
    percent: State<Int>,
    longDocument: State<Boolean>,
    scrolling: State<Boolean>,
    modifier: Modifier = Modifier,
) {
    val lingering = rememberLingering(scrolling.value)
    ScrollPercentBadge(percent = percent.value, visible = longDocument.value && lingering, modifier = modifier)
}

/**
 * The small "37%" pill. Nothing to tap, and no accessibility node but a test tag: TalkBack never
 * reads it, by design, and it is out of the traversal order entirely.
 */
@Composable
private fun ScrollPercentBadge(percent: Int, visible: Boolean, modifier: Modifier = Modifier) {
    val c = mdColors()
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Text(
            text = stringResource(R.string.preview_scroll_percent, percent),
            color = c.secondaryText,
            fontSize = 12.sp,
            modifier = Modifier
                .clearAndSetSemantics {
                    testTag = SCROLL_PERCENT_TAG
                    this[ScrollPercentValue] = percent
                }
                .background(c.secondarySurface, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Whether touch exploration (TalkBack) is on, kept current while the reader is shown. */
@Composable
private fun rememberTouchExplorationEnabled(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var enabled by remember { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

@Composable
private fun JumpButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val c = mdColors()
    ButtonName(description) {
        Surface(
            shape = CircleShape,
            color = c.secondarySurface.copy(alpha = 0.85f),
            // M-220: the label and the role sit on the clickable node itself, so TalkBack reads one node,
            // "Scroll to top, button", rather than merging a label up from the icon.
            modifier = Modifier
                .size(40.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c.secondaryText,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}

/**
 * Hand the prepared [model] to the adapter. **No parsing happens here** (M-172): the blocks, the
 * `<details>` sections read off the same tree (M-161) and the heading anchors (M-159) were built off
 * the main thread by the ViewModel — a document nested too deeply to render (NEW-11) arrives as a
 * plain model, like a `.txt`. Null empties the reader, so a model being replaced is not kept alive by it.
 */
private fun MarkwonAdapter.show(
    markwon: Markwon,
    model: ReaderModel?,
    details: DetailsState,
    anchors: AnchorTargets,
    seams: ParagraphSeamState,
) {
    val markdown = model as? ReaderModel.Markdown
    details.load(model?.content.orEmpty(), markdown?.details.orEmpty())
    anchors.byAnchor = markdown?.anchors.orEmpty()
    seams.seams = markdown?.seams ?: ParagraphSeams.NONE
    setParsedMarkdown(markwon, model?.blocks.orEmpty())
}

private fun RecyclerView.detailsDecoration(): DetailsDecoration? =
    (0 until itemDecorationCount).map { getItemDecorationAt(it) }.filterIsInstance<DetailsDecoration>().firstOrNull()
