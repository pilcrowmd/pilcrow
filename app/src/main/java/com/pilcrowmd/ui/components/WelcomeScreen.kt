// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.ui.theme.sourceSerif4Family
import com.pilcrowmd.viewmodel.RecentFileUi
import kotlin.math.ceil

private const val PILCROW = "¶"

/**
 * Test handle for the ¶ mark. It is decorative — no text, no content description — and a golden
 * cannot bound it: the welcome goldens' tolerance passes a 40dp shift, and the wordmark's
 * antialiased edges fall inside the mark's own luminance band, so no threshold reads it off an
 * image either. A semantics tag is what is left to assert its placement from.
 */
const val WELCOME_WATERMARK_TEST_TAG = "welcome-watermark"

/**
 * The share of its line the "PilcrowMD" lockup may occupy before it is scaled down to fit.
 *
 * This is a SAFETY MARGIN, not a taste decision. At the S24+'s real portrait viewport the lockup at
 * its design size measured 895px against 900px available — a 0.55% margin — and the final "D" left
 * the line on a physical device at the largest OS font size while every emulator and unit test
 * reported it fitting. Below 384dp it did not fit at all: `maxLines = 1` clipped the "D" outright.
 * Fitting to a budget rather than to the exact width is what stops a sub-percent difference in text
 * advance — a font revision, a rasteriser, an accessibility setting we have not met — from taking
 * the last glyph off the release's headline element again.
 */
private const val WORDMARK_WIDTH_BUDGET = 0.92f

/** The lockup's design size. Density-pixels, so the OS font scale never changes how big it draws. */
private val WORDMARK_SIZE = 58.dp

/**
 * M-196: the recents rows the lead gap is sized for, whatever the real count. Six puts the block
 * where it sat with six recents before M-196; rows past the screen scroll into view.
 */
private const val RESERVED_RECENT_ROWS = 6

/** Stand-in rows for [RESERVED_RECENT_ROWS]: measured for their height only, never shown. */
private val RESERVED_RECENTS =
    List(RESERVED_RECENT_ROWS) { RecentFileUi(Uri.EMPTY, "reserved.md", 0L, available = true) }

/**
 * Welcome / start screen (shown when no file is open). Visual design per the
 * reference mockup: faint ¶ pilcrow serif watermark (upper third), purple-accent
 * serif wordmark, sparkle divider, subtitle, cream "Open file" button, recent files
 * list, footer. All colors from the token layer.
 */
/**
 * Places [content] under a leading gap of at most [gapRange]'s end where the viewport has room for it, and shrinks
 * that gap by exactly as much as it must where the viewport does not, then places [below] directly
 * under [content].
 *
 * **M-196: the gap yields to [content] plus [reserve], never to [below].** [reserve] is measured and
 * never placed or drawn, and has no semantics. So [content] has one position however tall [below]
 * grows or shrinks, and [below] runs past the bottom of the screen into the scroll when it is taller
 * than what [reserve] set aside.
 *
 * **[gapRange]'s start is a floor under that** (the settings gear's bottom edge, so the wordmark never starts
 * above it where large text leaves no room), and it gives way where the viewport cannot fit
 * [content] below it: [content] staying on screen wins over clearing the gear.
 *
 * There is deliberately NO "short viewport" threshold here. A tuned screen constant is what put the
 * Open button off the bottom in landscape in the first place, and any constant picked today is wrong
 * on a phone nobody here has measured. The gap is whatever [viewportHeight] has left once [content]
 * and [reserve] have been measured, clamped to [gapRange]: tall screens clamp, short ones give back only
 * the difference, and foldables, tablets and split-screen are covered without anyone having tested
 * them because nothing is keyed to a particular screen.
 *
 * [viewportHeight] must be passed in: this sits inside a vertical scroll, where the incoming max
 * height is infinite, so the layout cannot discover the visible height for itself.
 */
