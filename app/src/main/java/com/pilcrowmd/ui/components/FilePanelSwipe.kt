// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.animation.ValueAnimator
import android.app.Activity
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/**
 * S8-A152: the swipe-removed row (S8-A154: of Recent, Favorites or My folders). [pending] is hidden
 * and can still come back with Undo; once
 * the snackbar goes without Undo it is handed to [onCommit] and kept hidden ([gone]) until the list no
 * longer has it, so it does not flash back while the removal is written.
 *
 * S8-A165 (F-13): [pending] is the row as it was swiped. If the list loses it, or its [stamp] (the
 * time the user last put it there: opened, starred) changes while the snackbar is up, the user has
 * acted on the file since, so the removal is dropped. Only the stamp counts: the row's other fields
 * (found, has its grant) are filled in by checks that land later, and must not undo a swipe.
 *
 * S8-A180: a rotation or a resize builds the screen again. The row still waiting then ([waitAgainFor])
 * waits again on the new screen, hidden and with a new snackbar, so Undo stays on offer.
 */
@Stable
internal class SwipeRemoval<T>(
    private val key: (T) -> Uri,
    private val stamp: (T) -> Any?,
    private val onCommit: (Uri) -> Unit,
) {
    val snackbar = SnackbarHostState()
    var pending by mutableStateOf<T?>(null)
        private set
    var gone by mutableStateOf(emptySet<Uri>())
        private set

    // The row that waited on the screen before this one, until the list is there to find it in.
    private var before by mutableStateOf<Uri?>(null)

    /** The row still waiting for its snackbar to end. */
    val waiting: Uri? get() = pending?.let(key) ?: before

    val hidden: Set<Uri> get() = gone + setOfNotNull(waiting)

    fun waitAgainFor(uri: Uri) {
        before = uri
    }

    /** A row swiped away. A row still waiting for its snackbar is removed for good first. */
    fun remove(row: T) {
        pending?.let(::commit)
        pending = row
    }

    fun undo() {
        pending = null
    }

    fun commit(row: T) {
        val uri = key(row)
        gone = gone + uri
        if (pending == row) pending = null
        onCommit(uri)
    }

    /** The list changed: forget removed rows it no longer has, and drop a pending row the user acted on. */
    fun onRows(rows: List<T>) {
        if (before != null && rows.isNotEmpty()) {
            pending = rows.firstOrNull { key(it) == before }
            before = null
        }
        gone = gone.filterTo(mutableSetOf()) { uri -> rows.any { key(it) == uri } }
        val swiped = pending ?: return
        val now = rows.firstOrNull { key(it) == key(swiped) }
        if (now == null || stamp(now) != stamp(swiped)) pending = null
    }
}

@Composable
internal fun <T> rememberSwipeRemoval(
    rows: List<T>,
    key: (T) -> Uri,
    stamp: (T) -> Any?,
    @StringRes removedText: Int,
    onRemove: (Uri) -> Unit,
): SwipeRemoval<T> {
    val current by rememberUpdatedState(onRemove)
    val currentKey by rememberUpdatedState(key)
    val currentStamp by rememberUpdatedState(stamp)
    val newRemoval = { SwipeRemoval<T>({ currentKey(it) }, { currentStamp(it) }) { current(it) } }
    // With the time: a panel closed by the rotation may be opened again much later, and by then the row
    // has come back and stays.
    val saver = Saver<SwipeRemoval<T>, ArrayList<String>>(
        save = { removal -> removal.waiting?.let { arrayListOf(it.toString(), "${SystemClock.elapsedRealtime()}") } },
        restore = { (uri, savedAt) ->
            val fresh = SystemClock.elapsedRealtime() - savedAt.toLong() < WAIT_AGAIN_LIMIT_MS
            newRemoval().apply { if (fresh) waitAgainFor(Uri.parse(uri)) }
        },
    )
    // A key of its own, one for each list: the panel sits elsewhere in the tree when a rotation changes one
    // pane to two, and the place in the tree is what the default key is made of.
    val removal = rememberSaveable(saver = saver, key = "swipe-removal-$removedText") { newRemoval() }
    LaunchedEffect(rows) { removal.onRows(rows) }
    val removed = stringResource(removedText)
    val undo = stringResource(R.string.toolbar_undo)
    LaunchedEffect(removal.pending) {
        val row = removal.pending ?: return@LaunchedEffect
        val result = removal.snackbar.showSnackbar(removed, undo, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) removal.undo() else removal.commit(row)
    }
    // Leaving the list (another tab, a file opened) ends the chance to undo: the removal stands. A
    // rotation or a resize is not leaving it: the row waits again on the new screen (S8-A180).
    val activity = LocalView.current.context as? Activity
    DisposableEffect(removal) {
        onDispose {
            if (activity?.isChangingConfigurations != true) removal.pending?.let(removal::commit)
        }
    }
    return removal
}

