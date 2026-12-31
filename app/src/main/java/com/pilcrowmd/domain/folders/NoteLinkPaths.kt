// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import java.util.Locale

/** M-160: how a link written without a scheme reads. [NoteLinkResolver] decides where it goes. */
object NoteLinkPaths {
    /**
     * Trimmed, and K4's one pair of `<...>` removed. A K16 title is never stripped here: the parser
     * and [BareNoteLinks] already drop it, so a destination like `Plan 'v2'` stays whole.
     */
    fun clean(destination: String): String = destination.trim().removeSurrounding("<", ">")

    /** True when [destination] names anything at all: not `?q=1` or `#top`, which hold no path. */
    fun hasPath(destination: String): Boolean = pathOf(destination).isNotEmpty()

    /**
     * True for what looks like a web address (K9): `www.` first, or a first segment with a dot followed
     * by a path that does not end in `.md` or `.markdown` (`example.com/page`). A single name
     * (`photo.png`, `example.com`) is a note or file name.
     */
    fun looksLikeWeb(destination: String): Boolean =
        clean(destination).startsWith("www.", ignoreCase = true) || isHostWithPath(pathOf(destination))

    private fun pathOf(destination: String) = clean(destination).substringBefore('#').substringBefore('?')

    private fun isHostWithPath(path: String): Boolean {
        if ('/' !in path || path.startsWith("/")) return false
        val lower = path.lowercase(Locale.ROOT)
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) return false
        val first = path.substringBefore('/')
        return '.' in first && !first.startsWith(".")
    }
}