@Composable
private fun YieldingTopGap(
    viewportHeight: Dp,
    gapRange: ClosedRange<Dp>,
    reserve: @Composable () -> Unit,
    below: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val unplacedReserve: @Composable () -> Unit = { Box(Modifier.clearAndSetSemantics {}) { reserve() } }
    Layout(contents = listOf(content, below, unplacedReserve)) { (contentM, belowM, reserveM), constraints ->
        val placeable = contentM.single().measure(constraints)
        val belowPlaceable = belowM.single().measure(constraints)
        val reserved = reserveM.single().measure(constraints).height
        val room = viewportHeight.roundToPx() - placeable.height
        val gap = maxOf(room - reserved, gapRange.start.roundToPx())
            .coerceAtMost(room)
            .coerceIn(0, gapRange.endInclusive.roundToPx())
        layout(
            maxOf(placeable.width, belowPlaceable.width),
            gap + placeable.height + belowPlaceable.height,
        ) {
            placeable.placeRelative(0, gap)
            belowPlaceable.placeRelative(0, gap + placeable.height)
        }
    }
}

/**
 * The faint ¶ brand mark, laid out so that **the top edge of its ink is the top edge of this
 * composable**. That is the whole point of it existing rather than a `Text`.
 *
 * A `Text` is laid out to the FONT's line box, and at this size Source Serif 4's ascent leaves
 * ~106dp of empty leading above the ¶'s ink. Anchoring the ink to anything therefore means
 * cancelling that leading, and the only way to cancel it on a `Text` is a negative offset — which
 * drags the glyph's clip rectangle up with it and strands a hard flat edge in mid-screen. So the
 * glyph is measured and drawn directly instead: [android.graphics.Paint.getTextBounds] returns the
 * INK box (relative to the drawing origin, y measured from the baseline and negative above it),
 * which is reported as this layout's height and used to place the baseline. There is no leading to
 * cancel and no negative offset anywhere.
 *
 * The reported WIDTH is the glyph's ADVANCE, not its ink, so that centring this composable places
 * the mark exactly where centring the old `Text` did — the mark moves vertically in this change and
 * in no other direction.
 *
 * The size is taken in [Dp] and converted at the current density on purpose: the mark is a brand
 * graphic, not body text, and must not scale with the OS accessibility font setting.
 */
@Composable
private fun PilcrowInkMark(fontSize: Dp, color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val paint = remember(context, density, fontSize, color) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(context, R.font.source_serif_4_bold)
            textSize = with(density) { fontSize.toPx() }
            this.color = color.toArgb()
        }
    }
    val ink = remember(paint) { Rect().also { paint.getTextBounds(PILCROW, 0, PILCROW.length, it) } }
    Layout(
        modifier = modifier
            .testTag(WELCOME_WATERMARK_TEST_TAG)
            .drawBehind {
                // ink.top is NEGATIVE (the ink starts above the baseline), so a baseline at
                // -ink.top puts the ink's top edge on this node's own top edge — the anchor.
                drawIntoCanvas { it.nativeCanvas.drawText(PILCROW, 0f, -ink.top.toFloat(), paint) }
            },
    ) { _, _ ->
        layout(ceil(paint.measureText(PILCROW)).toInt(), ink.height()) {}
    }
}

/** M-307: moves focus to [target] when this enters composition, in keyboard mode only. */
@Composable
private fun FocusOnEntryInKeyboardMode(target: FocusRequester) {
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        if (inputMode.inputMode == InputMode.Keyboard) target.requestFocus()
    }
}