/** Longer than any rotation takes. */
private const val WAIT_AGAIN_LIMIT_MS = 10_000L

/**
 * S8-A152: the one-time swipe hint: the tip line above the list and the top row's nudge. S8-A154: one
 * hint for the whole panel, on whichever list (Recent, Favorites, My folders) first has a row; its
 * text speaks of "this list", so it fits all three.
 */
@Stable
internal class SwipeHint {
    var tipOpen by mutableStateOf(false)
    var nudgePx by mutableFloatStateOf(0f)

    /** Closed: the tip goes and a nudge still running stops where the row rests. */
    var closed by mutableStateOf(false)
        private set

    fun close() {
        tipOpen = false
        closed = true
        nudgePx = 0f
    }
}

/**
 * Waits for [pending] (the hint was never shown), then opens the tip, records it as shown through
 * [onShown], and nudges the top row [NUDGE] left and back once; no nudge when animations are off.
 */
@Composable
internal fun rememberSwipeHint(pending: Boolean, onShown: () -> Unit): SwipeHint {
    val hint = remember { SwipeHint() }
    val pendingNow by rememberUpdatedState(pending)
    val shown by rememberUpdatedState(onShown)
    val distance = with(LocalDensity.current) { NUDGE.toPx() }
    LaunchedEffect(hint) {
        snapshotFlow { pendingNow }.first { it }
        hint.tipOpen = true
        shown()
        if (ValueAnimator.areAnimatorsEnabled()) {
            animate(0f, -distance, animationSpec = tween(NUDGE_MS)) { v, _ -> if (!hint.closed) hint.nudgePx = v }
            animate(-distance, 0f, animationSpec = tween(NUDGE_MS)) { v, _ -> if (!hint.closed) hint.nudgePx = v }
        }
    }
    return hint
}

private val NUDGE = 36.dp
private const val NUDGE_MS = 280

/**
 * S8-A152: a row that slides left over "Remove"; past half its width it is removed. The row itself
 * stays the TalkBack target: its Remove is in its actions (S8-A154: on every list that swipes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeToRemove(
    onRemove: () -> Unit,
    modifier: Modifier,
    nudgePx: () -> Float = { 0f },
    content: @Composable () -> Unit,
) {
    val current by rememberUpdatedState(onRemove)
    // Plain remember, not the saveable default: a row Undo brings back must start settled, not restore
    // the slid-out state it left with (and be removed again).
    val density = LocalDensity.current
    val swipe = remember(density) {
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            density = density,
            confirmValueChange = { it == SwipeToDismissBoxValue.EndToStart },
            positionalThreshold = { it / 2 },
        )
    }
    // Removed once the row has slid all the way out, not at the release: the slide is seen to the end.
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue == SwipeToDismissBoxValue.EndToStart) current()
    }
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        // Only while the row is moved (a drag, or the hint's nudge): nothing drawn, and nothing for
        // TalkBack to land on, behind a row at rest.
        backgroundContent = {
            if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart || nudgePx() < 0f) RemoveUnderneath()
        },
    ) {
        Box(Modifier.offset { IntOffset(nudgePx().roundToInt(), 0) }) { content() }
    }
}

/** What a swiped row uncovers: the trash icon and Remove, at the end, on the error colour. */
@Composable
private fun RemoveUnderneath() {
    val c = mdColors()
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(c.error)
            .padding(horizontal = 20.dp)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Delete,
            contentDescription = null,
            tint = c.onError,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text = stringResource(R.string.files_remove), color = c.onError, fontSize = 14.sp)
    }
}

