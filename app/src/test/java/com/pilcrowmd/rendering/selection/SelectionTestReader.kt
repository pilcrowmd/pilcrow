// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.core.content.IntentCompat
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.rendering.DetailsState
import com.pilcrowmd.rendering.ImageBase
import com.pilcrowmd.rendering.MarkdownImageLoader
import com.pilcrowmd.rendering.ParagraphSeamState
import com.pilcrowmd.rendering.ReaderImages
import com.pilcrowmd.rendering.ReaderLayoutManager
import com.pilcrowmd.rendering.RecyclerAdapterEntries
import com.pilcrowmd.rendering.SecondFingerEndsSelection
import com.pilcrowmd.rendering.applyReaderBottomSpacer
import com.pilcrowmd.rendering.buildPilcrowMarkwon
import com.pilcrowmd.rendering.setFootnoteTapHandler
import com.pilcrowmd.ui.theme.DarkColorScheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** A note in the reader's own list, adapter and selection, with fingers to put on it. */
internal class SelectionTestReader(activity: Activity, markdown: String, private val heightPx: Int = 4000) {
    private val markwon = buildPilcrowMarkwon(
        activity,
        images = ReaderImages(MarkdownImageLoader.createImageLoader(activity), ImageBase()),
    )
    private val prepare = PrepareReaderModelUseCase(markwon::parse, ParseMarkdownHeadingsUseCase())
    val details = DetailsState()
    private val seams = ParagraphSeamState()
    val list = RecyclerView(activity)
    val openedNotes = mutableListOf<Int>()
    val opened = mutableListOf<Intent>()

    /** The texts given to the share sheet. */
    val shared get() = opened.mapNotNull { chooser ->
        IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
            ?.getStringExtra(Intent.EXTRA_TEXT)
    }
    var active = false
    val controller: ReaderSelectionController
    var model: ReaderModel = prepare.prepare(markdown, RenderMode.MARKDOWN)
        private set

    init {
        list.layoutManager = ReaderLayoutManager(activity)
        controller = ReaderSelectionController(
            list,
            details,
            ReaderWords.ENGLISH,
            MainScope(),
            markwon = { markwon },
            open = { opened += it },
            onActive = { active = it },
        )
        list.addOnItemTouchListener(SecondFingerEndsSelection)
        list.setTag(R.id.details_state, details)
        list.setFootnoteTapHandler { openedNotes += it }
        applyReaderBottomSpacer(list)
        list.adapter = RecyclerAdapterEntries.buildMarkdownAdapter(activity, markwon, details = details, seams = seams)
        show(model)
        activity.setContentView(list)
        settle()
    }

    /** What the reader does when a model arrives. */
    fun show(model: ReaderModel) {
        this.model = model
        val markdown = model as? ReaderModel.Markdown
        details.load(model.content, markdown?.details.orEmpty())
        markdown?.let { seams.seams = it.seams }
        controller.show(model, DarkColorScheme)
        (list.adapter as io.noties.markwon.recycler.MarkwonAdapter).setParsedMarkdown(markwon, model.blocks)
        list.adapter!!.notifyDataSetChanged()
    }

    fun prepared(markdown: String, mode: RenderMode = RenderMode.MARKDOWN): ReaderModel =
        prepare.prepare(markdown, mode)

