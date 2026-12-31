// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S8-A197 (#58): where a file is below its folder, read from document IDs that are paths. */
class FolderPathsTest {

    @Test
    fun `a path below a folder, subfolders too`() {
        assertEquals("a.md", FolderPaths.below("primary:Notes", "primary:Notes/a.md"))
        assertEquals("sub/a.md", FolderPaths.below("primary:Notes", "primary:Notes/sub/a.md"))
        assertEquals("Notes/a.md", FolderPaths.below("primary:", "primary:Notes/a.md"))
    }

    @Test
    fun `a folder with a longer name, the folder itself and an ID that is no path are not below it`() {
        assertNull(FolderPaths.below("primary:Notes", "primary:Notes2/a.md"))
        assertNull(FolderPaths.below("primary:Notes", "primary:Notes"))
        assertNull(FolderPaths.below("doc=9", "doc=12"))
        assertNull(FolderPaths.below("", "a.md"))
        assertNull("a step out of the folder", FolderPaths.below("primary:Notes", "primary:Notes/../Other/a.md"))
        assertNull(FolderPaths.below("primary:Notes", "primary:Notes/./a.md"))
        assertNull(FolderPaths.below("primary:Notes", "primary:Notes/sub//a.md"))
    }

    @Test
    fun `the same path in another folder`() {
        assertEquals("primary:New/sub/a.md", FolderPaths.inside("primary:New", "sub/a.md"))
        assertEquals("1234-ABCD:sub/a.md", FolderPaths.inside("1234-ABCD:", "sub/a.md"))
    }
}
