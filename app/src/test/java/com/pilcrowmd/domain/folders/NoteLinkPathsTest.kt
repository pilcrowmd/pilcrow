// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** M-160, K9: which links without a scheme look like a web address, and which hold a path at all. */
class NoteLinkPathsTest {

    @Test
    fun a_host_with_a_path_or_www_looks_like_a_web_address() {
        val links = listOf(
            "example.com/page",
            "docs.example.org/a/b.html",
            "Example.COM/x?y=a.md",
            "<v1.2/notes.txt>",
            "www.example.com",
            "WWW.Example.com/page.md",
        )
        for (link in links) assertTrue(link, NoteLinkPaths.looksLikeWeb(link))
    }

    @Test
    fun notes_files_and_relative_paths_do_not_whatever_dots_are_in_their_names() {
        val links = listOf(
            "plan.md",
            "Note 2.md",
            "sub/Note.md",
            "my.folder/Note.md#top",
            "my.folder/Note.Markdown?x=1",
            "projects/img.png",
            "photo.png",
            "example.com",
            "./a.b/c",
            "../a.b/c",
            "/a.b/c",
        )
        for (link in links) assertFalse(link, NoteLinkPaths.looksLikeWeb(link))
    }

    @Test
    fun a_link_with_no_path_is_told_apart() {
        for (link in listOf("?q=1", "#top", "", "  ")) assertFalse(link, NoteLinkPaths.hasPath(link))
        for (link in listOf("plan.md", "/index.md#top", "a?x=1", "<Note 2.md>", "example.com/page")) {
            assertTrue(link, NoteLinkPaths.hasPath(link))
        }
    }
}
