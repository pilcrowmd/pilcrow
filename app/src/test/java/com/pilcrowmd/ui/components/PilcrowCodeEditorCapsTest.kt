// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.text.InputType
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** GitHub #40: the editor asks the keyboard to capitalise sentences; it stays a multi-line text field. */
@RunWith(RobolectricTestRunner::class)
class PilcrowCodeEditorCapsTest {

    @Test
    fun keyboardIsAskedToCapitaliseSentences() {
        val editor = PilcrowCodeEditor(ApplicationProvider.getApplicationContext())
        // Sora copies this field into EditorInfo.inputType when a soft keyboard connects
        // (CodeEditor.onCreateInputConnection); Robolectric has no soft keyboard, so read the field.
        val type = editor.inputType

        assertNotEquals("CAP_SENTENCES flag", 0, type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        assertEquals("text class", InputType.TYPE_CLASS_TEXT, type and InputType.TYPE_MASK_CLASS)
        assertNotEquals("multi-line", 0, type and InputType.TYPE_TEXT_FLAG_MULTI_LINE)
    }
}
