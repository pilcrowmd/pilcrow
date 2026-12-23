// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.accessibility

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pilcrowmd.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * S8-A179 item 1, on a device: what an accessibility service does to the editor, from outside the
 * app's view tree. `UiAutomation` is the same channel Voice Access and TalkBack use: it reads the
 * editor's node, sets its whole text back with one word changed, and reads it again: the text must
 * differ from the file's in that word only. The note has one paragraph far longer than the editor
 * shows on one line, which is where the service used to be handed (and to write back) line breaks
 * the file does not have. The bytes a save then writes are compared in the unit tests
 * (`MarkdownViewModelAccessibilitySetTextSaveTest`).
 *
 * Run by hand on the emulator: `./gradlew connectedDebugAndroidTest
 * -Pandroid.testInstrumentationRunnerArguments.class=com.pilcrowmd.accessibility.EditorSetTextOnDeviceTest`.
 */
@RunWith(AndroidJUnit4::class)
class EditorSetTextOnDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    private fun <T : Any> await(what: String, find: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            find()?.let { return it }
            SystemClock.sleep(POLL_MS)
        }
        return checkNotNull(find()) { "not found in ${WAIT_MS / 1_000} s: $what" }
    }

    private fun nodes(from: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (from == null) return@sequence
        yield(from)
        for (i in 0 until from.childCount) yieldAll(nodes(from.getChild(i)))
    }

    private fun appNodes(): Sequence<AccessibilityNodeInfo> =
        nodes(automation.rootInActiveWindow?.takeIf { it.packageName == context.packageName })

    private fun editorNode(): AccessibilityNodeInfo? =
        appNodes().firstOrNull { AccessibilityAction.ACTION_SET_TEXT in it.actionList }

    private fun find(label: String): AccessibilityNodeInfo? =
        appNodes().firstOrNull { it.contentDescription?.toString() == label || it.text?.toString() == label }

    private fun tap(label: String) {
        val control = await("the \"$label\" control") { find(label) }
        val clickable = generateSequence(control) { it.parent }.first { it.isClickable }
        assertTrue("\"$label\" must take the tap", clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun serviceSets(text: String) {
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val editor = await("the editor's node") { editorNode() }
        assertTrue("set-text is taken", editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
    }

    /** What the service reads once the editor shows [expected]; the last text read when it never does. */
    private fun readBack(expected: String): String? {
        var shown: String? = null
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        while (shown != expected && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(POLL_MS)
            // refresh(): the node is read again from the app, not from the automation's own cache.
            shown = editorNode()?.takeIf { it.refresh() }?.text?.toString()
        }
        return shown
    }

    @Test
    fun aServiceReadsAndSetsTheFilesTextOfALongParagraph() {
        val paragraph = "word ".repeat(LONG_PARAGRAPH_WORDS) + "END"
        val original = "# Title\n$paragraph\nlast line\n"
        val changed = original.replace("last line", "LAST LINE CHANGED")
        val file = File(context.getExternalFilesDir(null) ?: context.filesDir, "s8a179-settext.md")
        file.writeText(original)

        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.fromFile(file), "text/markdown")
                .setClassName(context, "com.pilcrowmd.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        // A run that stopped half-way leaves a kept copy of its text, and the app asks about it first.
        val edit = context.getString(R.string.toolbar_edit)
        val discard = context.getString(R.string.main_action_discard)
        if (await("the open document") { find(discard) ?: find(edit) ?: editorNode() }.text?.toString() == discard) {
            tap(discard)
        }
        if (editorNode() == null) tap(edit)
        val editor = await("the editor's node") { editorNode() }

        assertEquals("the service reads the file's text, with no display breaks", original, editor.text?.toString())

        serviceSets(changed)
        assertEquals("the editor holds the text with that word changed only", changed, readBack(changed))

        // Set back: the note is as it was opened, so the run leaves no unsaved text behind.
        serviceSets(original)
        assertEquals("the editor holds the file's text again", original, readBack(original))
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val POLL_MS = 250L
        const val LONG_PARAGRAPH_WORDS = 1_300 // 6,503 characters on one line; the editor cuts at 2,000
    }
}
