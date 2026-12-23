// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.theme

import androidx.annotation.FontRes
import androidx.annotation.StringRes
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.pilcrowmd.R

/**
 * A bundled typography set. Each set pairs a reading font (preview body,
 * headings, tables) with a monospace font (fenced code, frontmatter, editor).
 *
 * All families here are SIL OFL — the only license we may bundle (hard constraint).
 *
 * The `*Regular` resource ids are what the Markwon block entries and the Sora editor
 * load via `ResourcesCompat.getFont` at bind/init time (bold is synthesised by the
 * platform, matching the pre-existing single-font behaviour). The Compose `FontFamily`
 * values are for any Compose-side text that wants the set.
 */
data class FontSet(
    val id: String,
    @StringRes val displayNameRes: Int,
    @FontRes val readingRegular: Int,
    @FontRes val readingBold: Int,
    @FontRes val monoRegular: Int,
    @FontRes val monoBold: Int,
    // S8-A176: whether the code font draws ligatures (JetBrains Mono does, through `calt`; IBM Plex Mono has none).
    val hasLigatures: Boolean = true,
) {
    val readingFamily: FontFamily = FontFamily(
        Font(readingRegular, FontWeight.Normal),
        Font(readingBold, FontWeight.Bold),
    )
    val monoFamily: FontFamily = FontFamily(
        Font(monoRegular, FontWeight.Normal),
        Font(monoBold, FontWeight.Bold),
    )
}

/**
 * S8-A176: the OpenType features that turn every ligature of the code font off, so `->` is drawn as the two
 * characters typed. With ligatures on nothing is set at all ([codeFontFeatures] answers null), which draws as
 * before.
 */
const val NO_CODE_LIGATURES = "'liga' 0, 'clig' 0, 'dlig' 0, 'hlig' 0, 'calt' 0"

/** The `fontFeatureSettings` for code drawn with [ligatures] on or off: null, to leave the font alone, when on. */
fun codeFontFeatures(ligatures: Boolean): String? = if (ligatures) null else NO_CODE_LIGATURES

/**
 * Whether code is drawn with ligatures under the reader's [stored] choice: only a font that has them can. The
 * stored value is left as it is, so a font that has them gives the reader's choice back.
 */
fun FontSet.drawsCodeLigatures(stored: Boolean): Boolean = stored && hasLigatures

/** Registry of selectable font sets. Persisted by id (`font_set_id`). */
object FontSets {
    // Classic keeps the id "source" so an existing user's persisted selection survives the rename.
    val CLASSIC = FontSet(
        id = "source",
        displayNameRes = R.string.render_font_set_classic,
        readingRegular = R.font.source_serif_4_regular,
        readingBold = R.font.source_serif_4_bold,
        monoRegular = R.font.jetbrains_mono_regular,
        monoBold = R.font.jetbrains_mono_bold,
    )

    val BOOK = FontSet(
        id = "book",
        displayNameRes = R.string.render_font_set_book,
        readingRegular = R.font.merriweather_regular,
        readingBold = R.font.merriweather_bold,
        monoRegular = R.font.ibm_plex_mono_regular,
        monoBold = R.font.ibm_plex_mono_bold,
        hasLigatures = false,
    )

    val MODERN = FontSet(
        id = "modern",
        displayNameRes = R.string.render_font_set_modern,
        readingRegular = R.font.atkinson_hyperlegible_regular,
        readingBold = R.font.atkinson_hyperlegible_bold,
        monoRegular = R.font.jetbrains_mono_regular,
        monoBold = R.font.jetbrains_mono_bold,
    )

    // GitHub #39: Roboto bundled (Roboto 3 static, OFL-1.1), not the system font: Samsung and other
    // makers replace the system sans, so only the bundled file is the same on every phone.
    val ROBOTO = FontSet(
        id = "roboto",
        displayNameRes = R.string.render_font_set_roboto,
        readingRegular = R.font.roboto_regular,
        readingBold = R.font.roboto_bold,
        monoRegular = R.font.jetbrains_mono_regular,
        monoBold = R.font.jetbrains_mono_bold,
    )

    val ALL = listOf(CLASSIC, BOOK, MODERN, ROBOTO)
    val DEFAULT = CLASSIC

    // Old ids ("literata", "inter") fall back to DEFAULT after the E1 lineup swap.
    fun byId(id: String?): FontSet = ALL.firstOrNull { it.id == id } ?: DEFAULT
}
