// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.Spanned
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.PlainReason
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.PrepareReaderModelUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.rendering.DetailsState
import com.pilcrowmd.rendering.ParagraphSeamState
import com.pilcrowmd.rendering.RecyclerAdapterEntries
import com.pilcrowmd.rendering.SearchHighlight
import com.pilcrowmd.rendering.warmedMarkwonRenderer
import com.pilcrowmd.ui.theme.DarkColorScheme
import com.pilcrowmd.ui.theme.LightColorScheme
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import io.noties.markwon.Markwon
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import io.noties.markwon.recycler.MarkwonAdapter
import org.robolectric.Shadows.shadowOf
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Drives one Markdown input through everything the reader does with it, on the test thread, so a
 * throw anywhere surfaces here instead of being lost on a background thread:
 *
 *  - the reader's model, built as the ViewModel builds it ([PrepareReaderModelUseCase] over the
 *    production parse, `MarkwonRenderer.parseForReader`, M-172), then handed to the adapter as
 *    `Preview.kt` hands it: `<details>` sections, paragraph seams, `setParsedMarkdown` of the
 *    model's blocks, `notifyDataSetChanged`;
 *  - every item bound by a RecyclerView through the production adapter
 *    ([RecyclerAdapterEntries.buildMarkdownAdapter], with its `<details>` wrapper and a live search
 *    highlight), then measured, laid out and drawn. The adapter is set on a RecyclerView that lays
 *    out every item, so each holder has its real adapter position — which the `<details>` hiding
 *    and the focused search match read — and the RecyclerView recycles holders across inputs, so a
 *    reused holder's stale state is exercised too;
 *  - every formula span resolved the way the math plugin's loader does it (`JLatexMathDrawable`
 *    built from the span's source) and then DRAWN. A build failure is not a crash — the loader
 *    catches it and the raw source stays on screen — but the draw runs on the UI thread in the app,
 *    so a draw failure is one;
 *  - the TOC (built with the model) and search ([SearchMarkdownUseCase]) over the model's blocks, or
 *    over the plain-text chunks for a plain model, as the view model routes it.
 *
 * Returns the text of every item the list shows, in adapter order, for the surrounding-content check;
 * a view that is not VISIBLE (a block inside a closed `<details>`) contributes nothing.
 */
