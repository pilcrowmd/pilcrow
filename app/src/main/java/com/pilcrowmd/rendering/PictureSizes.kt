// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.decode.ImageSource
import coil.fetch.SourceResult
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.Options
import coil.request.SuccessResult
import coil.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the reader shows for a picture, known before the picture is loaded again. */
sealed interface KnownPicture {
    /** Shown, [width] by [height] px as decoded. */
    data class Shown(val width: Int, val height: Int) : KnownPicture {
        /** The same picture, but for the rounding between a size read from the header and a decoded one. */
        fun isAbout(other: Shown) = abs(width - other.width) <= ROUNDING_PX && abs(height - other.height) <= ROUNDING_PX
    }

    /** Not shown: the placeholder stands there. */
    data class Placeholder(val tapToShow: Boolean) : KnownPicture

    private companion object {
        const val ROUNDING_PX = 2
    }
}

/**
 * S8-A200: the pictures the reader has seen or measured, so a block keeps a picture's height while its
 * pixels load again. Sizes only, no pixels: it outlives the bitmap cache. A size can be out of date (the
 * file changed); the load that follows puts it right.
 */
internal class PictureSizes {
    private val known = LruCache<String, KnownPicture>(MAX_KNOWN)

    operator fun get(key: String): KnownPicture? = known[key]

    operator fun set(key: String, picture: KnownPicture) {
        known.put(key, picture)
    }

    companion object {
        private const val MAX_KNOWN = 2000
        private const val LONGEST_KEPT = 2048

        /**
         * [destination] as written in the note [noteUri]. An embedded picture's text can be megabytes, so a
         * long one is named by its length and hash: two that share both would only hold a wrong height for a
         * moment.
         */
        fun key(noteUri: Uri?, destination: String): String {
            val name = if (destination.length <= LONGEST_KEPT) {
                destination
            } else {
                "${destination.length}:${destination.hashCode()}"
            }
            return "$noteUri $name"
        }
    }
}

/** A see-through drawable [width] by [height] px: the room a picture takes, without the picture. */
internal fun blankDrawable(width: Int, height: Int): Drawable =
    ColorDrawable(Color.TRANSPARENT).apply { setBounds(0, 0, width, height) }

/**
 * Reads a picture's size from its header and decodes no pixels: the bounds of the drawable it answers with
 * are the size Coil's own decoder would give the picture for the same request, turned pictures included.
 */
internal class PictureHeaderDecoder(private val source: ImageSource, private val options: Options) : Decoder {

    override suspend fun decode(): DecodeResult {
        val header = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream = source.source()
        BitmapFactory.decodeStream(stream.peek().inputStream(), null, header)
        if (header.outWidth <= 0 || header.outHeight <= 0) throw IOException("Not a picture")
        val onItsSide = header.outMimeType in TURNED_TYPES && isOnItsSide(stream.peek().inputStream())
        val width = if (onItsSide) header.outHeight else header.outWidth
        val height = if (onItsSide) header.outWidth else header.outHeight
        val scale = minOf(
            1.0,
            options.size.width.pxOrElse { width } / width.toDouble(),
            options.size.height.pxOrElse { height } / height.toDouble(),
        )
        val blank = blankDrawable(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
        )
        return DecodeResult(blank, isSampled = true)
    }

    object Factory : Decoder.Factory {
        override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder =
            PictureHeaderDecoder(result.source, options)
    }

    private companion object {
        /** The types whose stored rotation Coil applies (its RESPECT_PERFORMANCE policy). */
        val TURNED_TYPES = setOf("image/jpeg", "image/webp", "image/heic", "image/heif")

        /**
         * Unreadable EXIF counts as upright; a wrong guess is put right when the picture loads. Broken data makes
         * Android's reader throw more than IOException, NumberFormatException for one.
         */
        @Suppress("TooGenericExceptionCaught")
        fun isOnItsSide(stream: InputStream): Boolean = try {
            ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) in
                ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
        } catch (@Suppress("SwallowedException") e: Exception) {
            false
        }
    }
}

/**
 * S8-A200: measures the pictures of the note [noteUri] ([destinations], as written in it) from their headers,
 * so a picture the reader has not come to yet already has its height, in particular above the end of the
 * note. One at a time, off the main thread, and only what is on the device. Ends when it is cancelled.
 */
internal suspend fun ReaderImages.measure(context: Context, noteUri: Uri?, destinations: List<String>) {
    withContext(Dispatchers.Default) {
        for (destination in destinations) {
            val key = PictureSizes.key(noteUri, destination)
            if (sizes[key] !is KnownPicture.Shown) {
                measured(context, pictureData(noteUri, destination))?.let { sizes[key] = it }
            }
        }
    }
}

/** What [data] will show, or null when finding out could mean a download. */
private suspend fun ReaderImages.measured(context: Context, data: Any?): KnownPicture? {
    if (data == null) return KnownPicture.Placeholder(tapToShow = false)
    val request = pictureRequest(context, data)
        .decoderFactory(PictureHeaderDecoder.Factory)
        .memoryCachePolicy(CachePolicy.DISABLED) // the header is wanted, also when the pixels are there
        .build()
    return when (val result = loader.execute(request)) {
        is SuccessResult -> result.drawable.bounds.let { KnownPicture.Shown(it.width(), it.height()) }
        is ErrorResult -> if (result.throwable is NotOnThisDevice) {
            null
        } else {
            KnownPicture.Placeholder(tapToShow = result.throwable is NeedsFolderAccess)
        }
    }
}
