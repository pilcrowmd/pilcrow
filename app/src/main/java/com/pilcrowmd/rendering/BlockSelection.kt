// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.text.Selection
import android.text.Spannable
import android.text.method.ArrowKeyMovementMethod
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.R

/**
 * M-157: long-press selects text inside ONE reader block, with the platform's handles and copy menu.
 * Selection across blocks is M-163 and is not this.
 *
 * Call at the END of a bind, after the text, the footnote tap target and the search highlight are in
 * place. Every bind calls it, so a recycled holder is selectable whatever it showed before.
 *
 * Why the movement method is installed by hand: `setTextIsSelectable` installs a plain
 * ArrowKeyMovementMethod, and Markwon then leaves a non-null method alone, so links, footnote markers
 * and image taps would all go dead. [ReaderMovementMethod] is that same selection method plus the tap.
 *
 * Why the accessibility delegate: a focused selectable TextView offers TalkBack a click action (on
 * API 29 and 30; measured, 34 and later leave it out), so every
 * paragraph would be announced "double-tap to activate" although a tap on it does nothing (its links
 * are spans, which TalkBack lists on their own). The delegate drops that action from any block with
 * no click listener. A `<details>` header has one, is not selectable, and keeps its click.
 */
fun TextView.enableBlockSelection() {
    setTextIsSelectable(true)
    movementMethod = ReaderMovementMethod
    setOnLongClickListener(NearestWordOnEmptySpace)
    // A prose block already has FootnoteMarkerAccessibility, which applies the same rule; replacing it
    // here would silently take away every marker's TalkBack button (M-76).
    if (!ViewCompat.hasAccessibilityDelegate(this)) ViewCompat.setAccessibilityDelegate(this, NoClickWithoutListener)
}

/** Drops the click action a selectable block would announce, unless [host] really has a click. */
internal fun AccessibilityNodeInfoCompat.dropClickWithoutListener(host: View) {
    if (!host.hasOnClickListeners()) {
        removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
        isClickable = false
    }
}

/** Hides the click action a selectable block would otherwise announce, unless the view has a click. */
private object NoClickWithoutListener : AccessibilityDelegateCompat() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.dropClickWithoutListener(host)
    }
}

/**
 * True when [event] ends a plain tap: no selection showing, released before a long-press would have
 * fired, and lifted within a touch slop of where it went down. Anything else belongs to the selection
 * or is a swipe, so neither a link nor a footnote may act on it.
 * The duration check is what stops a long-press that selected nothing (on blank space, say) from
 * opening the link under the finger when it lifts.
 */
internal fun TextView.isPlainTap(event: MotionEvent): Boolean = !hasSelection() &&
    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() &&
    !movedPastSlop(event)

/**
 * Where this block's current gesture went down, so an ACTION_UP can tell a tap from a swipe. A fast
 * swipe can reach a block as DOWN then UP with no MOVE past the list's slop between, so the list never
 * takes it over and the UP lands here, quick and with no selection: it passed the other checks and
 * opened whatever link sat under the finger at the END of the swipe (S8-A110). Kept on the view, not
 * the shared movement method, because split touches send each block its own DOWN; keyed by downTime,
 * so a lone UP, with no DOWN on record, still taps.
 */
private class DownPoint(val downTime: Long, val rawX: Float, val rawY: Float, val x: Float, val y: Float)

/**
 * Where the finger now long-pressing this block went down, in the block's own coordinates; null when none is
 * down. It is forgotten here: the platform keeps the ACTION_UP of a long-press from the movement method,
 * which forgets it for every other gesture.
 */
internal fun TextView.takeFingerDown(): Pair<Float, Float>? = (getTag(R.id.reader_down_point) as? DownPoint)?.let {
    setTag(R.id.reader_down_point, null)
    it.x to it.y
}

private fun TextView.movedPastSlop(up: MotionEvent): Boolean {
    val down = getTag(R.id.reader_down_point) as? DownPoint ?: return false
    if (down.downTime != up.downTime) return false
    val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    val dx = up.rawX - down.rawX
    val dy = up.rawY - down.rawY
    return dx * dx + dy * dy > slop * slop
}

