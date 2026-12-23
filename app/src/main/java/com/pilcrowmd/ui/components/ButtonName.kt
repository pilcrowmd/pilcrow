// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.pilcrowmd.ui.theme.mdColors
import kotlinx.coroutines.launch

/**
 * S8-A174 (GitHub #56): an icon-only button that shows its [name] on a long-press, or under a hovering
 * mouse. The one component for all of them. The long-press never triggers [button], also when the finger
 * lifts on it; a tap, a scroll or a swipe that starts on it works as before; a disabled button answers
 * too. TalkBack notices nothing: it reads the button's own label, so [name] must be that same text.
 *
 * The long-press is read here and not by [TooltipBox] ([TooltipBox]'s own input adds a long-press
 * action to TalkBack's tree and moves the button in its reading order, see JumpControlsTalkBackTest).
 * [modifier] places the button in its parent (align, padding).
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ButtonName(name: String, modifier: Modifier = Modifier, button: @Composable () -> Unit) {
    val state = rememberTooltipState()
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .pointerInput(state) {
                awaitEachGesture {
                    if (awaitLongPress()) {
                        scope.launch { state.show() }
                        consumeUntilUp()
                    }
                }
            }
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.type == PointerType.Mouse }) {
                            when (event.type) {
                                PointerEventType.Enter -> scope.launch { state.show() }
                                PointerEventType.Exit -> state.dismiss()
                            }
                        }
                    }
                }
            },
    ) {
        NameTooltip(name, state, button)
    }
}

/** The name's look, for every button: the token colours, over [anchor] (or under it near the top). */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun NameTooltip(name: String, state: TooltipState, anchor: @Composable () -> Unit) {
    val c = mdColors()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(containerColor = c.secondarySurface, contentColor = c.primaryText) { Text(name) }
        },
        state = state,
        // Never takes the focus: over the formatting bar that would close the keyboard.
        focusable = false,
        enableUserInput = false,
        content = anchor,
    )
}

/** A finger (or pen) went down and stayed for the long-press time: not lifted, scrolled or moved away. */
private suspend fun AwaitPointerEventScope.awaitLongPress(): Boolean {
    // The initial pass: before the button, which would otherwise take the press for itself.
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    if (down.type == PointerType.Mouse) return false
    return try {
        withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
        false
    } catch (_: PointerEventTimeoutCancellationException) {
        true
    }
}

/** Keeps the rest of the gesture from the button, so lifting the finger is not a tap. */
private suspend fun AwaitPointerEventScope.consumeUntilUp() {
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/** A long-pressed button that is a View inside the reader: its name and where it is there, in pixels. */
internal class PressedViewButton(val name: String, val offset: IntOffset, val size: IntSize) {
    companion object {
        /** [button] as seen from [reader], the View its place is measured in. */
        fun of(button: View, reader: View): PressedViewButton {
            val at = IntArray(2).also(button::getLocationInWindow)
            val origin = IntArray(2).also(reader::getLocationInWindow)
            return PressedViewButton(
                button.contentDescription?.toString().orEmpty(),
                IntOffset(at[0] - origin[0], at[1] - origin[1]),
                IntSize(button.width, button.height),
            )
        }
    }
}

/** [ButtonName]'s tooltip for a View button: shown once for each new [pressed]. Draws and reads as nothing else. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ViewButtonName(pressed: PressedViewButton) {
    val state = rememberTooltipState()
    val size = with(LocalDensity.current) { pressed.size.width.toDp() to pressed.size.height.toDp() }
    Box(Modifier.absoluteOffset { pressed.offset }.size(size.first, size.second)) {
        NameTooltip(pressed.name, state) { Spacer(Modifier.fillMaxSize()) }
    }
    LaunchedEffect(pressed) { state.show() }
}
