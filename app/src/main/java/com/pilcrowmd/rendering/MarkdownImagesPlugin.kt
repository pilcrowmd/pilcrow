// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.Spanned
import android.widget.TextView
import com.pilcrowmd.domain.markdown.ImageDestination
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.Prop
import io.noties.markwon.SpanFactory
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableScheduler
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.image.ImageProps
import io.noties.markwon.image.ImageSize
import io.noties.markwon.image.ImageSizeResolver
import org.commonmark.node.Image
import org.commonmark.node.Link

/**
 * M-93: draws markdown images (`![alt](src)`) through [loader] instead of leaving their alt text.
 *
 * CorePlugin's own image visitor is replaced only to carry the alt text to the drawable, so a
 * picture that cannot be shown has its alt text in the placeholder. Everything else matches it. A
 * raw HTML `<img>` reaches the same span factory through HtmlPlugin, without alt text.
 */
internal class MarkdownImagesPlugin(private val loader: MarkdownImageLoader) : AbstractMarkwonPlugin() {

    override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
        builder.asyncDrawableLoader(loader)
    }

    override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
        builder.setFactory(
            Image::class.java,
            SpanFactory { configuration, props ->
                AsyncDrawableSpan(
                    configuration.theme(),
                    ReaderPicture(
                        ImageProps.DESTINATION.require(props),
                        loader,
                        configuration.imageSizeResolver(),
                        ImageProps.IMAGE_SIZE.get(props),
                        ALT_TEXT.get(props).orEmpty(),
                    ),
                    AsyncDrawableSpan.ALIGN_BOTTOM,
                    ImageProps.REPLACEMENT_TEXT_IS_LINK.get(props, false),
                )
            },
        )
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(Image::class.java) { visitor, image ->
            val factory = visitor.configuration().spansFactory().get(Image::class.java)
            val start = visitor.length()
            visitor.visitChildren(image)
            val alt = visitor.builder().subSequence(start, visitor.length()).toString()
            // A span needs at least one character to draw over.
            if (start == visitor.length()) visitor.builder().append('￼')
            val configuration = visitor.configuration()
            val props = visitor.renderProps()
            ImageProps.DESTINATION.set(props, configuration.imageDestinationProcessor().process(image.destination))
            ImageProps.REPLACEMENT_TEXT_IS_LINK.set(props, image.parent is Link)
            ImageProps.IMAGE_SIZE.set(props, null)
            ALT_TEXT.set(props, alt)
            visitor.setSpans(start, factory?.getSpans(configuration, props))
            // M-93: a picture next to the note can be brought in by a folder grant: "Tap to show".
            if (ImageDestination.classify(image.destination) is ImageDestination.Relative) {
                visitor.setSpans(start, RelativeImageTapSpan())
            }
            // Render props outlive the node; an HTML <img> rendered later must not inherit this alt.
            ALT_TEXT.clear(props)
        }
    }

    override fun beforeSetText(textView: TextView, markdown: Spanned) {
        AsyncDrawableScheduler.unschedule(textView)
        // S8-A200: before the text is set, since a view that is used again lays it out at once, at the width
        // it had. A view without a layout, or with a new width, is served by PictureTextView's onMeasure.
        val width = textView.layout?.width ?: 0
        for (picture in markdown.pictures()) {
            picture.fitTo(width, textView.textSize)
            loader.hold(picture)
        }
    }

    override fun afterSetText(textView: TextView) {
        AsyncDrawableScheduler.schedule(textView)
    }

    private companion object {
        val ALT_TEXT: Prop<String> = Prop.of("pilcrow-image-alt")
    }
}

/**
 * An [AsyncDrawable] that knows its image's alt text, for the placeholder, and that can hold a picture's
 * room before the picture is there (S8-A200).
 */
internal class ReaderPicture(
    destination: String,
    private val loader: MarkdownImageLoader,
    imageSizeResolver: ImageSizeResolver,
    imageSize: ImageSize?,
    val altText: String,
) : AsyncDrawable(destination, loader, imageSizeResolver, imageSize) {

    /** The result's own size; Markwon narrows its bounds to the text column. */
    private val fullSize = Rect()
    private var holding = false

    /** Whether what it shows only holds the room of a picture that is still loading. */
    fun isHeld() = holding

    override fun setResult(result: Drawable) {
        // The text view keeps what it has drawn of selectable text, and Markwon sets the text again only for a
        // new size: a picture of the size held for it would stay unseen. So the size changes, for this call.
        if (holding) {
            setBounds(0, 0, 0, 0)
            invalidateSelf()
        }
        holding = false
        fullSize.set(result.bounds)
        super.setResult(result)
    }

    /** Shows [standIn], which has the size the picture will have, until the picture itself is loaded. */
    fun hold(standIn: Drawable) {
        setResult(standIn)
        holding = true
    }

    /** The text column is [width] px wide: size the picture for it now, not when it is first drawn. */
    fun fitTo(width: Int, textSize: Float) {
        if (width <= 0 || width == lastKnownCanvasWidth) return
        initWithKnownDimensions(width, textSize)
        when {
            holding -> loader.hold(this)
            hasResult() -> setResult(result.apply { bounds = fullSize })
        }
    }

    /** Markwon loads only a drawable that has no result, and a held one has its stand-in. */
    override fun setCallback2(cb: Callback?) {
        super.setCallback2(cb)
        if (cb != null && holding) loader.load(this)
    }
}