@Composable
@Suppress("LongParameterList") // A leaf composable's callbacks; one more than the threshold.
fun WelcomeScreen(
    modifier: Modifier = Modifier,
    recentFiles: List<RecentFileUi> = emptyList(),
    /**
     * A document is being restored. **M-115.** While true the three ways in — Open, New file
     * and a recent — are disabled and a progress line is shown, because a load that completes emits
     * its document straight over whatever is in the slot: a document created or opened in that
     * window is silently replaced, and anything typed into it is gone (Safeguard 1).
     *
     * Defaults to false, so every existing call site and every golden renders exactly as before.
     *
     * **This is a NARROWING, not a closure.** `openFromIntent` — an "Open with" from another app —
     * reaches the ViewModel without passing through this screen. Closing it needs the M-109
     * redesign; see that row.
     */
    isLoading: Boolean = false,
    /**
     * The reason the last open attempt failed, or null if none. **M-126.** Shown as a persistent
     * line here rather than only as a toast, because this is where a user whose file failed to
     * open actually ends up: a toast that clears itself after 2.8s leaves them looking at a
     * welcome screen with no document and no explanation, which is what they read as "the app is
     * broken". It stays until the next open attempt.
     *
     * Defaults to null, so every existing call site and every golden renders exactly as before —
     * the same construction `isLoading` uses above.
     */
    loadErrorMessage: String? = null,
    /**
     * Why the last document was not reopened at launch, or null. Set when the previous reopen never
     * finished (crash-loop guard); said once. Defaults to null, so every existing call site and
     * golden renders as before.
     */
    notReopenedMessage: String? = null,
    onOpenFile: () -> Unit = {},
    onCreateFile: () -> Unit = {},
    onOpenAnyFile: () -> Unit = {},
    onOpenRecent: (Uri) -> Unit = {},
    onRemoveRecent: (Uri) -> Unit = {},
    /** S8-A211: the user looks for the file of a row that cannot open. Null: the build has no file finder. */
    onFindFileAgain: ((Uri) -> Unit)? = null,
    onClearRecents: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /**
     * M-177: the one-time rating card. Decided in the ViewModel; false by default, so every
     * existing call site and golden renders exactly as before.
     */
    showRatingCard: Boolean = false,
    onRatingNotNow: () -> Unit = {},
    onRatingRate: () -> Unit = {},
    /**
     * M-174: the "this version is over 2 months old" note, in the rating card's slot. The ViewModel
     * never has both due at once — the note wins. False by default, like the card.
     */
    showUpdateNote: Boolean = false,
    onDismissUpdateNote: () -> Unit = {},
    // M-162b: the Files screen, for the notes folders the user added.
    onOpenFiles: () -> Unit = {},
) {
    val c = mdColors()
    // Guard the destructive "Clear recents" with a confirm dialog (QA #5). rememberSaveable so the
    // dialog survives a rotation, matching the app's other confirm dialogs.
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    // The wordmark is a brand graphic, not body text: size it in density-pixels (dp → sp at the
    // current density) so it stays stable under the OS accessibility font scale instead of
    // ballooning/truncating. Identical to sp at the default scale. (The ¶ mark is sized the same
    // way, in [PilcrowInkMark], which takes its size in dp directly.)
    //
    // The two edges the ¶ mark is anchored between, in root coordinates, so their difference is
    // this Box's own top-to-gear-bottom distance whatever sits above the screen. Written by
    // onGloballyPositioned during layout; read one frame later. Measuring beats deriving here: the
    // gear's bottom is 4dp of padding plus half a minimum-touch-target IconButton plus half a 22dp
    // glyph, and three numbers that must be kept in step by hand is exactly the kind of tuned
    // arithmetic this rule exists to replace.
    var boxTopInRoot by remember { mutableFloatStateOf(Float.NaN) }
    var gearBottomInRoot by remember { mutableFloatStateOf(Float.NaN) }

    // M-196: the bottom edge of the gear BUTTON (its 40dp circle, not the glyph inside it). The
    // welcome block's wordmark never starts above it, whatever the font scale.
    var gearButtonBottomInRoot by remember { mutableFloatStateOf(Float.NaN) }
    val wordmarkFontSize = with(LocalDensity.current) { WORDMARK_SIZE.toSp() }
    // M-307: with a hardware keyboard the screen opens with the gear focused (Close file, Back from
    // Settings), not with focus nowhere. Touch mode and TalkBack are left alone.
    val gearFocus = remember { FocusRequester() }
    FocusOnEntryInKeyboardMode(gearFocus)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.primaryBackground)
            .onGloballyPositioned { boxTopInRoot = it.positionInRoot().y }
            // M-309: TalkBack speaks the pane title when the screen appears.
            .semantics { paneTitle = "PilcrowMD" },
    ) {
        // Large faint ¶ mark behind the wordmark. It is BACKGROUND TEXTURE, not a frame: its ink
        // is narrower than the wordmark and the word overhangs it, which is intentional.
        //
        // WHERE IT SITS IS A RULE, NOT A NUMBER: the TOP EDGE OF THE ¶'s INK sits on the BOTTOM
        // EDGE OF THE SETTINGS GEAR, in both orientations. That edge is read from the layout below
        // (`gearBottomInRoot`), so moving the gear, repadding it or resizing its glyph moves the
        // mark with it. The figure it replaced — `padding(top = 40.dp)` — was a tuned number that
        // put the mark far too low in landscape and let the wordmark cross its bowl in portrait.
        //
        // DO NOT enlarge it. DO NOT give it a negative offset. The offset ban is why this is drawn
        // by [PilcrowInkMark] and not by a `Text`: a `Text` is 106dp of empty leading above the
        // glyph's ink at this size, so anchoring its INK to an edge 39dp down the screen would have
        // meant placing the Text at -67dp. A negative offset drags the clip rectangle up with the
        // glyph and strands a hard flat edge in MID-SCREEN — that defect reached a device once, at
        // 620dp with offset(y = -206.dp). [PilcrowInkMark] has no leading to cancel: its box IS the
        // ink, so a POSITIVE padding expresses the rule exactly, and the only cut that remains is
        // the screen's own bottom edge, which is flush and invisible.
        //
        // 280dp is the ORIGINAL size and not a free parameter. It was enlarged to 324dp during the
        // PilcrowMD rename on the theory that a wider wordmark needed a wider mark behind it, and the
        // device rejected that: the ¶ reached down to the Open button in portrait, and in landscape
        // the wordmark sat on the bottom edge.
        //
        // DO NOT tune toward "it clears the viewport". At 280dp it does not clear the S24+ — it bleeds
        // a few dp off the bottom edge in landscape, which is the harmless flush case above, and is
        // what the pre-rename composition did too. No size clears every phone; a 360dp-wide one
        // overruns even at 280dp. So there is no dp figure here on purpose: ASK THE DEVICE with
        // `adb shell wm size` and `adb shell wm density`, and never read geometry off a golden. A
        // hardcoded viewport in this comment once went stale against the hardware and a whole round
        // of reasoning was correct arithmetic on a screen nobody owns.
        //
        // The goldens do NOT guard this placement and must not be cited as if they did: their 0.05
        // tolerance passes a 40dp shift and an 11% size change over a mark drawn at 0.06 alpha, and
        // the wordmark's antialiased edges fall inside the mark's own luminance band, so no
        // threshold can bound the glyph from an image either. WelcomeWatermarkAnchorTest reads the
        // rule off the layout instead, in both orientations.
        //
        // Composed only once the gear has been measured — one frame later, at 6% alpha, which is
        // why this is a plain null check and not a placeholder.
        // NaN until both edges have been reported; NaN - NaN is NaN, so one check covers both.
        val gearBottom = with(LocalDensity.current) {
            (gearBottomInRoot - boxTopInRoot).takeIf { it.isFinite() }?.toDp()
        }
        // 0 until the gear has been measured, one frame after the first layout.
        val gearButtonBottom = with(LocalDensity.current) {
            (gearButtonBottomInRoot - boxTopInRoot).takeIf { it.isFinite() }?.toDp() ?: 0.dp
        }
        if (gearBottom != null) {
            PilcrowInkMark(
                fontSize = 280.dp,
                color = c.primaryText.copy(alpha = 0.06f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = gearBottom),
            )
        }

        // Brand + CTA + recents + footer in one scroll. The inner box is at least a viewport
        // tall, so the footer sits at the screen bottom when the list is short, and scrolls
        // into view (no overlap) once the recents list grows past the screen.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight),
                ) {
                    // Content (top-anchored)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // M-196: THE BLOCK HAS ONE POSITION. The gap is sized as if the recents
                        // list held RESERVED_RECENT_ROWS rows, whatever it really holds, 0 included,
                        // so the block (wordmark to "Browse all files") never moves as the list grows
                        // or empties, and a tap aimed at Open lands on Open. It is where the block sat
                        // with that many recents before M-196, except that the wordmark never starts
                        // above the gear's bottom edge (large text, landscape). Rows past the screen continue below
                        // the fold and the page scrolls; nothing is hidden. The list and the transient
                        // loading/error lines sit BELOW the block and are not measured into the gap,
                        // so they cannot move it either. (Supersedes M-67's first-run position, which
                        // gave the empty screen the full gap.)
                        //
                        // The lead gap is 206dp WHERE THERE IS ROOM, and yields where there is not, so
                        // the Open button is never pushed off the bottom. What is reserved runs
                        // through the "Browse all files" line BELOW the button, not just the button:
                        // reserving to the button alone parks it flush against the bottom edge with
                        // no breathing room and pushes the fallback link off screen, which a device
                        // pass rejected. 206dp rather than the
                        // original 186dp because the wordmark font dropped 72dp -> 58dp to fit the
                        // longer "PilcrowMD": the text block is shorter, and the 20dp puts the
                        // divider, tagline and CTA back on their original rows.
                        YieldingTopGap(
                            viewportHeight = viewportHeight,
                            gapRange = gearButtonBottom..206.dp,
                            reserve = { RecentsSection(RESERVED_RECENTS) },
                            below = {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    // M-162b: the notes folders. Under the block, not in it: M-196 gives
                                    // the block one position, and a row inside it would move Open.
                                    BrowseFoldersRow(isLoading, onOpenFiles)
                                    // M-115: the restore is running and the actions above are inert —
                                    // say so, rather than leaving taps silently doing nothing. Token
                                    // colour only (Safeguard 4); rendered only while loading, so the
                                    // resting layout and every golden are untouched.
                                    if (isLoading) {
                                        Spacer(Modifier.height(16.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = c.secondaryText,
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = stringResource(R.string.welcome_loading_last_document),
                                                color = c.secondaryText,
                                                fontSize = 13.sp,
                                            )
                                        }
                                    }
                                    // M-126: a failed open says so, and keeps saying so. Colour from
                                    // the token layer only (Safeguard 4); rendered only when a load has
                                    // actually failed, so the resting layout and every golden are
                                    // untouched.
                                    if (loadErrorMessage != null) {
                                        Spacer(Modifier.height(16.dp))
                                        Text(
                                            text = loadErrorMessage,
                                            color = c.error,
                                            fontSize = 13.sp,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                    NotReopenedNote(notReopenedMessage)
                                    // M-177/M-174: between the fallback link and Recent. In the slot below
                                    // the block, like the recents, so it cannot move the block (M-196).
                                    PromptSlot(
                                        showUpdateNote = showUpdateNote,
                                        showRatingCard = showRatingCard,
                                        onDismissUpdateNote = onDismissUpdateNote,
                                        onRatingNotNow = onRatingNotNow,
                                        onRatingRate = onRatingRate,
                                    )
                                    RecentsSection(
                                        recentFiles,
                                        onOpenRecent,
                                        onRemoveRecent,
                                        onFindFileAgain,
                                        isLoading,
                                    ) { showClearConfirm = true }
                                }
                            },
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Serif wordmark over the faint ¶ watermark (drawn in the outer Box). One
                                // continuous string at a uniform size: the accent brackets the lockup at both
                                // ends (P … MD) so "MD" reads as part of the mark, not as a suffix or a title.
                                //
                                // SHRINK TO FIT THE LINE, never grow past the design size. The lockup is
                                // measured against the width it actually has and scaled down only if it
                                // does not fit inside [WORDMARK_WIDTH_BUDGET]; where it already fits it
                                // renders untouched. `softWrap = false` is the second half of the rule and
                                // the more important half: should a fit ever be missed, the run must run
                                // past its box rather than break "PilcrowMD" in the middle of a word.
                                val wordmark = buildAnnotatedString {
                                    withStyle(SpanStyle(color = c.accent)) { append("P") }
                                    withStyle(SpanStyle(color = c.primaryText)) { append("ilcrow") }
                                    withStyle(SpanStyle(color = c.accent)) { append("MD") }
                                }
                                val measurer = rememberTextMeasurer()
                                BoxWithConstraints(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val style = TextStyle(
                                        fontFamily = sourceSerif4Family,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = wordmarkFontSize,
                                    )
                                    val budget = constraints.maxWidth * WORDMARK_WIDTH_BUDGET
                                    val natural = measurer
                                        .measure(wordmark, style, softWrap = false, maxLines = 1)
                                        .size.width
                                    // SCALE IN DP, NOT SP. Above the OS's large font settings the sp->px
                                    // conversion is non-linear (API 34+ `FontScaleConverter`), so
                                    // multiplying an sp size by a fraction does NOT shrink the drawn text
                                    // by that fraction — measured here at 842px against an 828px budget
                                    // when the arithmetic was done in sp. Dp is linear, and `toSp()` is an
                                    // exact inverse of the converter, so doing the arithmetic in dp and
                                    // converting once lands on the size that was actually asked for.
                                    val fittedDp = if (natural == 0 || natural <= budget) {
                                        WORDMARK_SIZE
                                    } else {
                                        WORDMARK_SIZE * (budget / natural)
                                    }
                                    val fitted = with(LocalDensity.current) { fittedDp.toSp() }
                                    Text(
                                        text = wordmark,
                                        fontFamily = sourceSerif4Family,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = fitted,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }

                                Spacer(Modifier.height(16.dp))

                                // Sparkle divider: line ✦ line
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        Modifier.height(
                                            1.dp,
                                        ).width(44.dp).background(c.accent.copy(alpha = 0.45f)),
                                    )
                                    Text(
                                        text = "✦",
                                        color = c.accent,
                                        fontSize = 14.sp,
                                        modifier = Modifier.clearAndSetSemantics {},
                                    )
                                    Box(
                                        Modifier.height(
                                            1.dp,
                                        ).width(44.dp).background(c.accent.copy(alpha = 0.45f)),
                                    )
                                }

                                Spacer(Modifier.height(16.dp))

                                Text(
                                    text = stringResource(R.string.welcome_tagline),
                                    fontFamily = sourceSerif4Family,
                                    fontSize = 16.sp,
                                    color = c.secondaryText,
                                )

                                Spacer(Modifier.height(44.dp))

                                // Cream CTA. M-117: while disabled it is dimmed with OPAQUE colours, the
                                // dimmed colour pre-mixed with the screen background, not with alpha:
                                // it is the one dimmed action with a FILL, and it sits over the ¶
                                // watermark, so a translucent fill let the watermark show through it as a
                                // dark band. Flat while disabled, as a disabled button is.
                                val ctaFill = c.creamButton.dimmedOverWhen(isLoading, c.primaryBackground)
                                val ctaContent = c.onCreamButton.dimmedOverWhen(isLoading, c.primaryBackground)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shadow(if (isLoading) 0.dp else 12.dp, RoundedCornerShape(16.dp), clip = false)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(ctaFill)
                                        .clickable(enabled = !isLoading, role = Role.Button) { onOpenFile() }
                                        .padding(vertical = 18.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = null,
                                        tint = ctaContent,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(R.string.welcome_open_file),
                                        color = ctaContent,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 18.sp,
                                    )
                                }

                                // M-91: start from nothing. Deliberately SECONDARY — an outline
                                // rather than a second cream fill — so the primary action stays
                                // unambiguous for the far more common case of opening a file that
                                // already exists. It is also why it is shorter than the CTA above:
                                // this screen's layout rule (M-67) gives the lead gap away to
                                // content, so every dp added here is a dp taken from the recents
                                // list on a short viewport.
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .dimmedWhen(isLoading)
                                        .clip(RoundedCornerShape(16.dp))
                                        .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                        .clickable(enabled = !isLoading, role = Role.Button) { onCreateFile() }
                                        .padding(vertical = 14.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.NoteAdd,
                                        contentDescription = null,
                                        tint = c.primaryText,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(R.string.welcome_create_file),
                                        color = c.primaryText,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 16.sp,
                                    )
                                }
                                // Secondary, low-emphasis fallback: the primary CTA filters the picker to
                                // text/Markdown, but some providers report .md as application/octet-stream
                                // (hidden by that filter). This opens the picker unfiltered so a mislabeled
                                // Markdown file is still reachable. (Opening any file is read-only — rendering
                                // never writes back.)
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = stringResource(R.string.welcome_browse_all_files),
                                    color = c.secondaryText,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .dimmedWhen(isLoading)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = !isLoading, role = Role.Button) { onOpenAnyFile() }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        // Clearance so the last item never collides with the footer below.
                        Spacer(Modifier.height(96.dp))
                    }

                    // Footer: line 📄 line / "Supports .md files" — bottom of the >=viewport box.
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier.height(
                                    1.dp,
                                ).width(36.dp).background(c.secondaryText.copy(alpha = 0.25f)),
                            )
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = c.secondaryText.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp),
                            )
                            Box(
                                Modifier.height(
                                    1.dp,
                                ).width(36.dp).background(c.secondaryText.copy(alpha = 0.25f)),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.welcome_supports_md),
                            color = c.secondaryText.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }

        // Settings entry: app-wide settings live here, reachable only from home.
        // Drawn last so it sits above the scrollable content and stays tappable.
        ButtonName(
            stringResource(R.string.welcome_settings_description),
            Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.focusRequester(gearFocus),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.welcome_settings_description),
                    tint = c.secondaryText,
                    // The ¶ mark's anchor: the gear GLYPH's bottom edge, not the 48dp touch target's.
                    modifier = Modifier
                        .size(22.dp)
                        .onGloballyPositioned {
                            gearBottomInRoot = it.positionInRoot().y + it.size.height
                            // The icon's parent layout is the IconButton's circle, so this is the
                            // button's visible bottom edge, read rather than derived from its sizes.
                            it.parentLayoutCoordinates?.let { button ->
                                gearButtonBottomInRoot = button.positionInRoot().y + button.size.height
                            }
                        },
                )
            }
        }

        // Confirm before clearing the Recents list (QA #5). The list is a convenience index, not
        // document data — no Essential-Safeguard implications — but the guard prevents an accidental
        // wipe. Token-coloured to match the app's other confirm dialogs (Safeguard 4).
        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                containerColor = c.secondarySurface,
                titleContentColor = c.primaryText,
                textContentColor = c.secondaryText,
                title = { Text(stringResource(R.string.welcome_clear_recents_title)) },
                text = { Text(stringResource(R.string.welcome_clear_recents_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        showClearConfirm = false
                        onClearRecents()
                    }) {
                        Text(stringResource(R.string.welcome_clear_recents_confirm), color = c.accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirm = false }) {
                        Text(stringResource(R.string.welcome_clear_recents_cancel), color = c.secondaryText)
                    }
                },
            )
        }
    }
}

