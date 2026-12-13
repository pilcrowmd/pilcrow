// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import android.os.IBinder
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.testing.withRealSize
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowContextImpl

/**
 * GitHub #41: leaving the editor (Edit -> Reader, or closing the file) left the soft keyboard up,
 * because the editor instance is hoisted and outlives the screen. Leaving must hide it.
 */
@RunWith(RobolectricTestRunner::class)
class MarkdownEditorHidesKeyboardTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun keyboardIsHiddenWhenTheEditorLeavesTheScreen() {
        val hoisted = AccessibleCodeEditor(ApplicationProvider.getApplicationContext()).withRealSize()
        var show by mutableStateOf(true)
        compose.setContent {
            if (show) {
                MarkdownEditor(content = "done.\n", onContentChange = {}, codeEditorInstance = hoisted)
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            hoisted.requestFocus()
            hoisted.showSoftInput()
        }
        compose.waitForIdle()
        val imm = compose.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue("precondition: keyboard shown in Edit", shadowOf(imm).isSoftInputVisible)

        show = false // Edit -> Reader, or close: the editor leaves composition
        compose.waitForIdle()

        assertFalse("keyboard must be hidden once the editor has left the screen", shadowOf(imm).isSoftInputVisible)
    }

    /**
     * Robolectric's IMM hides whatever token it is given, null included, so the test above cannot
     * tell a real hide from a no-op. On a device a hide against a detached view's null token does
     * nothing (S8-A123 emulator run), so pin the token: it must be a real window's. The mock is in
     * place before the editor mounts, so a hide on ENTERING Edit (which would drop a keyboard the
     * user had up, e.g. for search) is caught too.
     */
    @Test
    fun onlyLeavingHidesTheKeyboardAndAgainstARealWindow() {
        val imm = mockk<InputMethodManager>(relaxed = true)
        val tokens = mutableListOf<IBinder?>()
        every { imm.hideSoftInputFromWindow(captureNullable(tokens), any()) } returns true
        Shadow.extract<ShadowContextImpl>(compose.activity.baseContext)
            .setSystemService(Context.INPUT_METHOD_SERVICE, imm)
        val hoisted = AccessibleCodeEditor(ApplicationProvider.getApplicationContext()).withRealSize()
        var show by mutableStateOf(true)
        compose.setContent {
            if (show) {
                MarkdownEditor(content = "done.\n", onContentChange = {}, codeEditorInstance = hoisted)
            }
        }
        compose.waitForIdle()
        // The host itself sends null-token hides while it mounts; those reach no window, so only a
        // hide against a real window counts.
        assertTrue("entering Edit must not hide the keyboard, got $tokens", tokens.filterNotNull().isEmpty())
        tokens.clear()

        show = false
        compose.waitForIdle()

        assertEquals("leaving Edit hides the keyboard once, got $tokens", 1, tokens.size)
        assertNotNull("the hide used a real window token", tokens.single())
    }
}
