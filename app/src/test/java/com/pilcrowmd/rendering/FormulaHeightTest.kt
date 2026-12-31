// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.Spanned
import android.util.TypedValue
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import com.pilcrowmd.ui.theme.PilcrowTypography
import com.pilcrowmd.ui.theme.PreviewLineHeightMultiplier
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import io.noties.markwon.image.AsyncDrawable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import kotlin.concurrent.thread

/**
 * S8-A201: a formula seen or measured before has its final height from the first layout.
 *
 * A formula is drawn off the main thread and its result comes back in a post, so between a bind and [idle] it
 * is certainly not there: each height read before [idle] is the room kept for it ([bind] checks that).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FormulaHeightTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val screen = FrameLayout(activity).also { activity.setContentView(it) }
    private lateinit var renderer: MarkwonRenderer

    @Before
    fun setup() {
        // Robolectric never runs jlatexmath's init provider (see MarkdownScreenshotTest).
        ru.noties.jlatexmath.JLatexMathAndroid.init(activity)
        renderer = warmedMarkwonRenderer(activity)
    }

    @Test
    fun `a formula seen before has its height from the first layout, wherever it is`() {
        for (note in listOf(MATRIX, CASES, INLINE, WIDE, WIDE_INLINE, "- one\n- $INLINE", "> $INLINE")) {
            renderer = warmedMarkwonRenderer(activity) // one that has seen nothing
            val first = bind(note)
            val source = first.height
            val drawn = load(first).height
            assertNotEquals("precondition: the source of $note is not as tall by chance", source, drawn)

            assertEquals(note, drawn, bind(note).height)
        }
    }

    @Test
    fun `a view used again has the height at once, before it is measured`() {
        val drawn = load(bind(WIDE)).height
        val used = load(bind("Some words."))
        markwon().setMarkdown(used, WIDE)

        assertEquals(drawn, used.layout.height)
    }

    @Test
    fun `the room stays the same size when the formula lands in it`() {
        load(bind(MATRIX))
        val again = bind(MATRIX)
        val held = again.height

        assertEquals(held, load(again).height)
        assertTrue(again.formula().hasResult())
    }

    @Test
    fun `the height holds after a change of theme`() {
        val drawn = load(bind(MATRIX, DarkColorScheme)).height

        assertEquals(drawn, bind(MATRIX, LightColorScheme).height)
    }

    @Test
    fun `the height follows the text size, both ways`() {
        for (note in listOf(MATRIX, CASES, INLINE)) {
            val small = load(bind(note)).height
            val large = bind(note, scale = LARGE)
            val held = large.height

            assertEquals(note, load(large).height, held)
            assertTrue("precondition: $held is well above $small", held > small * 1.3)
            // Known now from the large one.
            assertEquals(note, small, bind(note).height)
        }
    }

    @Test
    fun `the height follows the width of the text`() {
        load(bind(WIDE))
        val held = bind(WIDE, width = NARROW)
        val heldHeight = held.height

        assertEquals(load(held).height, heldHeight)
        assertNotEquals("precondition: the width matters", load(bind(WIDE)).height, heldHeight)
    }

    @Test
    fun `a formula measured ahead has its height the first time it is seen`() {
        val notes = listOf(
            "$$\n\\begin{pmatrix} 7 & 8 \\\\ 9 & 0 \\\\ 1 & 2 \\end{pmatrix}\n$$",
            "$$\n\\frac{7}{8} \\tag{3}\n$$", // rewritten before it is drawn
            "Words \$\\frac{\\frac{7}{8}}{9}\$ words.",
        )
        measure(notes.joinToString("\n\n"))

        for (note in notes) {
            val held = bind(note)
            val heldHeight = held.height
            assertEquals(note, load(held).height, heldHeight)
            assertTrue("precondition: taller than a line of text", heldHeight > bind("Some words.").height * 1.3)
        }
    }

    @Test
    fun `a note's formulas are found once each, wherever they are`() {
        val note = "\$a_1\$ and \$\$b_1\$\$\n\n$$\nc_1\n$$\n\n- one\n- \\(d_1\\)\n\n" +
            "> **\$e_1\$** \$a_1\$\n\n\\[f_1\\]\n\n`\$no_1\$`\n"

        assertEquals(listOf("a_1", "b_1", "c_1", "d_1", "e_1", "f_1"), formulasOf(note).map { it.trim() })
    }

    @Test
    fun `a note that defines commands is not measured, so they are not defined early`() {
        measure("$$\n\\frac{31}{32}\n$$\n\n\$\\newcommand{\\early}{x}\\early\$")

        // `\early` is not known yet: a formula with it still shows its source.
        assertTrue(render("$\\early$").getSpans(0, 1, MathSourceSpan::class.java).isNotEmpty())
        val source = bind("$$\n\\frac{31}{32}\n$$")
        assertNotEquals("nothing else of it either", source.height, load(source).height)
    }

    @Test
    fun `a broken formula is measured without harm and shows its source`() {
        measure("\$\\nosuchcommand{1}\$\n\n$$\n\\frac{41}{42}\n$$")

        assertTrue(render("$\\nosuchcommand{1}$").getSpans(0, 1, MathSourceSpan::class.java).isNotEmpty())
        val next = bind("$$\n\\frac{41}{42}\n$$")
        val held = next.height
        assertEquals("the next one is measured", load(next).height, held)
    }

    @Test
    fun `a formula taken off screen before it was drawn is drawn when it is back`() {
        val view = PictureTextView(activity, null)
        screen.addView(view)
        markwon().setMarkdown(view, MATRIX)
        screen.removeView(view) // Markwon stops the work
        settle()
        assertFalse("stopped", view.formula().hasResult())

        screen.addView(view)

        assertTrue(load(view).formula().hasResult())
    }

    @Test
    fun `a formula that no longer builds shows its source, not an empty place`() {
        load(bind("$\\newcommand{\\later}{\\frac{1}{2}}\\later$"))
        load(bind("$\\later$"))
        assertTrue("precondition: held", bind("$\\later$").height > bind("Some words.").height)
        render("$\\renewcommand{\\later}{\\nosuchcommand}x$")

        bind("$\\later$")
        settle()

        val again = bind("$\\later$")
        assertTrue("something is drawn", pixelsOf(again).any { it != 0 })
    }

    @Test
    fun `the PDF's formulas keep no place and are not sized before they are drawn`() {
        load(bind(WIDE))
        val view = PictureTextView(activity, null)
        renderer.printMarkwon.setMarkdown(view, WIDE)
        layOut(view.also { screen.addView(it) }, WIDTH)

        val span = (view.text as Spanned).getSpans(0, 1, JLatexAsyncDrawableSpan::class.java).single()
        assertEquals(0, span.drawable.lastKnownCanvasWidth)
    }

    @Test
    fun `a formula in another view keeps no place, since nothing would draw it when it comes back`() {
        load(bind(MATRIX))
        val cell = TextView(activity)
        markwon().setMarkdown(cell, MATRIX)
        layOut(cell.also { screen.addView(it) }, WIDTH)

        assertTrue("its source is drawn", pixelsOf(cell).any { it != 0 })
    }

    @Test
    fun `one formula at a time goes through the library`() {
        val note = "$\\frac{51}{52}$"
        val held = bind("$\\frac{53}{54}$") // its drawing waits on the pool
        lateinit var others: List<Thread>
        MathLibraryLock.use {
            val measuring = thread { measure("$\\frac{55}{56}$") }
            val parsing = thread { render(note) }
            others = listOf(measuring, parsing)
            val drawn = bind("$\\frac{57}{58}$")
            settle()
            assertFalse("drawn meanwhile", drawn.formula().hasResult())
            assertTrue("measured or parsed meanwhile", others.all { it.isAlive })
        }
        others.forEach { it.join(TIMEOUT_MS) }
        assertTrue(others.none { it.isAlive })
        load(held)
    }

    @Test
    fun `only the room is drawn, not the source over the words beside it`() {
        for (note in listOf(MATRIX, "$\\frac{\\frac{a}{b}}{c_1}$")) {
            load(bind(note))

            assertTrue(note, pixelsOf(bind(note)).all { it == 0 })
        }
    }

    private fun pixelsOf(view: TextView): IntArray {
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        return IntArray(picture.width * picture.height).also {
            picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height)
        }
    }

    private fun markwon(scheme: PilcrowColorScheme = DarkColorScheme, scale: Float = 1f) =
        renderer.markwonFor(scheme, scale)

    private fun render(note: String) = markwon().run { render(parse(note)) }

    /** A fresh view as the reader's prose view, laid out, with the formula certainly not there yet. */
    private fun bind(
        note: String,
        scheme: PilcrowColorScheme = DarkColorScheme,
        scale: Float = 1f,
        width: Int = WIDTH,
    ): TextView = PictureTextView(activity, null).also {
        it.setTextSize(TypedValue.COMPLEX_UNIT_SP, PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * scale)
        it.setLineSpacing(0f, PreviewLineHeightMultiplier)
        markwon(scheme, scale).setMarkdown(it, note)
        screen.addView(it, width, FrameLayout.LayoutParams.WRAP_CONTENT)
        layOut(it, width)
        (it.text as Spanned).formulas().forEach { formula -> assertFalse("not there yet", formula.hasResult()) }
    }

    private fun layOut(view: TextView, width: Int) {
        view.layoutParams.width = width // so a layout pass of the screen keeps it
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun load(view: TextView): TextView {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while ((view.text as? Spanned)?.formulas().orEmpty().any { !it.hasResult() }) {
            check(System.currentTimeMillis() < deadline) { "not drawn within $TIMEOUT_MS ms" }
            idle()
            Thread.sleep(POLL_MS)
        }
        idle() // Markwon sets the text again in a post
        layOut(view, view.width.takeIf { it > 0 } ?: WIDTH)
        return view
    }

    /** As the reader does when [note] opens. */
    private fun measure(note: String) {
        runBlocking { renderer.measureFormulas(formulasOf(note), 1f) }
    }

    private fun formulasOf(note: String): List<String> {
        val useCase = PrepareReaderModelUseCase(renderer::parseForReader, ParseMarkdownHeadingsUseCase())
        return (useCase.prepare(note, RenderMode.MARKDOWN) as ReaderModel.Markdown).formulas
    }

    /** Lets work that was not stopped come through, for a test that says it was. */
    private fun settle() = repeat(SETTLE_POLLS) {
        idle()
        Thread.sleep(POLL_MS)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun TextView.formula(): AsyncDrawable = (text as Spanned).formulas().single()

    private companion object {
        const val MATRIX = "$$\n\\begin{pmatrix} 1 & 2 & 3 \\\\ 4 & 5 & 6 \\\\ 7 & 8 & 9 \\end{pmatrix}\n$$"
        const val CASES = "$$\nf(x) = \\begin{cases} x & x > 0 \\\\ -x & x \\le 0 \\end{cases}\n$$"
        const val INLINE = "Sum \$\\frac{\\frac{1}{2}}{\\frac{3}{4}}\$ so."
        const val WIDE =
            "$$\n\\frac{a+b+c+d+e+f+g+h+i+j+k+l+m+n+o+p+q}{\\frac{1}{\\frac{2}{\\frac{3}{4}}}}\n$$"
        const val WIDE_INLINE =
            "Words \$\\frac{a+b+c+d+e+f+g+h+i+j+k+l+m+n+o+p+q}{\\frac{1}{\\frac{2}{\\frac{3}{4}}}}\$ words."
        const val WIDTH = 300
        const val NARROW = 160
        const val LARGE = 1.6f
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
        const val SETTLE_POLLS = 30
    }
}