/**
 * M-177: "Enjoying PilcrowMD?" — a card in the page, never a dialog. Both buttons hide it for good.
 * Colours from the token layer only (Safeguard 4).
 */
/**
 * The restore skipped the last file because it did not open cleanly last time. Plain secondary text:
 * nothing has failed just now. Nothing is drawn, and nothing takes room, when [message] is null.
 */
@Composable
private fun NotReopenedNote(message: String?) {
    if (message == null) return
    Spacer(Modifier.height(16.dp))
    Text(
        text = message,
        color = mdColors().secondaryText,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RatingCard(onNotNow: () -> Unit, onRate: () -> Unit) {
    val c = mdColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.secondarySurface)
            .border(1.dp, c.toolbarBorder, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                imageVector = Icons.Outlined.StarOutline,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.padding(top = 2.dp).size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.welcome_rating_title),
                    color = c.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(text = stringResource(R.string.store_rating_ask), color = c.secondaryText, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onNotNow) {
                Text(
                    stringResource(R.string.welcome_rating_not_now),
                    color = c.secondaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.width(4.dp))
            Button(
                onClick = onRate,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) {
                Text(
                    stringResource(R.string.welcome_rating_rate),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * The one slot the welcome prompts share. The ViewModel never has both due at once; if a caller
 * passed both, the note still wins, as M-177 rules.
 */
@Composable
internal fun PromptSlot(
    showUpdateNote: Boolean,
    showRatingCard: Boolean,
    onDismissUpdateNote: () -> Unit,
    onRatingNotNow: () -> Unit,
    onRatingRate: () -> Unit,
) {
    if (!showUpdateNote && !showRatingCard) return
    Spacer(Modifier.height(20.dp))
    if (showUpdateNote) {
        UpdateNote(onDismiss = onDismissUpdateNote)
    } else {
        RatingCard(onNotNow = onRatingNotNow, onRate = onRatingRate)
    }
}

/**
 * M-174: an inline note, never a dialog, and store-neutral — it reads correctly for Play, F-Droid
 * and GitHub installs, and links nowhere. × snoozes it. Colours from the token layer only.
 */
@Composable
private fun UpdateNote(onDismiss: () -> Unit) {
    val c = mdColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.secondarySurface)
            .border(1.dp, c.toolbarBorder, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Update,
            contentDescription = null,
            tint = c.accent,
            modifier = Modifier.padding(top = 12.dp).size(18.dp),
        )
        Text(
            text = stringResource(R.string.update_note_text),
            color = c.secondaryText,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
        )
        ButtonName(stringResource(R.string.update_note_dismiss_description)) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.update_note_dismiss_description),
                    tint = c.secondaryText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** M-162b: the way into the Files screen, an outline row like New file. Inert while a restore runs (M-115). */
@Composable
private fun BrowseFoldersRow(isLoading: Boolean, onOpenFiles: () -> Unit) {
    val c = mdColors()
    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .dimmedWhen(isLoading)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .clickable(enabled = !isLoading) { onOpenFiles() }
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Folder,
            contentDescription = null,
            tint = c.primaryText,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.welcome_browse_folders),
            color = c.primaryText,
            fontWeight = FontWeight.Medium,
            fontSize = 16.sp,
        )
    }
}

/** The Recent header, its Clear action and one [RecentRow] per file; nothing when [recentFiles] is empty. */
@Suppress("LongParameterList") // the list and what each of its actions does
@Composable
private fun RecentsSection(
    recentFiles: List<RecentFileUi>,
    onOpenRecent: (Uri) -> Unit = {},
    onRemoveRecent: (Uri) -> Unit = {},
    onFindFileAgain: ((Uri) -> Unit)? = null,
    isLoading: Boolean = false,
    onClear: () -> Unit = {},
) {
    if (recentFiles.isEmpty()) return
    val c = mdColors()
    var lost by remember { mutableStateOf<RecentFileUi?>(null) }
    lost?.let { LostFileSheet(it.displayName, it.uri, onFindFileAgain, onRemoveRecent) { lost = null } }
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(28.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.welcome_recent_header),
                color = c.secondaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.welcome_recent_clear),
                color = c.accent,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { onClear() }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        recentFiles.forEach { r ->
            RecentRow(r, onOpenRecent, onRemoveRecent, isLoading, onLost = { lost = r })
        }
    }
}

