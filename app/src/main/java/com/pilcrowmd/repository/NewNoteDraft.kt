// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import java.util.UUID

/**
 * Where the draft of a note that has no file yet is kept (S8-A178). A draft is stored under its file's
 * URI; a note never saved has none, so it gets an address of its own, new for every note. Nothing opens
 * this address: it only names the draft, and one made in an earlier run of the app still names it.
 */
internal object NewNoteDraft {
    private const val SCHEME = "pilcrow-new-note"

    fun newAddress(): Uri = Uri.parse("$SCHEME:${UUID.randomUUID()}")

    fun isOne(uri: Uri): Boolean = uri.scheme == SCHEME
}
