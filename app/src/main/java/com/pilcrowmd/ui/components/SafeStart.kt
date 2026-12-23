// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import com.pilcrowmd.R

/**
 * Runs [start], which starts another app's screen; false when the system cannot. No app for it throws
 * [ActivityNotFoundException] (Play Vitals, 1.1.6: four crashes on a phone with no working file
 * picker); an app the system will not open for us (managed profile, restricted user) throws
 * [SecurityException] (S8-A161 F-21). A try, not a `resolveActivity` check: from API 30 package
 * visibility hides other apps without a `<queries>` entry (see [openStoreListing]).
 */
internal inline fun startedSafely(start: () -> Unit): Boolean = try {
    start()
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/**
 * Opens a system file picker; with none that works, a short message instead of a crash. False when
 * it did not open, so a caller that set up where the answer goes can take that back.
 */
internal fun <I> ActivityResultLauncher<I>.launchPicker(context: Context, input: I): Boolean {
    val started = startedSafely { launch(input) }
    if (!started) Toast.makeText(context, R.string.system_picker_missing, Toast.LENGTH_LONG).show()
    return started
}
