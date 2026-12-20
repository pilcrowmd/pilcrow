// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/**
 * S8-A147: one key per file, however it was reached. The picker hands out a document URI
 * (`…/document/<id>`), My folders a tree-document URI (`…/tree/<root>/document/<id>`); for the same
 * file both carry the same provider (authority) and the same document id, so the key is those two.
 * Any other URI (not a document, or not `content:`) is its own key, compared as written.
 */
fun fileKey(uri: Uri): String {
    val id = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
        runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
    } else {
        null
    }
    // NUL cannot occur in a URI string, so a document key never equals another URI's own key.
    return if (id.isNullOrEmpty()) uri.toString() else "${uri.authority}\u0000$id"
}
