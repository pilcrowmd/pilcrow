// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.withRealSize
import io.github.rosemoe.sora.widget.CodeEditor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * GitHub #53: Edit mode draws the code font with ligatures only while the screen says so (the stored choice,
 * and a font set that has them). Sora's own switch is the only one that reaches its glyph runs. Short text, and
 * an editor with a real size, as in [MarkdownEditorPlainSwitchTest]: a wrapped editor with no width hangs
 * Sora's layout pool in Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownEditorLigaturesTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun editor() = CodeEditor(ApplicationProvider.getApplicationContext()).withRealSize()

    private fun show(editor: CodeEditor, ligatures: () -> Boolean) {
        compose.setContent {
            MarkdownEditor(
                content = "a -> b != c",
                onContentChange = {},
                codeLigatures = ligatures(),
                codeEditorInstance = editor,
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun `an editor opened with ligatures off draws without them`() {
        val editor = editor()
        show(editor) { false }
        assertEquals(false, editor.isLigatureEnabled)
    }

    @Test
    fun `an editor opened with ligatures on keeps them`() {
        val editor = editor()
        show(editor) { true }
        assertEquals(true, editor.isLigatureEnabled)
    }

    @Test
    fun `switching the setting changes the open editor at once, both ways`() {
        val editor = editor()
        var ligatures by mutableStateOf(true)
        show(editor) { ligatures }
        assertEquals(true, editor.isLigatureEnabled)

        ligatures = false
        compose.waitForIdle()
        assertEquals(false, editor.isLigatureEnabled)

        ligatures = true
        compose.waitForIdle()
        assertEquals(true, editor.isLigatureEnabled)
    }
}
