// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore

/**
 * S8-A149: the other names of one file. On the device's own storage the picker can hand out the
 * media provider's URI (`com.android.providers.media.documents/document/document:112`) for a file
 * that My folders lists under the external-storage provider
 * (`com.android.externalstorage.documents/tree/primary:Notes/document/primary:Notes/a.md`): two
 * providers, two document ids, one file, so [fileKey] alone cannot match them.
 */
fun interface FileAliases {
    /**
     * The keys ([fileKey], [mediaKey]) the file [uri] names is also known by; empty when none is
     * known. A Binder call: call it off the main thread.
     */
    fun aliasesOf(uri: Uri): Set<String>

    companion object {
        val NONE = FileAliases { emptySet() }
    }
}

private const val MEDIA_DOCUMENTS = "com.android.providers.media.documents"
private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"

/** The key of a media store row; a media-documents id ends in that row's id (`document:112`). */
internal fun mediaRowKey(id: Long): String = "media\u0000$id"

/** The media store row a media-documents URI names, as a key, read from the URI alone; else null. */
fun mediaKey(uri: Uri): String? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority != MEDIA_DOCUMENTS) return null
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    return id.substringAfterLast(':', "").toLongOrNull()?.takeIf { it >= 0 }?.let(::mediaRowKey)
}

/**
 * [FileAliases] from the media store, which indexes both providers' files: the row behind [uri]
 * (its [mediaKey]) and, when one of the app's folder grants covers the file, its URI in that folder
 * (its [fileKey]). Neither call grants anything; each needs the grant the app already holds.
 */
class MediaStoreFileAliases(context: Context) : FileAliases {
    private val context = context.applicationContext

    override fun aliasesOf(uri: Uri): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return emptySet()
        }
        val media = runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull() ?: return emptySet()
        val row = runCatching { ContentUris.parseId(media) }.getOrNull()?.takeIf { it >= 0 }
        // An external-storage URI is already its folder URI's [fileKey]; only another provider's needs asking.
        val inFolder = if (uri.authority == EXTERNAL_STORAGE) {
            null
        } else {
            runCatching { MediaStore.getDocumentUri(context, media) }.getOrNull()
        }
        return setOfNotNull(row?.let(::mediaRowKey), inFolder?.let(::fileKey))
    }
}
