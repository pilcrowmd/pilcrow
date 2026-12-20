// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/**
 * S8-A158: Classic (Source Serif 4) is the default reading font and the only PDF font, so the
 * bundled files themselves must carry the letters of the languages the app ships. Read straight
 * from each file's `cmap` table, not through Paint.hasGlyph, because Android adds the system
 * fallback fonts to a custom typeface and would answer yes for a letter the file does not have.
 */
class ClassicFontGlyphsTest {

    private val files = listOf(
        File("src/main/res/font/source_serif_4_regular.ttf"),
        File("src/main/res/font/source_serif_4_bold.ttf"),
    )

    private val required = mapOf(
        "Polish" to "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ",
        "Ukrainian" to "єіїґЄІЇҐ",
        "Cyrillic" to "абвгдежзийклмнопрстуфхцчшщъыьэюяАБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ",
        "German" to "äöüßÄÖÜ",
        "French/Spanish/Italian" to "éèêëàâçîïôùûœñ¿¡áíúìòÉÈÇÑ",
        "Greek" to "αβγδπσωΩ",
        "Maths" to "∑∫√≤≥∞→",
    )

    @Test
    fun `both Classic files carry Polish, Ukrainian, Cyrillic, Western European, Greek and maths glyphs`() {
        for (file in files) {
            val cmap = codePoints(file.readBytes())
            val missing = required.mapValues { (_, letters) ->
                letters.codePoints().toArray().filter { it !in cmap }.joinToString("") { Character.toString(it) }
            }.filterValues { it.isNotEmpty() }
            assertTrue("${file.name} lacks glyphs: $missing", missing.isEmpty())
        }
    }

    /** Every code point a TrueType file maps, from its Unicode format 4 and format 12 cmap subtables. */
    private fun codePoints(bytes: ByteArray): Set<Int> {
        val buf = ByteBuffer.wrap(bytes)
        val numTables = buf.getShort(4).toInt() and 0xFFFF
        val cmapOffset = (0 until numTables).map { 12 + it * 16 }
            .first { String(bytes, it, 4, Charsets.US_ASCII) == "cmap" }
            .let { buf.getInt(it + 8) }
        val subtables = buf.getShort(cmapOffset + 2).toInt() and 0xFFFF
        val out = HashSet<Int>()
        for (i in 0 until subtables) {
            val record = cmapOffset + 4 + i * 8
            if (!isUnicode(buf.getShort(record).toInt(), buf.getShort(record + 2).toInt())) continue
            val at = cmapOffset + buf.getInt(record + 4)
            when (buf.getShort(at).toInt() and 0xFFFF) {
                4 -> readFormat4(buf, at, out)
                12 -> readFormat12(buf, at, out)
            }
        }
        return out
    }

    /** Unicode platform, or Windows BMP (1) and full repertoire (10); not Symbol or legacy code pages. */
    private fun isUnicode(platform: Int, encoding: Int) =
        platform == 0 || (platform == 3 && (encoding == 1 || encoding == 10))

    private fun readFormat4(buf: ByteBuffer, at: Int, out: MutableSet<Int>) {
        val segCount = (buf.getShort(at + 6).toInt() and 0xFFFF) / 2
        val ends = at + 14
        val starts = ends + segCount * 2 + 2
        val deltas = starts + segCount * 2
        val rangeOffsets = deltas + segCount * 2
        for (s in 0 until segCount) {
            val end = buf.getShort(ends + s * 2).toInt() and 0xFFFF
            val start = buf.getShort(starts + s * 2).toInt() and 0xFFFF
            val delta = buf.getShort(deltas + s * 2).toInt()
            val rangeOffsetAt = rangeOffsets + s * 2
            for (c in start..end) {
                if (c != 0xFFFF && format4Glyph(buf, rangeOffsetAt, c - start, c, delta) != 0) out += c
            }
        }
    }

    /** The glyph a format 4 segment gives code point [c], 0 for none ([index] is c minus the segment start). */
    private fun format4Glyph(buf: ByteBuffer, rangeOffsetAt: Int, index: Int, c: Int, delta: Int): Int {
        val rangeOffset = buf.getShort(rangeOffsetAt).toInt() and 0xFFFF
        if (rangeOffset == 0) return (c + delta) and 0xFFFF
        val g = buf.getShort(rangeOffsetAt + rangeOffset + index * 2).toInt() and 0xFFFF
        return if (g == 0) 0 else (g + delta) and 0xFFFF
    }

    private fun readFormat12(buf: ByteBuffer, at: Int, out: MutableSet<Int>) {
        val groups = buf.getInt(at + 12)
        for (g in 0 until groups) {
            val base = at + 16 + g * 12
            val start = buf.getInt(base)
            val end = buf.getInt(base + 4)
            val firstGlyph = buf.getInt(base + 8)
            for (c in start..end) if (firstGlyph + (c - start) != 0) out += c
        }
    }
}