/** S8-A152: the one-time tip above the list; a tap closes it. */
@Composable
internal fun SwipeTip(onClose: () -> Unit) {
    Text(
        text = stringResource(R.string.file_panel_swipe_hint),
        color = mdColors().secondaryText,
        fontSize = 13.sp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClose)
            .wrapContentHeight()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    )
}

/**
 * S8-A154: a panel list whose rows swipe away, shared by Recent, Favorites and My folders: the
 * one-time tip, the rows (the top one carries the hint's nudge), and the Undo snackbar. A removed row
 * is hidden at once and handed to [onRemove] only when the snackbar goes without Undo, so Undo needs
 * nothing stored back. [row] draws a row, [footer] (if any) follows the last one. The last
 * item and the snackbar keep clear of the tab's [buttons] (their size; a tab without any passes zero).
 * [stamp] is when the user last put the row in the list (see [SwipeRemoval]); null if it has none.
 */
@Suppress("LongParameterList") // the list's parts, each a plain value; a holder would only rename them
@Composable
internal fun <T> SwipeRemoveList(
    rows: List<T>,
    key: (T) -> Uri,
    stamp: (T) -> Any?,
    @StringRes removedText: Int,
    onRemove: (Uri) -> Unit,
    state: FilePanelState,
    actions: FilePanelActions,
    buttons: DpSize,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
    row: @Composable (item: T) -> Unit,
) {
    val removal = rememberSwipeRemoval(rows, key, stamp, removedText, onRemove)
    val hint = rememberSwipeHint(state.swipeHintPending, actions.onSwipeHintShown)
    val shown = rows.filter { key(it) !in removal.hidden }
    Box(modifier = modifier) {
        // The bottom padding lets the last item scroll clear of the buttons.
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = buttons.height)) {
            if (hint.tipOpen) {
                item(key = "swipe-tip") { SwipeTip(onClose = hint::close) }
            }
            itemsIndexed(shown, key = { _, item -> key(item).toString() }) { index, item ->
                SwipeToRemove(
                    onRemove = {
                        hint.close()
                        removal.remove(item)
                    },
                    // The rows below close the gap smoothly; the top row also carries the hint's nudge.
                    modifier = Modifier.animateItem(),
                    nudgePx = if (index == 0) ({ hint.nudgePx }) else ({ 0f }),
                ) {
                    row(item)
                }
            }
            if (footer != null) {
                item(key = "footer") { footer() }
            }
        }
        SnackbarHost(
            hostState = removal.snackbar,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) { PanelSnackbar(it, buttons) }
    }
}

@Composable
private fun PanelSnackbar(data: SnackbarData, buttons: DpSize) {
    val c = mdColors()
    Snackbar(
        snackbarData = data,
        modifier = Modifier.clearOfButtons(buttons),
        containerColor = c.secondarySurface,
        contentColor = c.primaryText,
        // Primary text, not the accent: the accent reads 3.7:1 on this surface (as on the bottom bar).
        actionColor = c.primaryText,
    )
}

/**
 * The snackbar's margins: above the tab's [buttons]. A phone on its side has no room there, and the snackbar was
 * squeezed to nothing: it goes beside them (S8-A180).
 */
private fun Modifier.clearOfButtons(buttons: DpSize): Modifier = layout { measurable, constraints ->
    val beside = buttons.height > 0.dp && constraints.maxHeight < (buttons.height + SNACKBAR_ROOM).roundToPx()
    val margin = SNACKBAR_MARGIN.roundToPx()
    val end = if (beside) buttons.width.roundToPx() + margin / 2 else margin
    val bottom = if (beside) margin else maxOf(buttons.height, SNACKBAR_MARGIN).roundToPx()
    val snackbar = measurable.measure(constraints.offset(-margin - end, -bottom))
    layout(snackbar.width + margin + end, snackbar.height + bottom) { snackbar.placeRelative(margin, 0) }
}

private val SNACKBAR_MARGIN = 16.dp

/** The height a snackbar of one line needs, with a little air above it. */
private val SNACKBAR_ROOM = 64.dp