@Composable
internal fun RecentRow(
    r: RecentFileUi,
    onOpenRecent: (Uri) -> Unit,
    onRemoveRecent: (Uri) -> Unit,
    isLoading: Boolean = false,
    /** S8-A211: a tap on a row that cannot open. */
    onLost: () -> Unit = {},
) {
    val c = mdColors()
    val nameColor = if (r.opens) {
        c.primaryText
    } else {
        c.secondaryText.copy(alpha = 0.5f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .saysSavedCopy(r.hasCopy)
            .clickable(enabled = !isLoading, role = Role.Button) { if (r.opens) onOpenRecent(r.uri) else onLost() }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Description,
            contentDescription = null,
            tint = if (r.opens) {
                c.secondaryText
            } else {
                c.secondaryText.copy(
                    alpha = 0.4f,
                )
            },
            modifier = Modifier.size(18.dp).dimmedWhen(isLoading),
        )
        Spacer(Modifier.width(12.dp))
        // The remove button to the right stays undimmed: it still works during a load.
        Column(modifier = Modifier.weight(1f).dimmedWhen(isLoading)) {
            // M-221: a name that does not fit keeps its last 8 characters, shortened in the middle.
            FileNameText(name = r.displayName, color = nameColor, fontSize = 15.sp)
            Text(
                text = if (r.opens) {
                    relativeTime(r.lastOpened)
                } else {
                    stringResource(R.string.welcome_recent_unavailable, relativeTime(r.lastOpened))
                },
                color = c.secondaryText.copy(alpha = 0.6f),
                fontSize = 12.sp,
            )
        }
        ButtonName(stringResource(R.string.welcome_recent_remove_description)) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.welcome_recent_remove_description),
                tint = c.secondaryText.copy(alpha = 0.5f),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { onRemoveRecent(r.uri) }
                    .padding(4.dp)
                    .size(16.dp),
            )
        }
    }
}

