// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import java.text.Normalizer
import java.util.Locale

/** How well a note's name matched a search, best first. */
enum class MatchTier {
    /** The name starts with the whole query. */
    NAME_START,

    /** The name holds the whole query. */
    NAME,

    /** The name holds every word of the query, in any order. */
    WORDS,

    /** The folder path and name together hold every word of the query. */
    PATH_WORDS,
}

/**
 * A note [NoteSearch] found. [folders]: the names of the folders from the searched one (left out)
 * down to the note's own, empty for a note at the top. [match]: the part of [NoteEntry.name] that
 * holds the whole query, for [MatchTier.NAME_START] and [MatchTier.NAME]; null otherwise.
 */
data class NoteHit(val note: NoteEntry, val folders: List<String>, val tier: MatchTier, val match: IntRange?)

/**
 * Finds notes of [root] and all its subfolders by name. Names are matched without their `.md` or
 * `.markdown` extension, without case and without accents (`Ł` finds `l`, `ß` finds `ss`); a
 * query that ends in such an extension is matched without it. Words are split at spaces, `-`,
 * `_` and `.`. Results come by [MatchTier], then in [NaturalOrder] by name without extension
 * (`plan` before `plan B`), then by folder path; a note listed in two folders comes once, where
 * it matched best.
 * The names are folded and put in order once, here; each [find] only compares.
 */
class NoteSearch(root: FolderEntry) {

    private class Indexed(
        val note: NoteEntry,
        val folders: List<String>,
        val stem: String,
        val name: Folded,
        val path: String,
    )

    /** Every note, in the order hits of one tier come. */
    private val notes: List<Indexed> = buildList {
        fun walk(folder: FolderEntry, folders: List<String>, foldedFolders: String) {
            for (sub in folder.folders) walk(sub, folders + sub.name, foldedFolders + fold(sub.name).text + PATH_SEP)
            for (note in folder.notes) {
                val stem = note.name.substring(0, stemLength(note.name))
                val name = fold(stem)
                add(Indexed(note, folders, stem, name, foldedFolders + name.text))
            }
        }
        walk(root, emptyList(), "")
    }.sortedWith(IN_TIER)

    /** The notes matching [query], best first; none for a blank query. */
    fun find(query: String): List<NoteHit> {
        val folded = fold(query).text.trim()
        val whole = folded.substring(0, stemLength(folded)).trimEnd()
        if (whole.isEmpty()) return emptyList()
        val words = whole.split(SEPARATORS).filter { it.isNotEmpty() }
        val byTier = Array(MatchTier.entries.size) { mutableListOf<NoteHit>() }
        for (entry in notes) hitOf(entry, whole, words)?.let { byTier[it.tier.ordinal] += it }
        return byTier.flatMap { it }.distinctBy { it.note.documentId }
    }

    private fun hitOf(entry: Indexed, whole: String, words: List<String>): NoteHit? {
        val at = entry.name.text.indexOf(whole)
        val tier = when {
            at == 0 -> MatchTier.NAME_START
            at > 0 -> MatchTier.NAME
            words.isEmpty() -> return null
            words.all { it in entry.name.text } -> MatchTier.WORDS
            words.all { it in entry.path } -> MatchTier.PATH_WORDS
            else -> return null
        }
        val match = if (at >= 0) entry.name.originalRange(at, at + whole.length) else null
        return NoteHit(entry.note, entry.folders, tier, match)
    }

    private companion object {
        /** Joins folder names in the folded path; not a word separator, so `projects/plan` finds `Projects/plan.md`. */
        const val PATH_SEP = "/"

        /** [fold] has made every space a plain one. */
        val SEPARATORS = Regex("""[ ._-]+""")
        val noteExtensions = listOf(".markdown", ".md")

        val IN_TIER: Comparator<Indexed> = compareBy<Indexed, String>(NaturalOrder) { it.stem }
            .thenBy(NaturalOrder) { it.note.name }
            .thenBy(NaturalOrder) { it.folders.joinToString(PATH_SEP) }
            .thenBy { it.note.documentId }

        /** The length of [name] without its note extension (L1). */
        fun stemLength(name: String): Int {
            val lower = name.lowercase(Locale.ROOT)
            val ext = noteExtensions.firstOrNull { lower.endsWith(it) && lower.length > it.length }
            return name.length - (ext?.length ?: 0)
        }
    }
}

