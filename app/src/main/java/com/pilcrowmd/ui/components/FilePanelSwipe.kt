// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.animation.ValueAnimator
import android.net.Uri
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
 */
@Stable
internal class SwipeRemoval(private val onCommit: (Uri) -> Unit) {
    val snackbar = SnackbarHostState()
    var pending by mutableStateOf<Uri?>(null)
        private set
    var gone by mutableStateOf(emptySet<Uri>())

    val hidden: Set<Uri> get() = pending?.let { gone + it } ?: gone

    /** A row swiped away. A row still waiting for its snackbar is removed for good first. */
    fun remove(uri: Uri) {
        pending?.let(::commit)
        pending = uri
    }

    fun undo() {
        pending = null
    }

    fun commit(uri: Uri) {
        gone = gone + uri
        if (pending == uri) pending = null
        onCommit(uri)
    }
}

@Composable
internal fun rememberSwipeRemoval(
    rows: List<Uri>,
    @StringRes removedText: Int,
    onRemove: (Uri) -> Unit,
): SwipeRemoval {
    val current by rememberUpdatedState(onRemove)
    val removal = remember { SwipeRemoval { current(it) } }
    LaunchedEffect(rows) {
        removal.gone = removal.gone.filterTo(mutableSetOf()) { uri -> uri in rows }
    }
    val removed = stringResource(removedText)
    val undo = stringResource(R.string.toolbar_undo)
    LaunchedEffect(removal.pending) {
        val uri = removal.pending ?: return@LaunchedEffect
        val result = removal.snackbar.showSnackbar(removed, undo, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) removal.undo() else removal.commit(uri)
    }
    // Leaving the list (another tab, a file opened) ends the chance to undo: the removal stands.
    DisposableEffect(removal) { onDispose { removal.pending?.let(removal::commit) } }
    return removal
}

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
 * nothing stored back. [row] draws a row, [footer] (if any) follows the last one. [bottomClearance]
 * keeps the last item and the snackbar clear of the tab's buttons; a tab without one passes 0.
 */
@Suppress("LongParameterList") // the list's parts, each a plain value; a holder would only rename them
@Composable
internal fun <T> SwipeRemoveList(
    rows: List<T>,
    key: (T) -> Uri,
    @StringRes removedText: Int,
    onRemove: (Uri) -> Unit,
    state: FilePanelState,
    actions: FilePanelActions,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
    row: @Composable (item: T) -> Unit,
) {
    val removal = rememberSwipeRemoval(rows.map(key), removedText, onRemove)
    val hint = rememberSwipeHint(state.swipeHintPending, actions.onSwipeHintShown)
    val shown = rows.filter { key(it) !in removal.hidden }
    Box(modifier = modifier) {
        // The bottom padding lets the last item scroll clear of the buttons.
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomClearance)) {
            if (hint.tipOpen) {
                item(key = "swipe-tip") { SwipeTip(onClose = hint::close) }
            }
            itemsIndexed(shown, key = { _, item -> key(item).toString() }) { index, item ->
                SwipeToRemove(
                    onRemove = {
                        hint.close()
                        removal.remove(key(item))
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
        ) { PanelSnackbar(it, bottom = maxOf(bottomClearance, SNACKBAR_MIN_BOTTOM)) }
    }
}

@Composable
private fun PanelSnackbar(data: SnackbarData, bottom: Dp) {
    val c = mdColors()
    Snackbar(
        snackbarData = data,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottom),
        containerColor = c.secondarySurface,
        contentColor = c.primaryText,
        // Primary text, not the accent: the accent reads 3.7:1 on this surface (as on the bottom bar).
        actionColor = c.primaryText,
    )
}

/** The snackbar's margin above the bottom bar on a tab without buttons. */
private val SNACKBAR_MIN_BOTTOM = 16.dp
