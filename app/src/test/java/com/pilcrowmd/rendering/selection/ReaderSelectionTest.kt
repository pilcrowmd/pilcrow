// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.app.Activity
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.text.SpannableString
import android.text.Spanned
import android.text.style.URLSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.KeyEvent
import android.view.MenuInflater
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.PopupMenu
import com.pilcrowmd.R
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.rendering.FootnoteJumpSpan
import com.pilcrowmd.rendering.clickableSpanAt
import com.pilcrowmd.ui.components.beginPinchScaleGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

/**
 * M-163: a selection across blocks, with fingers on the reader's own list. Every touch goes to the list, as the
 * window sends it, so what the blocks still get (taps on links and markers) is tested along with what they do not.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderSelectionTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private val threeBlocks = "Alpha beta gamma.\n\nDelta epsilon zeta.\n\nEta theta iota.\n"

    private fun reader(markdown: String = threeBlocks, heightPx: Int = 4000) =
        SelectionTestReader(activity, markdown, heightPx)

    private fun startedUrl(): String? = shadowOf(activity).nextStartedActivity?.dataString

    private fun clipboard(): String? =
        (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text
            ?.toString()

    // --- holding and dragging ------------------------------------------------------------------

    @Test
    fun `holding a word selects it, and going on takes whole words in the next blocks`() {
        val r = reader()
        r.hold(r.at(0, "beta"))
        assertEquals("beta", r.copied())
        assertTrue(r.active)
        r.send(MotionEvent.ACTION_MOVE, r.at(1, "epsilon"))
        assertEquals("beta gamma.\n\nDelta epsilon", r.copied())
        r.send(MotionEvent.ACTION_UP, r.at(1, "epsilon"))
        assertEquals("lifting the finger keeps it", "beta gamma.\n\nDelta epsilon", r.copied())
    }

    @Test
    fun `beside the text the hold takes the nearest word, and on a link all of it`() {
        val r = reader("Tiny words (here).\n\nBetween.\n\nMore.\n\nGo to [two words](https://example.com) now.\n")
        val (_, y) = r.at(0, "here")
        r.holdAndLift(1000f to y)
        assertEquals("here", r.copied())
        r.holdAndLift(r.at(3, "words"))
        assertEquals("two words", r.copied())
        assertNull("a hold opens nothing", startedUrl())
    }

    @Test
    fun `a handle goes to another block, and past the other handle`() {
        val r = reader()
        r.holdAndLift(r.at(1, "epsilon"))
        r.dragHandle(start = false, to = r.at(2, "theta"))
        assertEquals("epsilon zeta.\n\nEta th", r.copied().take(23))
        // The end handle, dragged above the start: the start is now where it was let go.
        r.dragHandle(start = false, to = r.at(0, "Alpha"))
        val selected = r.controller.selection.selected!!
        assertEquals(0, selected.start.block)
        assertEquals("the other end stayed", TextPlace(1, "Delta ".length), selected.end)
        // And back down with what is now the start handle.
        r.dragHandle(start = true, to = r.at(2, "iota"))
        assertEquals(TextPlace(1, "Delta ".length), r.controller.selection.selected!!.start)
        assertEquals(2, r.controller.selection.selected!!.end.block)
    }

    @Test
    fun `a table or a code block that is touched is selected whole`() {
        val r = reader("Before it.\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\n```\nx\ny\n```\n\nAfter it.\n")
        r.hold(r.at(0, "Before"))
        r.send(MotionEvent.ACTION_MOVE, 100f to r.view(1).top + 5f)
        assertEquals("Before it.\n\nA\tB\n1\t2", r.copied())
        r.send(MotionEvent.ACTION_MOVE, 100f to r.view(2).top + 5f)
        assertEquals("Before it.\n\nA\tB\n1\t2\n\nx\ny", r.copied())
        r.send(MotionEvent.ACTION_UP, 100f to r.view(2).top + 5f)
        // Upwards into it from the other side.
        r.hold(r.at(3, "After"))
        r.send(MotionEvent.ACTION_MOVE, 100f to r.view(2).bottom - 5f)
        assertEquals("x\ny\n\nAfter", r.copied())
    }

    @Test
    fun `a hold on code, a table or a section's title selects nothing`() {
        val r = reader(
            "| A | B |\n|---|---|\n| 1 | 2 |\n\n```\nx\n```\n\n" +
                "<details>\n<summary>More</summary>\n\nHid.\n\n</details>\n",
        )
        for (block in 0..2) {
            r.holdAndLift(100f to (r.view(block).top + r.view(block).bottom) / 2f)
            assertNull("block $block", r.controller.selection.selected)
        }
    }

    @Test
    fun `near the bottom edge the page scrolls by itself and the selection follows`() {
        val r = reader((1..900).joinToString("\n\n") { "Paragraph number $it." }, heightPx = 1200)
        r.hold(r.at(0, "number"))
        val before = r.controller.layer.placeAt(500f, 1190f)!!.block
        r.send(MotionEvent.ACTION_MOVE, 500f to 1190f)
        r.letPass(3000)
        val after = r.controller.selection.selected!!
        assertTrue("$before -> ${after.end.block}", after.end.block > before + 5)
        assertEquals("the start stays, off screen now", TextPlace(0, "Paragraph ".length), after.start)
        r.send(MotionEvent.ACTION_UP, 500f to 1190f)
        val top = r.list.computeVerticalScrollOffset()
        r.letPass(1000)
        assertEquals("a lifted finger stops it", top, r.list.computeVerticalScrollOffset())
    }

    /** The two ends of the page are where a finger often rests: a tremble there is no wish to scroll. */
    @Test
    fun `a finger that rests near an edge scrolls nothing, on a held word`() {
        val r = reader((1..900).joinToString("\n\n") { "Paragraph number $it." }, heightPx = 1200)
        r.list.scrollBy(0, 3000)
        r.idle()
        for (edge in listOf(20f, 1180f)) {
            val rested = r.list.computeVerticalScrollOffset()
            r.hold(200f to edge)
            assertNotNull("control: a word is held at $edge", r.controller.selection.selected)
            r.send(MotionEvent.ACTION_MOVE, 203f to edge)
            r.letPass(1000)
            assertEquals("held at $edge", rested, r.list.computeVerticalScrollOffset())
            r.send(MotionEvent.ACTION_MOVE, 260f to edge)
            r.letPass(1000)
            assertNotEquals("control: moved at $edge", rested, r.list.computeVerticalScrollOffset())
            r.send(MotionEvent.ACTION_UP, 260f to edge)
            r.controller.end()
        }
    }

    @Test
    fun `a handle that is taken near an edge and rests scrolls nothing`() {
        val r = reader((1..900).joinToString("\n\n") { "Paragraph number $it." }, heightPx = 1200)
        r.holdAndLift(200f to 1150f)
        val rested = r.list.computeVerticalScrollOffset()
        val end = r.controller.layer.endPoint(isStart = false)!!
        val finger = end.x to end.bottom + 6f
        r.send(MotionEvent.ACTION_DOWN, finger)
        r.send(MotionEvent.ACTION_MOVE, finger.first + 3f to finger.second)
        r.letPass(1000)
        assertEquals("on a handle", rested, r.list.computeVerticalScrollOffset())
        r.send(MotionEvent.ACTION_MOVE, finger.first + 60f to finger.second)
        r.letPass(1000)
        assertNotEquals("control: it was on the handle", rested, r.list.computeVerticalScrollOffset())
    }

    // --- the views come and go -----------------------------------------------------------------

    @Test
    fun `scrolled away and back, the selection is on the same words and no other block shows it`() {
        val r = reader((1..80).joinToString("\n\n") { "Paragraph number $it." }, heightPx = 1200)
        r.holdAndLift(r.at(2, "number"))
        val selected = r.controller.selection.selected
        val place = r.controller.layer.endPoint(isStart = true)!!
        r.list.scrollBy(0, 4000)
        r.idle()
        assertNull("its block is off screen", r.controller.layer.endPoint(isStart = true))
        assertFalse("a recycled view shows no selection", r.paintsSelection())
        r.list.scrollBy(0, -4000)
        r.idle()
        assertEquals(selected, r.controller.selection.selected)
        assertEquals(place.x, r.controller.layer.endPoint(isStart = true)!!.x)
        assertEquals(place.bottom, r.controller.layer.endPoint(isStart = true)!!.bottom)
        assertTrue("control: this is how a selection looks", r.paintsSelection())
    }

    @Test
    fun `a bind of every block, and a text set again as when a picture lands, keep the selection`() {
        val r = reader()
        r.holdAndLift(r.at(1, "epsilon"))
        val selected = r.controller.selection.selected
        r.list.adapter!!.notifyDataSetChanged()
        r.settle()
        assertEquals(selected, r.controller.selection.selected)
        assertTrue(r.paintsSelection())
        r.text(1).text = SpannableString(r.text(1).text)
        r.settle()
        assertEquals(selected, r.controller.selection.selected)
        assertTrue(r.paintsSelection())
        assertEquals("epsilon", r.copied())
    }

    @Test
    fun `a hold while the blocks are being bound again selects nothing, and does not crash`() {
        val r = reader()
        val at = r.at(0, "beta")
        r.list.adapter!!.notifyDataSetChanged()
        assertNull(r.controller.layer.wordToHold(at.first, at.second))
        r.settle()
        assertNotNull("control: it can be held once laid out", r.controller.layer.wordToHold(at.first, at.second))
    }

    /** What a new text size or a new font leaves behind until the next layout. */
    @Test
    fun `a drag over a block with no layout yet takes nothing of it, and does not crash`() {
        val r = reader()
        r.hold(r.at(0, "beta"))
        val epsilon = r.at(1, "epsilon")
        r.text(1).setTextSize(TypedValue.COMPLEX_UNIT_PX, r.text(1).textSize + 1f)
        assertNull("control: no layout", r.text(1).layout)
        r.send(MotionEvent.ACTION_MOVE, epsilon)
        assertEquals(TextPlace(0, "Alpha beta".length), r.controller.selection.selected!!.end)
        r.settle()
        assertTrue(r.paintsSelection())
        r.send(MotionEvent.ACTION_MOVE, epsilon)
        assertEquals("control: laid out again", 1, r.controller.selection.selected!!.end.block)
    }

    @Test
    fun `another text ends the selection, the same text built again does not`() {
        val r = reader()
        r.holdAndLift(r.at(1, "epsilon"))
        r.show(r.prepared(r.model.content))
        r.settle()
        assertEquals("epsilon", r.copied())
        r.show(r.prepared("Another note, with words.\n\nAnd more.\n"))
        assertNull(r.controller.selection.selected)
        assertFalse(r.active)
    }

    /** Whether the selection's layer draws anything over the list as it is now. */
    private fun SelectionTestReader.paintsSelection(): Boolean {
        val bitmap = Bitmap.createBitmap(list.width, list.height, Bitmap.Config.ARGB_8888)
        controller.layer.onDrawOver(Canvas(bitmap), list, androidx.recyclerview.widget.RecyclerView.State())
        return !bitmap.sameAs(Bitmap.createBitmap(list.width, list.height, Bitmap.Config.ARGB_8888))
    }

    // --- what ends it ---------------------------------------------------------------------------

    private val linkAndNote = "Some words.\n\nBetween.\n\nMore.\n\n" +
        "Go to [site](https://example.com) and see[^n] it.\n\n[^n]: body\n"

    @Test
    fun `without a selection links and footnotes open on a tap, as before`() {
        val r = reader(linkAndNote)
        r.tap(r.at(3, "site"))
        assertEquals("https://example.com", startedUrl())
        r.tap(r.markerIn(3))
        assertEquals(listOf(4), r.openedNotes)
        assertNull(r.controller.selection.selected)
    }

    @Test
    fun `a tap ends the selection and opens nothing, and the next tap opens again`() {
        for (onNote in listOf(false, true)) {
            val r = reader(linkAndNote)
            r.holdAndLift(r.at(0, "words"))
            r.tap(if (onNote) r.markerIn(3) else r.at(3, "site"))
            assertNull(r.controller.selection.selected)
            assertNull("the link stays shut", startedUrl())
            assertTrue("the note stays shut", r.openedNotes.isEmpty())
        }
        val r = reader(linkAndNote)
        r.holdAndLift(r.at(0, "words"))
        r.tap(r.at(3, "site"))
        r.tap(r.at(3, "site"))
        assertEquals("https://example.com", startedUrl())
    }

    @Test
    fun `with text selected, two quick taps on a link end the selection and open the link`() {
        val r = reader(linkAndNote)
        r.holdAndLift(r.at(0, "words"))
        r.quickTap(r.at(3, "site"))
        assertNull(r.controller.selection.selected)
        assertNull("the first only ends the selection", startedUrl())
        r.quickTap(r.at(3, "site"))
        assertEquals("https://example.com", startedUrl())
        assertNull(r.controller.selection.selected)
    }

    @Test
    fun `with text selected, two quick taps beside a footnote marker open the note, as one tap there does`() {
        val r = reader(linkAndNote)
        r.holdAndLift(r.at(0, "words"))
        val beside = r.markerIn(3).let { (x, y) -> x - 20f to y }
        val (_, textView, at) = r.controller.layer.textUnder(beside.first, beside.second)!!
        assertNull("control: not on the marker", textView.clickableSpanAt(at.x, at.y))
        repeat(2) { r.quickTap(beside) }
        assertEquals(listOf(4), r.openedNotes)
        assertNull(r.controller.selection.selected)
    }

    @Test
    fun `with text selected, two quick taps on another word select that one`() {
        val r = reader()
        r.holdAndLift(r.at(0, "beta"))
        repeat(2) { r.quickTap(r.at(2, "theta")) }
        assertEquals("theta", r.copied())
    }

    @Test
    fun `a third quick tap ends what two have selected`() {
        val r = reader()
        repeat(2) { r.quickTap(r.at(0, "beta")) }
        assertEquals("beta", r.copied())
        r.quickTap(r.at(0, "beta"))
        assertNull(r.controller.selection.selected)
    }

    @Test
    fun `a swipe keeps the selection`() {
        val r = reader()
        r.holdAndLift(r.at(0, "beta"))
        val (x, y) = r.at(2, "theta")
        r.send(MotionEvent.ACTION_DOWN, x to y)
        r.send(MotionEvent.ACTION_MOVE, x to y - 200f)
        r.send(MotionEvent.ACTION_UP, x to y - 200f)
        assertEquals("beta", r.copied())
    }

    @Test
    fun `a second finger ends the selection, in a drag too, and stops a hold`() {
        val r = reader()
        r.holdAndLift(r.at(0, "beta"))
        r.send(MotionEvent.ACTION_DOWN, r.at(1, "Delta"))
        r.secondFinger(r.at(1, "Delta"), r.at(2, "theta"))
        assertNull(r.controller.selection.selected)

        val dragged = reader()
        dragged.hold(dragged.at(0, "beta"))
        dragged.send(MotionEvent.ACTION_MOVE, dragged.at(1, "epsilon"))
        dragged.secondFinger(dragged.at(1, "epsilon"), dragged.at(2, "theta"))
        assertNull(dragged.controller.selection.selected)

        val held = reader()
        held.send(MotionEvent.ACTION_DOWN, held.at(1, "Delta"))
        held.secondFinger(held.at(1, "Delta"), held.at(2, "theta"))
        held.letPass(1000)
        assertNull("two fingers are a pinch", held.controller.selection.selected)
    }

    @Test
    fun `a pinch that begins ends the selection`() {
        val r = reader()
        r.holdAndLift(r.at(0, "beta"))
        beginPinchScaleGesture(r.list)
        assertNull(r.controller.selection.selected)
    }

    // --- mouse and keyboard ----------------------------------------------------------------------

    @Test
    fun `a mouse dragged over text selects from letter to letter, across blocks`() {
        val r = reader()
        val from = r.at(0, "beta")
        r.mouse(MotionEvent.ACTION_DOWN, from)
        r.mouse(MotionEvent.ACTION_MOVE, r.at(1, "epsilon"))
        r.mouse(MotionEvent.ACTION_UP, r.at(1, "epsilon"))
        assertEquals("ta gamma.\n\nDelta eps", r.copied().take(20))
        r.mouse(MotionEvent.ACTION_DOWN, from)
        r.mouse(MotionEvent.ACTION_UP, from)
        assertNull("a click ends it", r.controller.selection.selected)
        r.letPass(1000)
        r.send(MotionEvent.ACTION_DOWN, from)
        r.send(MotionEvent.ACTION_MOVE, r.at(1, "epsilon"))
        r.send(MotionEvent.ACTION_UP, r.at(1, "epsilon"))
        assertNull("a finger scrolls", r.controller.selection.selected)
        val withCode = reader("```\nx\n```\n\nAfter it.\n")
        withCode.mouse(MotionEvent.ACTION_DOWN, 100f to (withCode.view(0).top + withCode.view(0).bottom) / 2f)
        withCode.mouse(MotionEvent.ACTION_MOVE, withCode.at(1, "After"))
        assertNull("nor does it start inside code", withCode.controller.selection.selected)
        assertEquals(PointerIcon.getSystemIcon(activity, PointerIcon.TYPE_TEXT), r.text(0).pointerIcon)
    }

    @Test
    fun `two quick taps select the word, two slow ones and two places do not`() {
        val r = reader()
        fun taps(first: Pair<Float, Float>, second: Pair<Float, Float>, apart: Long): String {
            r.send(MotionEvent.ACTION_DOWN, first)
            r.send(MotionEvent.ACTION_UP, first)
            r.letPass(apart)
            r.send(MotionEvent.ACTION_DOWN, second)
            r.send(MotionEvent.ACTION_UP, second)
            r.letPass(1000)
            return r.copied().also { r.controller.end() }
        }
        val beta = r.at(0, "beta")
        assertEquals("beta", taps(beta, beta, apart = 50))
        assertEquals("", taps(beta, beta, apart = 600))
        assertEquals("", taps(beta, r.at(2, "iota").let { (x, y) -> x + 300f to y }, apart = 50))
    }

    @Test
    fun `Ctrl+A selects the note and Ctrl+C copies the selection and keeps it, with nothing focused`() {
        val r = reader()
        assertFalse("nothing to copy", r.key(KeyEvent.KEYCODE_C))
        assertFalse("a letter alone", r.key(KeyEvent.KEYCODE_A, ctrl = false))
        assertFalse("the key let go", r.key(KeyEvent.KEYCODE_A, action = KeyEvent.ACTION_UP))
        r.holdAndLift(r.at(0, "beta"))
        assertTrue(r.key(KeyEvent.KEYCODE_C))
        assertEquals("beta", clipboard())
        assertTrue(r.key(KeyEvent.KEYCODE_A))
        assertTrue(r.key(KeyEvent.KEYCODE_C))
        assertEquals("Alpha beta gamma.\n\nDelta epsilon zeta.\n\nEta theta iota.", clipboard())
        assertNotNull(r.controller.selection.selected)
    }

    /** What the window does with a key no view took. */
    private fun SelectionTestReader.key(code: Int, ctrl: Boolean = true, action: Int = KeyEvent.ACTION_DOWN): Boolean {
        val meta = if (ctrl) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
        val event = KeyEvent(0L, 0L, action, code, 0, meta)
        val taker: View? = ReflectionHelpers.callInstanceMethod(
            list,
            "dispatchUnhandledKeyEvent",
            ReflectionHelpers.ClassParameter.from(KeyEvent::class.java, event),
        )
        idle()
        return taker != null
    }

    // --- the entries of other apps -----------------------------------------------------------------

    private fun installEntry(app: String, title: String, exported: Boolean = true, permission: String? = null) {
        val screen = ActivityInfo().apply {
            packageName = app
            name = "$app.Screen"
            nonLocalizedLabel = title
            this.exported = exported
            this.permission = permission
            applicationInfo = ApplicationInfo().apply { packageName = app }
        }
        val packages = shadowOf(activity.packageManager)
        packages.addOrUpdateActivity(screen)
        packages.addIntentFilterForActivity(
            ComponentName(app, screen.name),
            IntentFilter(Intent.ACTION_PROCESS_TEXT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            },
        )
    }

    @Test
    fun `the entries of other apps come after our own, without those we may not open`() {
        installEntry("org.example.lookup", "Look up")
        installEntry("org.example.translate", "Translate")
        installEntry("org.example.inner", "Inner", exported = false)
        installEntry("org.example.locked", "Locked", permission = "org.example.SECRET")
        assertEquals(listOf("Look up", "Translate"), activity.otherAppEntries().map { it.title })
        val shown = mutableListOf<String>()
        val run = mutableListOf<CharSequence>()
        val view = object : View(activity) {
            override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? {
                val menu = PopupMenu(activity, this).menu
                callback.onCreateActionMode(StandaloneMode(this), menu)
                (0 until menu.size()).forEach { shown += menu.getItem(it).title.toString() }
                callback.onActionItemClicked(StandaloneMode(this), menu.getItem(menu.size() - 1))
                return null
            }
        }
        ReaderSelectionMenu(view, { Rect(0, 0, 9, 9) }, { run += it.name }, { run += it.title }).show()
        assertEquals(listOf("Copy", "Select all", "Share", "Look up", "Translate"), shown)
        assertEquals(listOf<CharSequence>("Translate"), run)
    }

    /** The menu asks nothing of its mode. */
    private class StandaloneMode(private val view: View) : ActionMode() {
        override fun setTitle(title: CharSequence?) = Unit
        override fun setTitle(resId: Int) = Unit
        override fun setSubtitle(subtitle: CharSequence?) = Unit
        override fun setSubtitle(resId: Int) = Unit
        override fun setCustomView(view: View?) = Unit
        override fun invalidate() = Unit
        override fun finish() = Unit
        override fun getMenu() = PopupMenu(view.context, view).menu
        override fun getTitle() = ""
        override fun getSubtitle() = ""
        override fun getCustomView() = view
        override fun getMenuInflater() = MenuInflater(view.context)
    }

    @Test
    fun `another app gets the selected text to read only, and nothing when it is too large`() {
        installEntry("org.example.translate", "Translate")
        val entry = activity.otherAppEntries().single()
        val r = reader()
        r.holdAndLift(r.at(0, "beta"))
        r.controller.run(entry)
        r.idle()
        val intent = r.opened.single()
        assertEquals(ComponentName("org.example.translate", "org.example.translate.Screen"), intent.component)
        assertEquals("beta", intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false))
        assertNull("as after Share", r.controller.selection.selected)

        val large = reader("x")
        large.show(large.prepared("a".repeat(100_001), RenderMode.PLAIN))
        large.settle()
        large.controller.selection.selectAll()
        large.controller.run(entry)
        large.idle()
        assertTrue(large.opened.isEmpty())
        assertEquals(activity.getString(R.string.render_code_too_large_to_copy), ShadowToast.getTextOfLatestToast())
    }

    // --- select all, copy, TalkBack -------------------------------------------------------------

    @Test
    fun `select all takes the blocks that were never on screen`() {
        val paragraphs = (1..300).map { "Paragraph number $it." }
        val r = reader(paragraphs.joinToString("\n\n"), heightPx = 1200)
        r.holdAndLift(r.at(0, "number"))
        r.controller.selection.selectAll()
        assertEquals(paragraphs.joinToString("\n\n"), r.copied())
    }

    @Test
    fun `the copy lands on the clipboard`() {
        val r = reader()
        r.controller.copy(r.controller.selection.everything())
        r.idle()
        assertEquals("Alpha beta gamma.\n\nDelta epsilon zeta.\n\nEta theta iota.", clipboard())
    }

    @Test
    fun `a copy still being built ends with its note, and goes on when the same text is built again`() {
        val r = reader()
        r.controller.copy(r.controller.selection.everything())
        r.show(r.prepared("Another note.\n"))
        r.idle()
        assertNull(clipboard())

        r.controller.copy(r.controller.selection.everything())
        r.show(r.prepared(r.model.content))
        r.idle()
        assertEquals("Another note.", clipboard())
    }

    @Test
    fun `a copy has the sections as they were when it was asked for`() {
        val r = reader("Before.\n\n<details>\n<summary>More</summary>\n\nInside.\n\n</details>\n")
        r.controller.copy(r.controller.selection.everything())
        r.details.toggle(1)
        r.idle()
        assertEquals("Before.\n\nMore", clipboard())
        r.controller.copy(r.controller.selection.everything())
        r.details.toggle(1)
        r.idle()
        assertEquals("Before.\n\nMore\n\nInside.", clipboard())
    }

    /** The share sheet drops a text that is too large without a word. */
    @Test
    fun `Share hands over up to 100,000 characters, and says so when there are more`() {
        for (length in listOf(100_000, 100_001)) {
            val r = reader("x")
            r.show(r.prepared("a".repeat(length), RenderMode.PLAIN))
            r.settle()
            r.controller.selection.selectAll()
            r.controller.run(SelectionCommand.SHARE)
            r.idle()
            val fits = length == 100_000
            assertEquals(if (fits) listOf(length) else emptyList(), r.shared.map { it.length })
            val said = ShadowToast.getTextOfLatestToast()
            assertEquals(if (fits) null else activity.getString(R.string.render_code_too_large_to_copy), said)
        }
    }

    @Test
    fun `TalkBack can copy one paragraph and the whole note`() {
        val r = reader("One here.\n\n- a\n- b\n\nTwo[^n].\n\n[^n]: Note.\n")
        r.act(1, R.string.selection_copy_paragraph)
        assertEquals("- a\n- b", clipboard())
        r.act(3, R.string.selection_copy_paragraph)
        assertEquals("a footnote's own text view has them too", "[1] Note.", clipboard())
        r.act(0, R.string.selection_copy_note)
        assertEquals("One here.\n\n- a\n- b\n\nTwo[1].\n\n[1] Note.", clipboard())
    }

    /** What TalkBack does when its user picks the action [label] on [block]. */
    private fun SelectionTestReader.act(block: Int, label: Int) {
        val name = activity.getString(label)
        val action = text(block).createAccessibilityNodeInfo().actionList.firstOrNull { it.label == name }
        assertNotNull("block $block has no '$name'", action)
        assertTrue(text(block).performAccessibilityAction(action!!.id, null))
        idle()
    }

    /** A plain text is cut only every 200 lines or more, so that is what TalkBack reads, and copies, as one. */
    @Test
    fun `TalkBack has the same two actions in a plain text file`() {
        val r = reader("x", heightPx = 60_000)
        val list = (1..250).joinToString("\n") { "line $it" }
        val noBlankLine = (1..450).joinToString("\n") { "row $it" }
        r.show(r.prepared("$list\n\n$noBlankLine", RenderMode.PLAIN))
        r.settle()
        assertEquals("control: a piece, and one the reader cut in two", 3, r.model.blocks.size)
        r.act(0, R.string.selection_copy_paragraph)
        assertEquals(list, clipboard()?.trimEnd())
        for (piece in 1..2) {
            r.act(piece, R.string.selection_copy_paragraph)
            assertEquals("asked on piece $piece", noBlankLine, clipboard())
        }
        r.act(1, R.string.selection_copy_note)
        assertEquals("$list\n\n$noBlankLine", clipboard())
        assertEquals(PointerIcon.getSystemIcon(activity, PointerIcon.TYPE_TEXT), r.text(0).pointerIcon)
    }

    @Test
    fun `TalkBack copies a very long paragraph whole, from any of its pieces`() {
        val long = (1..3000).joinToString(" ") { "word$it" }
        val r = reader("Before.\n\n$long\n\nAfter.\n", heightPx = 40_000)
        assertTrue("control: the reader cut it", r.model.blocks.size > 4)
        val name = activity.getString(R.string.selection_copy_paragraph)
        for (piece in listOf(1, 2, r.model.blocks.size - 2)) {
            val action = r.text(piece).createAccessibilityNodeInfo().actionList.first { it.label == name }
            assertTrue(r.text(piece).performAccessibilityAction(action.id, null))
            r.idle()
            assertEquals("asked on piece $piece", long, clipboard())
        }
    }

    /** API 30, where a focused text with a movement method says it can be clicked (see BlockSelectionTest). */
    @Test
    @Config(sdk = [30])
    fun `TalkBack is not told that a paragraph or a note can be activated or held`() {
        val r = reader("Two[^n].\n\n[^n]: Note.\n")
        for (block in 0..1) {
            r.text(block).requestFocus()
            val info = r.text(block).createAccessibilityNodeInfo()
            val actions = info.actionList.map { it.id }
            assertFalse("block $block, click", AccessibilityNodeInfo.ACTION_CLICK in actions || info.isClickable)
            assertFalse("block $block, hold", AccessibilityNodeInfo.ACTION_LONG_CLICK in actions)
        }
    }

    @Test
    fun `a plain text file is held and dragged like any other`() {
        val r = reader("x")
        r.show(r.prepared("one two\nthree four\n", RenderMode.PLAIN))
        r.settle()
        r.hold(r.at(0, "two"))
        assertEquals("two", r.copied())
        r.send(MotionEvent.ACTION_MOVE, r.at(0, "three"))
        assertEquals("two\nthree", r.copied())
    }

    @Test
    fun `right-to-left text is held and dragged by its own words`() {
        val r = reader("\u05e9\u05dc\u05d5\u05dd \u05d0\u05d1 \u05e2\u05d5\u05dc\u05dd\n\nabc def\n")
        r.hold(r.at(0, "\u05d0\u05d1"))
        assertEquals("\u05d0\u05d1", r.copied())
        r.send(MotionEvent.ACTION_MOVE, r.at(1, "abc"))
        assertEquals("\u05d0\u05d1 \u05e2\u05d5\u05dc\u05dd\n\nabc", r.copied())
        assertNotNull(r.controller.layer.endPoint(isStart = true))
        assertTrue(r.controller.layer.endPoint(isStart = true)!!.rightToLeft)
    }

    @Test
    fun `the end of a right-to-left line above a left-to-right one is on its own left side`() {
        val r = reader("x")
        r.show(r.prepared("\u05e9\u05dc\u05d5\u05dd\nabc", RenderMode.PLAIN))
        r.settle()
        r.controller.selection.select(SelectedText(TextPlace(0, 0), TextPlace(0, 5)))
        val end = r.controller.layer.endPoint(isStart = false)!!
        assertTrue(end.rightToLeft)
        assertTrue("left of its start", end.x < r.controller.layer.endPoint(isStart = true)!!.x)
    }

    private fun SelectionTestReader.markerIn(block: Int): Pair<Float, Float> {
        val spanned = text(block).text as Spanned
        val marker = spanned.getSpans(0, spanned.length, FootnoteJumpSpan::class.java).first()
        check(spanned.getSpans(0, spanned.length, URLSpan::class.java).size == 1)
        val start = spanned.getSpanStart(marker)
        val layout = text(block).layout
        val x = (layout.getPrimaryHorizontal(start) + layout.getPrimaryHorizontal(spanned.getSpanEnd(marker))) / 2
        val y = (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
        return text(block).totalPaddingLeft + x to view(block).top + text(block).totalPaddingTop + y
    }
}
