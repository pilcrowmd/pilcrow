// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.hypot

/**
 * The fingers of a selection across blocks: hold a word or tap it twice to select it, go on dragging to take
 * more words, drag a handle to move that end, and near the top or bottom edge the page scrolls by itself. A
 * mouse selects by dragging over the text. Any tap, or a second finger, ends the selection; that tap opens
 * nothing.
 *
 * It takes an event from the list only while it drags, or for the tap that ends a selection. All other
 * events reach the blocks and the list as they always did, so taps, scrolling and the pinch are untouched.
 */
@Suppress("TooManyFunctions") // the steps of one gesture; they share its state
internal class ReaderSelectionTouch(
    private val list: RecyclerView,
    private val selection: ReaderSelection,
    private val layer: ReaderSelectionLayer,
    /** Called when a drag starts and when it ends: the menu hides in between. */
    private val onDragging: () -> Unit,
    /** Called when the page scrolled by itself. */
    private val onScrolledByEdge: () -> Unit,
) : RecyclerView.OnItemTouchListener {

    /** What a drag extends: [anchor] stays selected. ([dx], [dy]) leads from the finger to the text it moves. */
    private class Drag(val anchor: SelectedText, val byWord: Boolean, val dx: Float, val dy: Float)

    private var drag: Drag? = null
    val isDragging get() = drag != null

    private val density = list.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(list.context).scaledTouchSlop
    private val doubleTapSlop = ViewConfiguration.get(list.context).scaledDoubleTapSlop
    private var downX = 0f
    private var downY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
    private var mayBeTap = false

    /** When and where the last tap was lifted: a second one soon after, at the same place, selects a word. */
    private var tapTime = LONG_AGO
    private var tapX = 0f
    private var tapY = 0f

    /** Whether that tap ended a selection. It opened nothing, so on a link the next one is a tap of its own. */
    private var tapEndedSelection = false

    /** Where the drag began, and whether the finger has clearly moved since: one that only rests scrolls nothing. */
    private var dragX = 0f
    private var dragY = 0f
    private var hasMoved = false
    private val hold = Runnable { startAtFinger() }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stop()
                downX = e.x
                downY = e.y
                fingerX = e.x
                fingerY = e.y
                // A finger that stops a moving page is no tap and no hold.
                mayBeTap = list.scrollState == RecyclerView.SCROLL_STATE_IDLE
                layer.handleAt(e.x, e.y)?.let { startOnHandle(it) }
                if (mayBeTap && isSecondTap(e)) {
                    startAtFinger()
                } else if (mayBeTap) {
                    list.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> secondFinger()
            MotionEvent.ACTION_MOVE -> {
                fingerX = e.x
                fingerY = e.y
                if (hypot(e.x - downX, e.y - downY) > slop) {
                    if (mayBeTap && e.isButtonPressed(MotionEvent.BUTTON_PRIMARY)) startByMouse()
                    notAHold()
                }
                if (drag != null) follow(e)
            }
            MotionEvent.ACTION_UP -> return lifted(e)
            MotionEvent.ACTION_CANCEL -> stop()
        }
        return drag != null
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> secondFinger()
            MotionEvent.ACTION_MOVE -> if (drag != null) follow(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop()
        }
    }

    /** A block took the gesture for itself: a wide table or code block is panning. */
    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) notAHold()
    }

    /** Ends the gesture in progress; what is selected stays. */
    fun stop() {
        notAHold()
        if (drag == null) return
        drag = null
        lastFrame = 0L
        list.removeCallbacks(edgeScroll)
        onDragging()
    }

    /** True when this event ends here and must not reach the block under the finger. */
    private fun lifted(e: MotionEvent): Boolean {
        val wasDragging = drag != null
        val isTap = mayBeTap
        stop()
        if (wasDragging) return true
        if (isTap) {
            tapTime = e.eventTime
            tapX = e.x
            tapY = e.y
            tapEndedSelection = selection.selected != null
        }
        if (!isTap || selection.selected == null) return false
        selection.clear()
        return true
    }

    private fun secondFinger() {
        stop()
        selection.clear()
    }

    private fun notAHold() {
        mayBeTap = false
        list.removeCallbacks(hold)
    }

    private fun startAtFinger() {
        val word = layer.wordToHold(downX, downY) ?: return
        list.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        selection.select(word)
        start(Drag(word, byWord = true, dx = 0f, dy = 0f))
    }

    private fun isSecondTap(e: MotionEvent) = e.eventTime - tapTime <= ViewConfiguration.getDoubleTapTimeout() &&
        hypot(e.x - tapX, e.y - tapY) <= doubleTapSlop &&
        !(tapEndedSelection && layer.opensAt(e.x, e.y))

    /** A drag with the left button, from the letter it went down on; beside the text it drags the page. */
    private fun startByMouse() {
        val place = layer.textUnder(downX, downY)?.let { layer.placeAt(downX, downY) } ?: return
        start(Drag(SelectedText(place, place), byWord = false, dx = 0f, dy = 0f))
    }

    private fun startOnHandle(isStart: Boolean) {
        val selected = selection.selected ?: return
        val end = layer.endPoint(isStart) ?: return
        val stays = if (isStart) selected.end else selected.start
        // The middle of the line the handle points at, so the finger under the line moves that line's end.
        start(Drag(SelectedText(stays, stays), byWord = false, end.x - downX, (end.top + end.bottom) / 2 - downY))
    }

    private fun start(started: Drag) {
        mayBeTap = false
        tapTime = LONG_AGO // a tap right after a double tap is a first one again
        drag = started
        dragX = fingerX
        dragY = fingerY
        hasMoved = false
        // Or a sideways drag would open the file panel.
        list.parent?.requestDisallowInterceptTouchEvent(true)
        onDragging()
    }

    private fun follow(e: MotionEvent) {
        fingerX = e.x
        fingerY = e.y
        extendToFinger()
        hasMoved = hasMoved || hypot(fingerX - dragX, fingerY - dragY) > slop
        if (hasMoved && edgeSpeed() != 0f) startEdgeScroll()
    }

    private fun extendToFinger() {
        val drag = drag ?: return
        val place = layer.placeAt(fingerX + drag.dx, fingerY + drag.dy) ?: return
        val to = if (drag.byWord) layer.wordAround(place) else SelectedText(place, place)
        val before = selection.selected
        selection.select(drag.anchor, to)
        if (selection.selected != before && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            list.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE) // as Android's own handles
        }
    }

    // --- scrolling near an edge ------------------------------------------------------------

    private var lastFrame = 0L
    private var pixelsOwed = 0f

    private val edgeScroll = object : Runnable {
        override fun run() {
            val speed = edgeSpeed()
            val down = if (speed > 0) 1 else -1
            if (drag == null || speed == 0f || !list.canScrollVertically(down)) {
                lastFrame = 0L
                return
            }
            val now = SystemClock.uptimeMillis()
            val seconds = if (lastFrame == 0L) 0f else (now - lastFrame).coerceIn(0, LONGEST_FRAME_MS) / MS_PER_SECOND
            lastFrame = now
            pixelsOwed += speed * seconds
            val step = pixelsOwed.toInt()
            pixelsOwed -= step
            if (step != 0) {
                list.scrollBy(0, step)
                extendToFinger()
                onScrolledByEdge()
            }
            list.postOnAnimation(this)
        }
    }

    private fun startEdgeScroll() {
        if (lastFrame != 0L) return
        pixelsOwed = 0f
        list.removeCallbacks(edgeScroll)
        list.postOnAnimation(edgeScroll)
    }

    /** Pixels per second, down positive: 0 away from the edges, and faster the nearer the finger is to one. */
    private fun edgeSpeed(): Float {
        val zone = minOf(EDGE_DP * density, list.height * LARGEST_EDGE)
        val intoTop = (zone - fingerY) / zone
        val intoBottom = (fingerY - (list.height - zone)) / zone
        val depth = maxOf(intoTop, intoBottom).coerceIn(0f, 1f)
        val speed = depth * depth * TOP_SPEED_DP * density
        return if (intoTop > intoBottom) -speed else speed
    }

    private companion object {
        const val LONG_AGO = Long.MIN_VALUE / 2
        const val EDGE_DP = 80f
        const val LARGEST_EDGE = 0.25f // of the list: a low window keeps room between its edges
        const val TOP_SPEED_DP = 1_600f
        const val LONGEST_FRAME_MS = 64L
        const val MS_PER_SECOND = 1_000f
    }
}
