// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import coil.EventListener
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.memory.MemoryCache
import coil.request.Disposable
import coil.request.Options
import com.pilcrowmd.R
import com.pilcrowmd.domain.markdown.ImageDestination
import com.pilcrowmd.repository.RelativeImageResolver
import com.pilcrowmd.ui.theme.PilcrowColorScheme
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableLoader
import okhttp3.Call
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.util.Base64

/**
 * M-93: loads a markdown image into its [AsyncDrawable], or gives it an [ImagePlaceholderDrawable].
 *
 * Only an embedded `data:` image, an absolute `content://` URI and a path relative to the note
 * ([imageBase]) reach [imageLoader]; every other destination gets the placeholder at once, with no
 * I/O ([ImageDestination]). A relative path that a folder grant would bring in gets the placeholder
 * with "Tap to show". Decoding runs on
 * Coil's background dispatchers, downsampled to the screen width and at most [MAX_DECODE_HEIGHT_PX]
 * tall; any failure — missing file, no grant, corrupt bytes, an unsupported format, out of memory —
 * ends as the placeholder, never as a crash (Safeguard 3).
 *
 * Called on the main thread only (Markwon's scheduler), so [requests] needs no lock. [sizes] is filled from
 * other threads too, and has its own.
 */
internal class MarkdownImageLoader(
    private val context: Context,
    private val imageLoader: ImageLoader,
    private val colorScheme: PilcrowColorScheme,
    private val scale: Float,
    private val imageBase: ImageBase = ImageBase(),
    private val sizes: PictureSizes = PictureSizes(),
) : AsyncDrawableLoader() {

    private val requests = HashMap<AsyncDrawable, Disposable>()

    override fun load(drawable: AsyncDrawable) {
        val key = PictureSizes.key(imageBase.noteUri, drawable.destination)
        val data = pictureData(imageBase.noteUri, drawable.destination)
            ?: return drawable.setResult(remembered(key, KnownPicture.Placeholder(tapToShow = false), drawable))
        val request = pictureRequest(context, data)
            .target(
                onSuccess = { result ->
                    requests.remove(drawable)
                    drawable.setResult(sized(result, key))
                },
            )
            .listener(
                onError = { _, error ->
                    requests.remove(drawable)
                    val known = KnownPicture.Placeholder(tapToShow = error.throwable is NeedsFolderAccess)
                    drawable.setResult(remembered(key, known, drawable))
                },
            )
            .build()
        // A request that ended inside enqueue has nothing left to cancel.
        imageLoader.enqueue(request).takeUnless { it.isDisposed }?.let { requests[drawable] = it }
    }

    override fun cancel(drawable: AsyncDrawable) {
        requests.remove(drawable)?.dispose()
    }

    override fun placeholder(drawable: AsyncDrawable): Drawable? = null

    /** S8-A200: gives [picture] the room it took the last time, until [load] has it again. */
    fun hold(picture: ReaderPicture) {
        when (val known = sizes[PictureSizes.key(imageBase.noteUri, picture.destination)]) {
            is KnownPicture.Shown -> {
                val density = context.resources.displayMetrics.density
                picture.hold(blankDrawable(toDp(known.width, density), toDp(known.height, density)))
            }
            is KnownPicture.Placeholder -> picture.hold(placeholderFor(picture, known.tapToShow))
            null -> Unit
        }
    }

    private fun remembered(key: String, known: KnownPicture.Placeholder, drawable: AsyncDrawable): Drawable {
        sizes[key] = known
        return placeholderFor(drawable, known.tapToShow)
    }

    private fun placeholderFor(drawable: AsyncDrawable, tapToShow: Boolean): Drawable {
        val metrics = context.resources.displayMetrics
        val maxWidth = drawable.lastKnownCanvasWidth.takeIf { it > 0 } ?: metrics.widthPixels
        val alt = (drawable as? ReaderPicture)?.altText.orEmpty()
            .ifBlank { context.getString(R.string.render_image_label_no_alt) }
        val action = if (tapToShow) context.getString(R.string.render_image_tap_to_show) else null
        return ImagePlaceholderDrawable(alt, colorScheme, metrics, scale, maxWidth, action)
    }

    /**
     * An image's pixels are read as dp, the way a browser reads them as CSS pixels, so a small icon
     * keeps its size on a dense screen. Markwon then narrows anything wider than the text column. A size
     * already known for [key] stays, to the pixel, so the picture takes exactly the room held for it.
     */
    private fun sized(result: Drawable, key: String): Drawable = result.apply {
        val density = context.resources.displayMetrics.density
        val bitmap = (this as? BitmapDrawable)?.bitmap
        val decoded = KnownPicture.Shown(bitmap?.width ?: intrinsicWidth, bitmap?.height ?: intrinsicHeight)
        val size = (sizes[key] as? KnownPicture.Shown)?.takeIf { it.isAbout(decoded) }
            ?: decoded.also { sizes[key] = it }
        setBounds(0, 0, toDp(size.width, density), toDp(size.height, density))
    }

    private fun toDp(pixels: Int, density: Float) = (pixels * density).toInt().coerceAtLeast(1)

    internal companion object {
        /**
         * Taller than this is fitted down: a bitmap past the GPU's texture limit does not draw, and
         * this caps one image at (screen width × 4096 × 4) bytes.
         */
        const val MAX_DECODE_HEIGHT_PX = 4096

        /**
         * All decoded markdown images together, kept for re-binds and scrolling back (found again by
         * [PictureVersions]' keys). One tall picture can take half of it; a picture that has left it keeps
         * its height through [PictureSizes].
         */
        const val MEMORY_CACHE_BYTES = 32 * 1024 * 1024

        /**
         * The reader's own Coil instance, separate from the Mermaid one. No disk cache (no copies of
         * the user's pictures in the cache folder) and a [callFactory] that refuses every network
         * call, so nothing reaches the network even if a URL got past [ImageDestination].
         */
        fun createImageLoader(
            context: Context,
            callFactory: Call.Factory = RefuseNetwork,
            // Lets a test see which thread a decode runs on.
            eventListener: EventListener = EventListener.NONE,
            // Turns `images/x.png` into a document in a granted folder. Null: relative paths never load.
            relativeImages: RelativeImageResolver? = null,
        ): ImageLoader =
            ImageLoader.Builder(context)
                .callFactory(callFactory)
                .eventListener(eventListener)
                .components {
                    add(PictureVersions(relativeImages))
                    add(EmbeddedImageFetcher.Factory())
                }
                .memoryCache { MemoryCache.Builder(context).maxSizeBytes(MEMORY_CACHE_BYTES).build() }
                .diskCache(null as DiskCache?)
                .networkObserverEnabled(false)
                // Software bitmaps: the reader's text can be drawn to a software canvas.
                .allowHardware(false)
                .build()
    }
}

/** Every network call fails. The reader's image path never needs one (M-93, M-70). */
internal object RefuseNetwork : Call.Factory {
    override fun newCall(request: Request): Call = throw IOException("The reader loads no remote images")
}

/** Decodes a `data:` image's base64 on Coil's fetcher dispatcher, never on the main thread. */
internal class EmbeddedImageFetcher(private val data: ImageDestination.Embedded, private val options: Options) :
    Fetcher {
    override suspend fun fetch(): FetchResult {
        // The MIME decoder skips the line breaks a long data URI is often wrapped with.
        val bytes = Base64.getMimeDecoder().decode(data.base64)
        return SourceResult(ImageSource(Buffer().write(bytes), options.context), data.mimeType, DataSource.MEMORY)
    }

    class Factory : Fetcher.Factory<ImageDestination.Embedded> {
        override fun create(data: ImageDestination.Embedded, options: Options, imageLoader: ImageLoader): Fetcher =
            EmbeddedImageFetcher(data, options)
    }
}

/** The note the reader is showing, which relative image paths are read against. Main thread only. */
class ImageBase {
    var noteUri: Uri? = null
}
