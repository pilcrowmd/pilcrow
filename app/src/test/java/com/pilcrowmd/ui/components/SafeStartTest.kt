// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast

/**
 * S8-A165, Play Vitals 1.1.6: a phone with no working system file picker threw
 * ActivityNotFoundException out of the picker buttons. The launcher here throws the way the system
 * does; before the helper, the throw reached the caller (the crash).
 */
@RunWith(RobolectricTestRunner::class)
class SafeStartTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    private class Throwing(private val error: RuntimeException?) : ActivityResultLauncher<String>() {
        var launched = 0
        override val contract: ActivityResultContract<String, *> = ActivityResultContracts.CreateDocument("*/*")
        override fun launch(input: String, options: ActivityOptionsCompat?) {
            launched++
            error?.let { throw it }
        }
        override fun unregister() = Unit
    }

    @Test
    fun `no app for the intent is caught`() {
        assertFalse(startedSafely { throw ActivityNotFoundException() })
    }

    @Test
    fun `an app the system will not open for us is caught`() {
        assertFalse(startedSafely { throw SecurityException("managed profile") })
    }

    @Test
    fun `a start that works reports so`() {
        assertTrue(startedSafely {})
    }

    @Test
    fun `a missing picker shows the message instead of crashing`() {
        val launcher = Throwing(ActivityNotFoundException())
        assertFalse("tells the caller it did not open", launcher.launchPicker(app, "note.md"))
        assertEquals(1, launcher.launched)
        assertEquals("Can't open the file picker on this device", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a picker that opens shows no message`() {
        assertTrue(Throwing(null).launchPicker(app, "note.md"))
        assertNull(ShadowToast.getLatestToast())
    }
}