class ReaderFuzzHarness(
    private val activity: Activity,
    private val formulaTimeoutMs: Long = DEFAULT_FORMULA_TIMEOUT_MS,
) {

    private class Reader(
        val markwon: Markwon,
        colorScheme: PilcrowColorScheme,
        fontScale: Float,
        wrap: Boolean,
        activity: Activity,
    ) {
        val details = DetailsState()
        val seams = ParagraphSeamState()
        val highlight = SearchHighlight(otherColor = 0x55FFFF00, focusedColor = 0x88FF8800.toInt())
        val adapter: MarkwonAdapter = RecyclerAdapterEntries.buildMarkdownAdapter(
            context = activity,
            markwon = markwon,
            fontScale = fontScale,
            colorScheme = colorScheme,
            wrapCodeLines = wrap,
            searchHighlight = highlight,
            details = details,
            seams = seams,
        )
        val list = RecyclerView(activity).also {
            it.layoutManager = LinearLayoutManager(activity)
            // No animations: a view animating out would stay a child after its item is gone.
            it.itemAnimator = null
            it.adapter = adapter
        }
    }

    /** The two ends of the settings space: Dark at 100%, and Light at 160% with wrapped code. */
    private val readers: List<Reader>

    private val canvas = Canvas(Bitmap.createBitmap(CANVAS_WIDTH, CANVAS_HEIGHT, Bitmap.Config.ARGB_8888))
    private val headings = ParseMarkdownHeadingsUseCase()
    private val search = SearchMarkdownUseCase(headings)
    private val renderer = warmedMarkwonRenderer(activity)
    private val prepare = PrepareReaderModelUseCase(
        parse = renderer::parseForReader,
        headings = headings,
        inlineText = renderer::readerInlineText,
    )

    init {
        // Robolectric does not run the library's self-initialising ContentProvider.
        JLatexMathAndroid.init(activity)
        readers = listOf(
            // The instances the reader itself draws with (Preview.kt: `renderer.markwonFor`), so pictures,
            // emoji and the reader's words are in the fuzzed path too.
            Reader(renderer.markwonFor(DarkColorScheme, 1f), DarkColorScheme, 1f, false, activity),
            Reader(
                renderer.markwonFor(LightColorScheme, 1.6f),
                LightColorScheme,
                1.6f,
                true,
                activity,
            ),
        )
    }

    /** How a case is shown: which reader settings, and Markdown or plain-text mode. */
    class Mode(val reader: Int, val plain: Boolean)

    /**
     * Why the last [render] showed its input as plain text, or null if it rendered as Markdown. The
     * model's own catch turns a parser throw into [PlainReason.UNRENDERABLE], so a throw there no
     * longer reaches the test thread; this is how the campaign still sees it.
     */
    var lastPlainReason: PlainReason? = null
        private set

    fun render(markdown: String, query: String, mode: Mode): String {
        val reader = readers[mode.reader]
        reader.highlight.query = query
        reader.highlight.focusedPosition = 0
        val model = prepare.prepare(markdown, if (mode.plain) RenderMode.PLAIN else RenderMode.MARKDOWN)
        val prepared = model as? ReaderModel.Markdown
        lastPlainReason = (model as? ReaderModel.Plain)?.reason
        reader.details.load(markdown, prepared?.details.orEmpty())
        reader.seams.seams = prepared?.seams ?: ParagraphSeams.NONE
        reader.adapter.setParsedMarkdown(reader.markwon, model.blocks)
        reader.adapter.notifyDataSetChanged()

        // An unbounded height makes the list lay out (and so bind) every item, in adapter order.
        val list = reader.list
        list.measure(
            View.MeasureSpec.makeMeasureSpec(CANVAS_WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        list.layout(0, 0, list.measuredWidth, list.measuredHeight)
        val painted = StringBuilder()
        for (position in 0 until reader.adapter.itemCount) {
            val holder = list.findViewHolderForAdapterPosition(position)
            if (holder == null) {
                // The list skips a block inside a closed section; nothing of it is shown.
                check(reader.details.isHidden(position)) {
                    "item $position of ${reader.adapter.itemCount} is shown but was not laid out"
                }
                continue
            }
            val view = holder.itemView
            view.draw(canvas)
            collect(view, painted)
            resolveMath(view)
        }
        shadowOf(Looper.getMainLooper()).idle()

        when (model) {
            is ReaderModel.Plain -> search.findPlainSearchMatches(model.content, model.chunkLiterals, query)
            is ReaderModel.Markdown -> search.findSearchMatches(model.content, model.blocks, query)
        }
        return painted.toString()
    }

    private fun collect(view: View, out: StringBuilder) {
        if (view.visibility != View.VISIBLE) return
        when (view) {
            is TextView -> out.append(view.text).append('\n')
            is ViewGroup -> for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
        }
    }

    private fun resolveMath(view: View) {
        when (view) {
            is ViewGroup -> for (i in 0 until view.childCount) resolveMath(view.getChildAt(i))
            is TextView -> {
                val spanned = view.text as? Spanned ?: return
                spanned.getSpans(0, spanned.length, JLatexAsyncDrawableSpan::class.java)
                    .take(MAX_FORMULAS_PER_VIEW)
                    .forEach { drawFormula(it.drawable.destination) }
            }
        }
    }

    private fun drawFormula(latex: String) {
        // The build runs off the test thread, as the plugin's loader runs it off the UI thread, so a
        // formula that never finishes is reported as a hang instead of wedging the whole run. A
        // build that throws is not a finding: the loader catches it and keeps the raw source.
        val build = mathThread.submit<JLatexMathDrawable?> {
            runCatching { JLatexMathDrawable.builder(latex).textSize(MATH_TEXT_SIZE).build() }.getOrNull()
        }
        val drawable = try {
            build.get(formulaTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // The stuck thread cannot be stopped; abandon it and give later formulas a fresh one.
            mathThread.shutdownNow()
            mathThread = newMathThread()
            throw FormulaHang("formula build did not finish in ${formulaTimeoutMs}ms: $latex")
        } ?: return
        drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
        drawable.draw(canvas) // runs on the UI thread in the app: a throw here IS a crash
    }

    /** A formula whose build never returned: in the app, a math-loader thread spinning for ever. */
    class FormulaHang(message: String) : RuntimeException(message)

    private var mathThread = newMathThread()

    private fun newMathThread(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "fuzz-math").apply { isDaemon = true }
    }

    private companion object {
        const val CANVAS_WIDTH = 1080
        const val CANVAS_HEIGHT = 2400
        const val MATH_TEXT_SIZE = 44f
        const val MAX_FORMULAS_PER_VIEW = 16
        const val DEFAULT_FORMULA_TIMEOUT_MS = 2_000L
    }
}