/** A folded text, and for each of its chars the span of the original text it came from. */
internal class Folded(val text: String, private val starts: IntArray, private val ends: IntArray) {
    /** The original span of the folded chars [from] until [until]. */
    fun originalRange(from: Int, until: Int): IntRange = starts[from] until ends[until - 1]
}

/** Letters Unicode decomposition leaves whole, written as their plain Latin match. */
private val PLAIN_LETTERS = mapOf(
    'ł' to "l", 'ø' to "o", 'đ' to "d", 'ð' to "d", 'ħ' to "h", 'ŧ' to "t", 'ı' to "i",
    'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'þ' to "th", 'ς' to "σ",
)

/**
 * [text] in the form search compares, one letter with its marks at a time: each run of spaces of
 * any kind one plain space, lower case (root locale), its [ACCENTS] dropped, [PLAIN_LETTERS]
 * replaced, then composed (NFC). Marks that are letters of their own script, such as Devanagari
 * vowel signs or the kana voicing mark, stay, so `के` does not find `क` and `が` does not find `か`.
 * Each folded char keeps the span of the letter and marks it came from.
 */
internal fun fold(text: String): Folded {
    val out = StringBuilder(text.length)
    var starts = IntArray(text.length)
    var ends = IntArray(text.length)
    var n = 0
    var i = 0
    while (i < text.length) {
        val next = clusterEnd(text, i)
        var piece = foldCluster(text, i, next)
        // A run of spaces folds to one.
        if (piece == " " && n > 0 && out[n - 1] == ' ') piece = ""
        if (piece.isEmpty() && n > 0) ends[n - 1] = next
        // A letter can fold to more chars than it had (ß).
        if (n + piece.length > starts.size) {
            starts = starts.copyOf(maxOf(starts.size * 2, n + piece.length))
            ends = ends.copyOf(starts.size)
        }
        for (ch in piece) {
            out.append(ch)
            starts[n] = i
            ends[n] = next
            n++
        }
        i = next
    }
    return Folded(out.toString(), starts.copyOf(n), ends.copyOf(n))
}

private const val ASCII_END = 0x80

/** The combining accent blocks: the marks Latin, Greek and Cyrillic letters carry. */
private val ACCENTS = listOf(0x0300..0x036F, 0x1AB0..0x1AFF, 0x1DC0..0x1DFF, 0xFE20..0xFE2F)

/** Hangul vowel and final jamo: they join the syllable before them, as stored decomposed. */
private val HANGUL_TRAILING_JAMO = 0x1160..0x11FF

private val MARK_TYPES = setOf(
    Character.NON_SPACING_MARK.toInt(),
    Character.COMBINING_SPACING_MARK.toInt(),
    Character.ENCLOSING_MARK.toInt(),
)

/** The end of the letter at [from] and the marks after it. */
private fun clusterEnd(text: String, from: Int): Int {
    var end = from + Character.charCount(text.codePointAt(from))
    while (end < text.length) {
        val cp = text.codePointAt(end)
        if (Character.getType(cp) !in MARK_TYPES && cp !in HANGUL_TRAILING_JAMO) break
        end += Character.charCount(cp)
    }
    return end
}

private fun foldCluster(text: String, from: Int, until: Int): String {
    val cp = text.codePointAt(from)
    if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) return " "
    if (until == from + 1 && cp < ASCII_END) return text[from].lowercaseChar().toString()
    val lower = text.substring(from, until).lowercase(Locale.ROOT)
    val bare = buildString {
        for (ch in Normalizer.normalize(lower, Normalizer.Form.NFD)) {
            if (ACCENTS.none { ch.code in it }) append(PLAIN_LETTERS[ch] ?: ch)
        }
    }
    return Normalizer.normalize(bare, Normalizer.Form.NFC)
}
