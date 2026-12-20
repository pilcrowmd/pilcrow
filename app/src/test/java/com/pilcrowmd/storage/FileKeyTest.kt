// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A147: one key per file, whether the picker or My folders handed out its URI. */
@RunWith(RobolectricTestRunner::class)
class FileKeyTest {

    private val picker = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ANotes%2Fa.md")
    private val inFolder = Uri.parse(
        "content://com.android.externalstorage.documents/tree/primary%3ANotes/document/primary%3ANotes%2Fa.md",
    )

    @Test
    fun `a picker URI and a My folders URI of the same file have one key`() {
        assertEquals(fileKey(picker), fileKey(inFolder))
        assertTrue(inFolder in FavoriteSet(listOf(picker)))
        assertTrue(picker in FavoriteSet(listOf(inFolder)))
    }

    @Test
    fun `another file, or the same id at another provider, is another key`() {
        val other = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ANotes%2Fb.md")
        val otherProvider = Uri.parse("content://com.example.docs/document/primary%3ANotes%2Fa.md")
        assertNotEquals(fileKey(picker), fileKey(other))
        assertNotEquals(fileKey(picker), fileKey(otherProvider))
        assertFalse(other in FavoriteSet(listOf(picker)))
    }

    @Test
    fun `a URI that is not a document is its own key`() {
        val tree = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ANotes")
        val media = Uri.parse("content://media/external/file/12")
        // Shaped like a document URI (first segment "document"), so only the content: check keeps it out.
        val file = Uri.parse("file:///document/a.md")
        listOf(tree, media, file).forEach { assertEquals(it.toString(), fileKey(it)) }
    }

    @Test
    fun `a media provider URI names its media store row, any other URI none`() {
        // S8-A149: the shape the emulator's picker handed out for /sdcard/Documents/PanelTest/a.md.
        val media = Uri.parse("content://com.android.providers.media.documents/document/document%3A112")
        assertEquals(mediaRowKey(112), mediaKey(media))
        assertEquals(null, mediaKey(picker))
        assertEquals(null, mediaKey(Uri.parse("content://com.android.providers.media.documents/root/documents")))
        val negative = Uri.parse("content://com.android.providers.media.documents/document/document%3A-1")
        assertEquals(null, mediaKey(negative))
    }

    @Test
    fun `a favorite's aliases match the other provider's URI, and say which URI it was starred under`() {
        val media = Uri.parse("content://com.android.providers.media.documents/document/document%3A112")
        val starred = FavoriteSet(listOf(media)) { setOf(fileKey(inFolder)) }
        assertTrue(inFolder in starred)
        assertEquals(listOf(media), starred.starredAs(inFolder))
        assertFalse(inFolder in FavoriteSet(listOf(media)))
    }
}
