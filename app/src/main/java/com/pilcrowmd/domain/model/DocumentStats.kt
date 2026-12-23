// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

/**
 * How long the open document is (issue #51), counted on the text Read mode shows; see
 * `CountDocumentStatsUseCase` for what counts.
 *
 * @param lines the file's lines, as Edit mode numbers them; 0 for an empty document.
 * @param headings null for a document counted as plain text, where the row does not apply.
 * @param readingWords [words] plus one word for every [FORMULA_CHARS_PER_WORD] characters of formulas.
 * @param tooLargeForMarkdown Markdown counted as written because it is over the counting limit.
 */
data class DocumentStats(
    val words: Int,
    val characters: Int,
    val charactersWithoutSpaces: Int,
    val paragraphs: Int,
    val lines: Int,
    val headings: Int?,
    val readingWords: Int,
    val tooLargeForMarkdown: Boolean = false,
) {
    /** Reading time in whole minutes at [WORDS_PER_MINUTE], rounded up; 0 means under a minute. */
    val readingMinutes: Int
        get() = if (readingWords < WORDS_PER_MINUTE) 0 else (readingWords + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE

    companion object {
        const val WORDS_PER_MINUTE = 230
        const val FORMULA_CHARS_PER_WORD = 5
    }
}
