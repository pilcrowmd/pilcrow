// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** S8-A197 (#58): the picker of Find again on a lost file, and where it opens. */
@RunWith(RobolectricTestRunner::class)
class FileFinderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val lost = file("primary:Docs/old.md")
    private val picked = file("primary:Docs/new.md")
    private val found = mutableListOf<Pair<Uri, Uri>>()

    /** The picker: remembers what it was asked, and answers when told to, as Android's does. */
    private class Picker : ActivityResultRegistry() {
        val asked = mutableListOf<Intent>()
        private var code = 0

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            code = requestCode
            asked += contract.createIntent(androidx.test.core.app.ApplicationProvider.getApplicationContext(), input)
        }

        fun answer(uri: Uri?) = dispatchResult(
            code,
            if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK,
            uri?.let { Intent().setData(it) },
        )
    }

    private val picker = Picker()
    private val restoration = StateRestorationTester(composeRule)
    private lateinit var find: (Uri) -> Unit

    private fun show() {
        val host = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = picker
        }
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides host) {
                find = rememberFileFinder { old, new -> found += old to new }
            }
        }
        composeRule.waitForIdle()
    }

    private fun findAndAnswer(answer: Uri?, between: () -> Unit = {}) {
        composeRule.runOnUiThread { find(lost) }
        between()
        composeRule.runOnUiThread { picker.answer(answer) }
        composeRule.waitForIdle()
    }

    @Test
    fun `it opens in the folder the file was in, and gives the row its file`() {
        show()
        findAndAnswer(picked)

        val start = picker.asked.single().getParcelableExtra<Uri>(DocumentsContract.EXTRA_INITIAL_URI)
        assertEquals(file("primary:Docs"), start)
        assertEquals(listOf(lost to picked), found)
    }

    @Test
    fun `a cancel changes nothing`() {
        show()
        findAndAnswer(null)
        assertEquals(emptyList<Pair<Uri, Uri>>(), found)
    }

    @Test
    fun `the app ended behind the picker - the answer still finds its row`() {
        show()
        findAndAnswer(picked, between = restoration::emulateSavedInstanceStateRestore)
        assertEquals(listOf(lost to picked), found)
    }

    @Test
    fun `the folder to start at, when the ID says it`() {
        assertEquals(file("primary:Docs"), folderToStartAt(lost))
        val tree = DocumentsContract.buildTreeDocumentUri(STORAGE, "primary:Docs")
        val note = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:Docs/sub/s.md")
        assertEquals(file("primary:Docs/sub"), folderToStartAt(note))
        assertEquals("the top of a storage", file("1234-ABCD:"), folderToStartAt(file("1234-ABCD:a.md")))
        assertEquals(file("primary:Download"), folderToStartAt(download("raw:/storage/emulated/0/Download/a.md")))
        assertEquals(file("primary:Download"), folderToStartAt(download("raw:/storage/emulated/10/Download/a.md")))
        assertEquals(file("1234-ABCD:Download"), folderToStartAt(download("raw:/storage/1234-ABCD/Download/a.md")))
    }

    @Test
    fun `no folder when the ID does not say it`() {
        assertNull(folderToStartAt(download("msf:12")))
        assertNull(folderToStartAt(DocumentsContract.buildDocumentUri("com.example.cloud", "a/b.md")))
        assertNull(folderToStartAt(Uri.parse("content://media/external/file/12")))
    }

    private companion object {
        const val STORAGE = "com.android.externalstorage.documents"

        fun file(id: String): Uri = DocumentsContract.buildDocumentUri(STORAGE, id)

        fun download(id: String): Uri =
            DocumentsContract.buildDocumentUri("com.android.providers.downloads.documents", id)
    }
}