    fun settle() {
        idle()
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        list.layout(0, 0, 1080, heightPx)
        idle()
    }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    fun letPass(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    fun view(block: Int): View = list.findViewHolderForAdapterPosition(block)!!.itemView

    fun text(block: Int): TextView = view(block).blockText()!!

    /** The middle of [word] in [block], on the list. */
    fun at(block: Int, word: String): Pair<Float, Float> {
        val textView = text(block)
        val start = textView.text.indexOf(word)
        check(start >= 0) { "'$word' is not in block $block" }
        val layout = textView.layout
        val line = layout.getLineForOffset(start)
        val x = (layout.getPrimaryHorizontal(start) + layout.getPrimaryHorizontal(start + word.length)) / 2
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        val corner = android.graphics.Rect()
        list.offsetDescendantRectToMyCoords(textView, corner)
        return corner.left + textView.totalPaddingLeft + x to corner.top + textView.totalPaddingTop + y
    }

    private var downTime = 0L

    fun send(action: Int, at: Pair<Float, Float>, time: Long = SystemClock.uptimeMillis()) {
        if (action == MotionEvent.ACTION_DOWN) downTime = time
        val event = MotionEvent.obtain(downTime, time, action, at.first, at.second, 0)
        list.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    /** The mouse with its left button down, or let go. */
    fun mouse(action: Int, at: Pair<Float, Float>) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val button = if (action == MotionEvent.ACTION_UP) 0 else MotionEvent.BUTTON_PRIMARY
        val pointer = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val place = MotionEvent.PointerCoords().apply {
            x = at.first
            y = at.second
        }
        val now = SystemClock.uptimeMillis()
        val source = InputDevice.SOURCE_MOUSE
        val event = MotionEvent.obtain(
            downTime, now, action, 1, arrayOf(pointer), arrayOf(place), 0, button, 1f, 1f, 0, 0, source, 0,
        )
        list.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    fun secondFinger(first: Pair<Float, Float>, second: Pair<Float, Float>) {
        val fingers = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i } }
        val places = arrayOf(first, second).map { (x, y) ->
            MotionEvent.PointerCoords().also {
                it.x = x
                it.y = y
            }
        }.toTypedArray()
        val action = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downTime, now, action, 2, fingers, places, 0, 0, 1f, 1f, 0, 0, 0, 0)
        list.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    fun tap(at: Pair<Float, Float>) {
        send(MotionEvent.ACTION_DOWN, at)
        send(MotionEvent.ACTION_UP, at)
        // Past the double-tap window, or the next tap is read as its second half.
        letPass(ViewConfiguration.getDoubleTapTimeout() + 100L)
    }

    /** A tap that follows the last one at once. Its times are its own: showing the menu moves the clock on. */
    fun quickTap(at: Pair<Float, Float>) {
        val down = if (lastQuickTap == 0L) SystemClock.uptimeMillis() else lastQuickTap + QUICK_MS
        send(MotionEvent.ACTION_DOWN, at, down)
        send(MotionEvent.ACTION_UP, at, down)
        lastQuickTap = down
    }

    private var lastQuickTap = 0L

    /** Puts a finger down at [at] and leaves it there until it counts as held. */
    fun hold(at: Pair<Float, Float>) {
        send(MotionEvent.ACTION_DOWN, at)
        letPass(ViewConfiguration.getLongPressTimeout() + 100L)
    }

    fun holdAndLift(at: Pair<Float, Float>) {
        hold(at)
        send(MotionEvent.ACTION_UP, at)
    }

    /** Takes the handle at the start or end of the selection and drags it to the middle of the line at [to]. */
    fun dragHandle(start: Boolean, to: Pair<Float, Float>) {
        val end = controller.layer.endPoint(start)!!
        val finger = end.x to end.bottom + HANDLE_REACH
        send(MotionEvent.ACTION_DOWN, finger)
        // The finger is below the line it moves, by this much.
        val below = finger.second - (end.top + end.bottom) / 2
        send(MotionEvent.ACTION_MOVE, to.first to to.second + below)
        send(MotionEvent.ACTION_UP, to.first to to.second + below)
    }

    /** What Copy would give for the selection now; "" when nothing is selected. */
    fun copied(): String = controller.selection.selected?.let(::copyOf).orEmpty()

    fun copyOf(selected: SelectedText): String = runBlocking {
        ReaderCopyText(markwon, model, details, ReaderWords.ENGLISH, "Image").of(selected)
    }

    fun copyOfAll(): String = copyOf(controller.selection.everything())

    private companion object {
        const val HANDLE_REACH = 6f
        const val QUICK_MS = 50L
    }
}
