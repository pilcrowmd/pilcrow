// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ReaderModel
import com.pilcrowmd.domain.markdown.ReaderWords
import com.pilcrowmd.rendering.DetailsState
import com.pilcrowmd.rendering.PlainTextChunk
import com.pilcrowmd.rendering.copyPlainText
import com.pilcrowmd.rendering.findRecyclerViewAncestor
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import io.noties.markwon.Markwon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/**
 * M-163: selecting text across the blocks of the reader's [list]. Puts the parts together and on the list: what
 * is selected ([ReaderSelection]), how it is drawn ([ReaderSelectionLayer]), the fingers
 * ([ReaderSelectionTouch]), the menu ([ReaderSelectionMenu]) and the text of a copy ([ReaderCopyText]).
 */
// The reader's own state and callbacks; it is built in one place. One short function per thing asked of it.
@Suppress("LongParameterList", "TooManyFunctions")
internal class ReaderSelectionController(
    private val list: RecyclerView,
    private val details: DetailsState,
    private val words: ReaderWords,
    private val scope: CoroutineScope,
    /** The Markwon the blocks on screen are drawn with now. */
    private val markwon: () -> Markwon,
    /** Opens another app's screen; one that is gone or refuses is no crash. */
    private val open: (Intent) -> Unit,
    /** A selection has started or ended. */
    private val onActive: (Boolean) -> Unit = {},
    /** The page scrolled by itself under a drag. */
    onScrolledByEdge: () -> Unit = {},
) {
    val selection = ReaderSelection()
    val layer = ReaderSelectionLayer(list, selection)
    private val menu = ReaderSelectionMenu(list, layer::boundsOnScreen, ::run, ::run)
    private val touch = ReaderSelectionTouch(list, selection, layer, ::refreshMenu, onScrolledByEdge)
    private var model: ReaderModel? = null
    private var copying: Job? = null

    init {
        selection.onChanged = {
            list.invalidate()
            refreshMenu()
            onActive(selection.selected != null)
        }
        list.addItemDecoration(layer)
        list.addOnItemTouchListener(touch)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = refreshMenu()

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) = refreshMenu()
        })
        // S8-A214: the file panel beside the list was hidden or shown, so the words are elsewhere on the screen.
        // After the layout, not in it: only then has everything around the list its new place too.
        list.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (selection.selected != null && right - left != oldRight - oldLeft) list.post(::refreshMenu)
        }
        // Unhandled keys, so the list needs no focus, and a text field that has it keeps its own Ctrl+A.
        ViewCompat.addOnUnhandledKeyEventListener(list) { _, event -> key(event) }
        list.setTag(R.id.reader_selection, this)
    }

    /**
     * The reader shows [model] in the colours of [scheme]. A new text ends the selection, and a copy of the
     * old one that is still being built; the same text built again (its bare links arrived) does not.
     */
    fun show(model: ReaderModel?, scheme: PilcrowColorScheme) {
        layer.scheme = scheme
        val previous = this.model
        if (model === previous) return
        this.model = model
        val sameText = previous is ReaderModel.Markdown &&
            model is ReaderModel.Markdown &&
            previous.content === model.content &&
            previous.blocks.size == model.blocks.size
        val blocks = model?.blocks.orEmpty()
        if (sameText) {
            selection.sameTextRebuilt(blocks)
        } else {
            touch.stop()
            copying?.cancel()
            selection.replaceBlocks(blocks)
        }
    }

    /** Ends the selection and any drag: for a pinch, Back, or a reader that goes away. */
    fun end() {
        touch.stop()
        selection.clear()
    }

    private fun refreshMenu() {
        if (selection.selected == null) return menu.hide()
        val rests = !touch.isDragging && list.scrollState == RecyclerView.SCROLL_STATE_IDLE
        if (rests) menu.show() else menu.hide()
    }

    /** What an entry of the menu does. */
    fun run(command: SelectionCommand) {
        val selected = selection.selected ?: return
        when (command) {
            SelectionCommand.SELECT_ALL -> return selection.selectAll()
            SelectionCommand.COPY -> copy(selected)
            SelectionCommand.SHARE -> handOver(selected, ::shareIntent)
        }
        end()
    }

    /** Gives the selection to the app of [entry]. */
    fun run(entry: OtherAppEntry) {
        handOver(selection.selected ?: return, entry::intent)
        end()
    }

    private fun handOver(selected: SelectedText, intent: (String) -> Intent) = withText(selected) { text ->
        if (text.length > MAX_SHARED_CHARS) say(R.string.render_code_too_large_to_copy) else open(intent(text))
    }

    /** Ctrl+A selects the whole note, Ctrl+C copies the selection, which stays. True when [event] did one of them. */
    fun key(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || !event.hasModifiers(KeyEvent.META_CTRL_ON)) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_A -> selection.selectAll()
            KeyEvent.KEYCODE_C -> selection.selected?.let(::copy)
            else -> return false
        }
        return selection.selected != null
    }

    /** All of [block], with the pieces the reader cut it into: to the user they are one paragraph. */
    fun paragraph(block: Int): SelectedText {
        val blocks = selection.blocks
        val seams = (model as? ReaderModel.Markdown)?.seams ?: ParagraphSeams.NONE
        fun continues(piece: Int) = blocks.getOrNull(piece)?.let {
            (it as? PlainTextChunk)?.continuesPrevious ?: seams.continuesPrevious(it)
        } == true
        var first = block
        while (continues(first)) first--
        var last = block
        while (continues(last + 1)) last++
        return SelectedText(TextPlace(first, 0), TextPlace(last, BLOCK_END))
    }

    /** Copies [selected], and says so where Android itself does not (before Android 13). */
    fun copy(selected: SelectedText) = withText(selected) { text ->
        val clipboard = list.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (!clipboard.copyPlainText("text", text)) {
            say(R.string.render_code_too_large_to_copy)
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            say(R.string.render_code_copied)
        }
    }

    /**
     * Builds the text of [selected] and gives it to [use]. On the main thread, because rendering a block is not
     * safe beside the reader's own renders, but in short turns, so a very long note never freezes the page.
     */
    private fun withText(selected: SelectedText, use: (String) -> Unit) {
        val model = model ?: return
        val pictureWord = list.context.getString(R.string.render_image_label_no_alt)
        val source = ReaderCopyText(markwon(), model, details.snapshot(), words, pictureWord)
        copying?.cancel()
        // Dispatchers.Main, not the composition's own dispatcher: that one runs a yield in the same turn.
        copying = scope.launch(Dispatchers.Main) {
            var turnStarted = SystemClock.uptimeMillis()
            val text = source.of(selected) {
                if (SystemClock.uptimeMillis() - turnStarted > TURN_MS) {
                    yield()
                    turnStarted = SystemClock.uptimeMillis()
                }
            }
            if (text.isNotEmpty()) use(text)
        }
    }

    private fun say(@StringRes message: Int) =
        Toast.makeText(list.context, list.context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val TURN_MS = 8L

        /**
         * The system's share sheet gets the text three times over in one message of at most 1 MB, and one that is
         * too large is dropped without a word (measured: 300,000 characters on Android 16). An entry of another
         * app gets it once: 200,000 arrived, 400,000 opened nothing, 820,000 crashed us (Android 14).
         */
        const val MAX_SHARED_CHARS = 100_000
    }
}

/**
 * TalkBack cannot hold and drag, so a block of text offers it two actions: copy this paragraph, copy the whole
 * note. They stand in for the selection menu TalkBack has on Android's own selectable text.
 */
internal fun TextView.offerCopyToScreenReaders() {
    ViewCompat.addAccessibilityAction(this, context.getString(R.string.selection_copy_paragraph)) { view, _ ->
        view.copyFromReader { block -> paragraph(block) }
    }
    ViewCompat.addAccessibilityAction(this, context.getString(R.string.selection_copy_note)) { view, _ ->
        view.copyFromReader { selection.everything() }
    }
}

private fun View.copyFromReader(what: ReaderSelectionController.(block: Int) -> SelectedText): Boolean {
    val list = findRecyclerViewAncestor()
    val controller = list?.getTag(R.id.reader_selection) as? ReaderSelectionController
    val block = list?.findContainingViewHolder(this)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
    if (controller == null || block == RecyclerView.NO_POSITION) return false
    controller.copy(controller.what(block))
    return true
}
