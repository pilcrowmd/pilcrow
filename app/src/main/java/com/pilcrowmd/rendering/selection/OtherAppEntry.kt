// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.selection

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** An entry another app adds to the menu over a selection, such as Translate. */
internal class OtherAppEntry(val title: CharSequence, private val screen: ComponentName) {
    /** Opens the app with [text], read-only: whatever it does with the text, the note stays as it is. */
    fun intent(text: String): Intent = processText().setComponent(screen).putExtra(Intent.EXTRA_PROCESS_TEXT, text)
}

/** Offers [text] to the apps on the phone that take one. */
internal fun shareIntent(text: String): Intent {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    return Intent.createChooser(send, null)
}

/**
 * The entries of the other apps, in the system's order, as in Android's own menu over selected text. From
 * Android 11 the system names ordinary apps here only because of `<queries>` in our manifest.
 */
internal fun Context.otherAppEntries(): List<OtherAppEntry> =
    packageManager.queryIntentActivities(processText(), 0).map { it.activityInfo }
        .filter { it.exported && mayStart(it.permission) }
        .map { OtherAppEntry(it.loadLabel(packageManager), ComponentName(it.packageName, it.name)) }

private fun Context.mayStart(permission: String?) =
    permission == null || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun processText() = Intent(Intent.ACTION_PROCESS_TEXT)
    .setType("text/plain")
    .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