/**
 * The selection movement `setTextIsSelectable` installs, plus a tap on a [ClickableSpan] (links,
 * footnote markers, relative-image taps).
 *
 * The span is found the way the platform's LinkMovementMethod finds it, so what counts as a hit on a
 * link is unchanged. Two differences, both deliberate: a press does not select the link (that would
 * fight a real selection), and only a [isPlainTap] fires it, so a long-press on a link selects it and
 * does not open it. It acts on ACTION_UP alone, so a lone UP still taps, as the footnote tests send it;
 * an UP that ended more than a touch slop from its own DOWN is a swipe and never taps.
 *
 * A second finger on this block is a pinch starting, not a selection: see [endBlockSelection].
 */
object ReaderMovementMethod : ArrowKeyMovementMethod() {
    override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> widget.setTag(
                R.id.reader_down_point,
                DownPoint(event.downTime, event.rawX, event.rawY, event.x, event.y),
            )
            MotionEvent.ACTION_POINTER_DOWN -> {
                widget.setTag(R.id.reader_down_point, null)
                endBlockSelection(widget)
                return true
            }
        }
        val plainTap = event.actionMasked == MotionEvent.ACTION_UP && widget.isPlainTap(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            widget.setTag(R.id.reader_down_point, null)
        }
        if (plainTap) {
            val span = clickableSpanUnder(widget, buffer, event)
            if (span != null) {
                span.onClick(widget)
                return true
            }
        }
        return super.onTouchEvent(widget, buffer, event)
    }

    private fun clickableSpanUnder(widget: TextView, buffer: Spannable, event: MotionEvent): ClickableSpan? {
        val layout = widget.layout ?: return null
        val x = event.x.toInt() - widget.totalPaddingLeft + widget.scrollX
        val y = event.y.toInt() - widget.totalPaddingTop + widget.scrollY
        val offset = layout.getOffsetForHorizontal(layout.getLineForVertical(y), x.toFloat())
        return buffer.getSpans(offset, offset, ClickableSpan::class.java).firstOrNull()
    }
}

/**
 * End any text selection under [root], and any long-press still waiting to start one.
 *
 * Called when a second finger lands and when a pinch begins. Long-press must not eat a pinch: two
 * fingers held still for half a second would otherwise select a word under the first. And a block
 * left mid-selection is a view carrying gesture state into the pinch's re-bind (see M-106).
 */
internal fun endBlockSelection(root: View) {
    if (root is TextView) {
        root.cancelLongPress()
        if (root.hasSelection()) {
            (root.text as? Spannable)?.let { Selection.removeSelection(it) }
            root.clearFocus()
        }
    }
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) endBlockSelection(root.getChildAt(i))
    }
}

/**
 * Ends selection when a second finger lands ANYWHERE in the reader. The movement method sees a second
 * finger only on its own block: touch events are split per child, so a pinch whose fingers land on two
 * blocks sends the second finger to the other block, and only the list sees both. Never intercepts.
 */
object SecondFingerEndsSelection : RecyclerView.SimpleOnItemTouchListener() {
    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) endBlockSelection(rv)
        return false
    }
}

/**
 * The reader list's layout manager. A selectable block takes focus on its first tap, and a stock
 * RecyclerView answers focus by scrolling the whole focused block on screen: tap a paragraph whose
 * top is above the viewport and the page jumps to that top. In touch mode focus comes only from a tap
 * or a long-press, on text the reader is already looking at, so it does not scroll. Out of touch mode
 * (keyboard, D-pad) focus moves the reader's place, so the list scrolls to it as usual. A moving cursor
 * or selection handle still brings its own line into view; that path is a rectangle request, not this.
 */
class ReaderLayoutManager(context: Context) : LinearLayoutManager(context) {
    override fun onRequestChildFocus(
        parent: RecyclerView,
        state: RecyclerView.State,
        child: View,
        focused: View?,
    ): Boolean = parent.isInTouchMode || super.onRequestChildFocus(parent, state, child, focused)
}
