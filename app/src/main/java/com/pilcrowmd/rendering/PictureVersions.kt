// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.size.Precision
import coil.size.Scale
import com.pilcrowmd.domain.markdown.ImageDestination
import com.pilcrowmd.repository.DocumentFolders
import com.pilcrowmd.repository.ImageLookup
import com.pilcrowmd.repository.RelativeImageResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8
import java.io.FileNotFoundException
import java.io.IOException

/** A relative image path, with the note it is relative to. */
internal data class RelativeImage(val noteUri: Uri, val path: String)

/** The picture is next to the note, and a folder grant would show it. */
internal class NeedsFolderAccess : IOException("The note's folder has not been granted")

/** A picture whose bytes may have to come over a network; only showing it is worth that, not its size. */
internal class NotOnThisDevice : IOException("The picture's provider may have to download it")

/** What Coil is asked for to show [destination] in the note [noteUri], or null: it never loads. */
internal fun pictureData(noteUri: Uri?, destination: String): Any? =
    when (val kind = ImageDestination.classify(destination)) {
        is ImageDestination.Content -> Uri.parse(kind.uri)
        is ImageDestination.Embedded -> kind
        is ImageDestination.Relative -> noteUri?.let { RelativeImage(it, kind.path) }
        else -> null
    }

/** [data] decoded for the screen: its width at most, and [MarkdownImageLoader.MAX_DECODE_HEIGHT_PX]. */
internal fun pictureRequest(context: Context, data: Any): ImageRequest.Builder = ImageRequest.Builder(context)
    .data(data)
    .size(context.resources.displayMetrics.widthPixels, MarkdownImageLoader.MAX_DECODE_HEIGHT_PX)
    .scale(Scale.FIT)
    .precision(Precision.INEXACT)

/**
 * S8-A200: finds a picture's file and names the version of it that is there now, off the main thread, so the
 * memory cache can answer for it and never answers with another picture. The key is
 * - for a file, its URI (a relative path is resolved first), its date and its size. With no date from the
 *   provider nothing says whether it changed, so it is not cached;
 * - for an embedded picture, the SHA-256 of its text, not the text, which the cache would keep in memory.
 *
 * Missing, outside the grant, or not granted: an error, so the placeholder shows.
 */
internal class PictureVersions(private val resolver: RelativeImageResolver?) : Interceptor {

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val sizeOnly = request.decoderFactory === PictureHeaderDecoder.Factory
        // Before any provider is asked: listing a cloud folder for every picture is a network call each.
        if (sizeOnly && isElsewhere(request.data)) throw NotOnThisDevice()
        val versioned = withContext(Dispatchers.IO) {
            when (val data = request.data) {
                is ImageDestination.Embedded -> request.keyed(data, data.base64.encodeUtf8().sha256().hex())
                is RelativeImage -> found(data).let { request.keyed(it.uri, version(it.uri, it.lastModified, it.size)) }
                is Uri -> request.keyed(data, version(request.context.contentResolver, data))
                else -> request
            }
        }
        // Again for what a relative path led to: a note shared by another app is placed only by looking.
        if (sizeOnly && isElsewhere(versioned.data)) throw NotOnThisDevice()
        return chain.proceed(versioned)
    }

    /**
     * Whether the address alone says that the picture is not on this device. A note that is a document of
     * another provider has its pictures there too. One with no document ID (a file another app shared) says
     * nothing: it can turn out to be in a folder on the device.
     */
    private fun isElsewhere(data: Any): Boolean = when (data) {
        is Uri -> data.authority !in ON_DEVICE
        is RelativeImage -> data.noteUri.authority !in ON_DEVICE && isDocument(data.noteUri)
        else -> false
    }

    private fun isDocument(uri: Uri) = runCatching { DocumentsContract.getDocumentId(uri) }.isSuccess

    private suspend fun found(image: RelativeImage): ImageLookup.Found =
        when (val lookup = resolver?.resolve(image.noteUri, image.path)) {
            is ImageLookup.Found -> lookup
            ImageLookup.NeedsFolder -> throw NeedsFolderAccess()
            ImageLookup.Unavailable, null -> throw FileNotFoundException("No picture at ${image.path}")
        }

    private fun ImageRequest.keyed(data: Any, version: String?): ImageRequest = newBuilder()
        .data(data)
        .apply { if (version != null) memoryCacheKey(version) else memoryCachePolicy(CachePolicy.DISABLED) }
        .build()

    private fun version(uri: Uri, lastModified: Long?, size: Long?): String? =
        lastModified?.takeIf { it > 0 }?.let { "$uri $it $size" }

    /** A document's date, or a media file's. All columns are asked for: a provider may refuse one it lacks. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider fails in several ways: no version
    private fun version(contentResolver: ContentResolver, uri: Uri): String? = try {
        contentResolver.query(uri, null, null, null, null)?.use { row ->
            if (!row.moveToFirst()) return@use null
            val date = row.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                ?: row.long(MediaStore.MediaColumns.DATE_MODIFIED)
            version(uri, date, row.long(OpenableColumns.SIZE))
        }
    } catch (e: Exception) {
        null
    }

    private fun Cursor.long(column: String): Long? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)

    private companion object {
        /** The providers whose files are on the device: reading a header there downloads nothing. */
        val ON_DEVICE = setOf(
            DocumentFolders.EXTERNAL_STORAGE,
            DocumentFolders.DOWNLOADS,
            "com.android.providers.media.documents",
            MediaStore.AUTHORITY,
        )
    }
}
