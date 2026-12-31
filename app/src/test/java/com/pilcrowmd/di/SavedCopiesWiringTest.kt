// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.di

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.repository.FileText
import com.pilcrowmd.storage.RecentFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * S8-A210: the app's own container keeps the copies in the folder Android leaves out of every backup, and
 * nowhere else, and its file repository can read them.
 */
@RunWith(RobolectricTestRunner::class)
class SavedCopiesWiringTest {

    @Test
    fun theCopiesAreLeftOutOfTheBackupAndCanBeRead() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val container = DefaultAppContainer(context)
        val note = Uri.parse("content://chat/1/plan.md")
        container.storageManager.addRecent(RecentFile(note, "plan.md", 1L))
        container.savedCopies.keep(note, "plan.md", FileText("a very own text", isUtf8 = true))

        val copy = container.savedCopies.copyOf(note)!!
        assertEquals("a very own text", container.fileRepository.readFile(copy.address).getOrThrow().content)
        // Every file of the app that holds the text, wherever it is.
        val holders = context.dataDir.walk()
            .filter { it.isFile && "a very own text" in it.readText(Charsets.ISO_8859_1) }
            .map { it.parentFile }.toList()
        assertEquals(listOf(File(context.noBackupFilesDir, "saved_copies")), holders)
    }
}