/**
 * M-117: an action the load gate has switched off must LOOK switched off. `clickable(enabled = false)`
 * removes the click and the ripple and nothing else, so without this a disabled action rendered
 * exactly like an enabled one. The opacity is a theme token; every colour stays a token.
 *
 * Translucent by design, which is right for a control with no fill of its own (an outline, text, an
 * icon): whatever is behind it, the scrolling ¶ watermark included, already shows through it when it
 * is enabled, so dimming cannot reveal anything new. A FILLED control is different: dimming turns
 * its opaque fill translucent. The Open file button is the one such control, and uses
 * [dimmedOverWhen] instead.
 */
private fun Modifier.dimmedWhen(disabled: Boolean): Modifier = if (disabled) alpha(DISABLED_ACTION_ALPHA) else this

/**
 * When [disabled], the colour [dimmedWhen] would produce over [background], as an OPAQUE colour: the
 * same token opacity, pre-mixed. For a control drawn over something other than the plain background,
 * where a translucent fill would let that something show through.
 */
private fun Color.dimmedOverWhen(disabled: Boolean, background: Color): Color =
    if (disabled) copy(alpha = DISABLED_ACTION_ALPHA).compositeOver(background) else this

private fun relativeTime(ts: Long): String =
    DateUtils.getRelativeTimeSpanString(ts, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
