// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * S8-A156 (design C): a real shot of the filled list, one row swiped to its red Remove, tilted away like
 * a film's opening crawl: turned back about its bottom edge, its far end fading out. The dark shot on a
 * dark page, the light one on a light page. It fills at most [PICTURE_WIDTH] of the pane and never more
 * than its slot's height once tilted; when that leaves it under [PICTURE_MIN_HEIGHT] (short window, landscape,
 * large font scale) it is left out. Decoration: no description, never focused.
 */
@Composable
internal fun EmptyPicture(tab: FilePanelTab, modifier: Modifier) {
    val dark = mdColors().primaryBackground.luminance() < DARK_PAGE_LUMINANCE
    BoxWithConstraints(
        // The clip only guards: what is drawn ends inside the slot (see [layoutHeightFor]).
        modifier = modifier.padding(vertical = PICTURE_GAP).clipToBounds(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Drawn, it is never taller than the slot, so a short slot is out before the picture is decoded.
        if (!pictureFitsInner(maxHeight)) return@BoxWithConstraints
        val painter = painterResource(tab.picture(dark))
        val aspect = painter.intrinsicSize.width / painter.intrinsicSize.height
        // Tilted, it draws less than its laid-out height, from the bottom up, so it may be laid out
        // taller than the slot: what is drawn still ends inside it.
        val width = minOf(maxWidth * PICTURE_WIDTH, layoutHeightFor(maxHeight) * aspect)
        if (drawnHeight(width / aspect) < PICTURE_MIN_HEIGHT) return@BoxWithConstraints
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                .width(width)
                .aspectRatio(aspect)
                .tiltedAway()
                .testTag(EMPTY_PICTURE_TAG),
        )
    }
}

/**
 * Whether a slot [slotHeight] tall (its gaps included) leaves the picture its [PICTURE_MIN_HEIGHT]: the
 * height half of the rule [EmptyPicture] applies, for the label's room check (FilePanelEmpty).
 */
internal fun pictureFitsHeight(slotHeight: Dp): Boolean = pictureFitsInner(slotHeight - PICTURE_GAP * 2)

private fun pictureFitsInner(height: Dp): Boolean = height >= PICTURE_MIN_HEIGHT

/**
 * The height the picture, laid out [height] tall, draws once tilted: the perspective projection of its
 * top edge, turned [TILT_DEGREES] back about the bottom edge, seen from [CAMERA_DISTANCE] inches
 * (72 dp each) in front of that edge.
 */
internal fun drawnHeight(height: Dp): Dp = height * TILT_COS / (1f + height / CAMERA_DP * TILT_SIN)

/**
 * The laid-out height that draws [drawn] tall once tilted ([drawnHeight] inverted); unbounded past the
 * vanishing line.
 */
internal fun layoutHeightFor(drawn: Dp): Dp {
    val denominator = TILT_COS - drawn / CAMERA_DP * TILT_SIN
    return if (denominator > 0f) drawn / denominator else Dp.Infinity
}

/** The tab's list shot: real S24+ crops of the filled list, one row swiped to its red Remove. */
@DrawableRes
private fun FilePanelTab.picture(dark: Boolean): Int = when (this) {
    FilePanelTab.FAVORITES -> if (dark) R.drawable.empty_pic_favorites_dark else R.drawable.empty_pic_favorites_light
    FilePanelTab.RECENT -> if (dark) R.drawable.empty_pic_recent_dark else R.drawable.empty_pic_recent_light
    FilePanelTab.MY_FOLDERS -> if (dark) R.drawable.empty_pic_folders_dark else R.drawable.empty_pic_folders_light
}

/** Turned back [TILT_DEGREES] about the bottom edge, rounded, and faded from the top. */
private fun Modifier.tiltedAway(): Modifier = this
    .graphicsLayer {
        rotationX = TILT_DEGREES
        cameraDistance = CAMERA_DISTANCE * density
        transformOrigin = BOTTOM_CENTRE
        alpha = PICTURE_ALPHA
        shape = PICTURE_SHAPE
        clip = true
        // The fade is a mask (DstIn), so it needs the picture in its own layer.
        compositingStrategy = CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = PICTURE_FADE_MASK,
            blendMode = BlendMode.DstIn,
        )
    }

/** S8-A156: the empty tab's picture, for tests. */
internal const val EMPTY_PICTURE_TAG = "emptyTabPicture"

private const val POINTS_PER_INCH = 72

/** Below this page luminance the dark shot is used. */
private const val DARK_PAGE_LUMINANCE = 0.5f
private const val PICTURE_WIDTH = 0.85f
private val PICTURE_GAP = 16.dp

/** Under this drawn height the picture would be too small to read as a list, so it is left out. */
private val PICTURE_MIN_HEIGHT = 100.dp
private const val TILT_DEGREES = 34f
private val TILT_COS = cos(Math.toRadians(TILT_DEGREES.toDouble())).toFloat()
private val TILT_SIN = sin(Math.toRadians(TILT_DEGREES.toDouble())).toFloat()

/** In inches, as the layer takes it (times the density, so the look is the same on every screen). */
private const val CAMERA_DISTANCE = 8f

/** [CAMERA_DISTANCE] as a length: the render node's camera counts 72 points to the inch. */
private val CAMERA_DP = (CAMERA_DISTANCE * POINTS_PER_INCH).dp
private const val PICTURE_ALPHA = 0.9f

/** The top part of the picture that fades out. */
private const val PICTURE_FADE = 0.3f
private val PICTURE_SHAPE = RoundedCornerShape(14.dp)
private val PICTURE_FADE_MASK = Brush.verticalGradient(0f to Color.Transparent, PICTURE_FADE to Color.Black)
private val BOTTOM_CENTRE = TransformOrigin(pivotFractionX = 0.5f, pivotFractionY = 1f)
