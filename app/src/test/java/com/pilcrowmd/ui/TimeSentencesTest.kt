// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.folders.Ago
import com.pilcrowmd.domain.folders.Mark
import com.pilcrowmd.ui.components.favoriteSecondLine
import com.pilcrowmd.ui.components.noteDescription
import com.pilcrowmd.ui.components.recentSecondLine
import com.pilcrowmd.ui.components.whenText
import com.pilcrowmd.ui.screen.DraftDialogInfo
import com.pilcrowmd.ui.screen.DraftRecoveryDialog
import com.pilcrowmd.ui.screen.draftTime
import com.pilcrowmd.viewmodel.FileRowUi
import com.pilcrowmd.viewmodel.PanelFavoriteRow
import com.pilcrowmd.viewmodel.PanelRecentRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.Locale
import java.util.TimeZone

/**
 * S8-A195 (F-30): every sentence built around a time or a date, as the user meets it, in each language
 * of the app. The counts 1, 2, 5 and 21 are the ones Polish and Ukrainian count differently. The
 * expected sentences are whole, in `src/test/resources/time-sentences/<language>.txt`, so a person who
 * reads the language can check them there.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class TimeSentencesTest(private val language: String) {

    /** Before the Compose rule starts its activity, so the activity and its dialogs have the language. */
    @get:Rule(order = 0)
    val inLanguage = object : ExternalResource() {
        private val savedLocale = Locale.getDefault()
        private val savedZone = TimeZone.getDefault()

        override fun before() {
            RuntimeEnvironment.setQualifiers("+$language")
            Locale.setDefault(ApplicationProvider.getApplicationContext<android.content.Context>().locale())
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            SystemClock.setCurrentTimeMillis(NOW)
        }

        override fun after() {
            Locale.setDefault(savedLocale)
            TimeZone.setDefault(savedZone)
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val file = Uri.parse("content://test/a.md")
    private var draft by mutableStateOf<DraftDialogInfo?>(null)

    @Test
    fun `every sentence with a time reads right`() {
        val lines = mutableListOf<String>()
        compose.setContent {
            if (lines.isEmpty()) {
                fileMarks(lines)
                panelRows(lines)
            }
            draft?.let { DraftRecoveryDialog(it, onRestore = {}, onSaveCopy = {}, onDiscard = {}) }
        }
        compose.waitForIdle()
        lines += ""
        lines += draftSentences()

        val expected = File("src/test/resources/time-sentences/$language.txt").readText().trim()
        // Unicode writes "2:32 PM" and "7 min" with special spaces; the files hold plain ones.
        assertEquals(expected, lines.joinToString("\n").replace(' ', ' ').replace(' ', ' ').trim())
    }

    /** My folders: the line under a new or changed note, and the row as TalkBack says it. */
    @Composable
    private fun fileMarks(lines: MutableList<String>) {
        for (mark in listOf(Mark.NEW, Mark.UPDATED)) {
            for (unit in listOf<(Long) -> Ago>(Ago::Minutes, Ago::Hours, Ago::Days)) {
                for (count in COUNTS) {
                    val note = FileRowUi.Note("id", "a.md", 0, mark, unit(count))
                    lines += "${whenText(mark, unit(count))} | ${noteDescription(note)}"
                }
            }
        }
    }

    /** The file panel: a file opened, edited or added some time ago, or on a date once a week has passed. */
    @Composable
    private fun panelRows(lines: MutableList<String>) {
        lines += ""
        for (ago in listOf(5 * MINUTE, 2 * HOUR, DAY, 2 * DAY, 5 * DAY, 20 * DAY)) {
            val time = NOW - ago
            val recent = PanelRecentRow(file, "a.md", null, time, true)
            val edited = PanelFavoriteRow(file, "a.md", "Work", time, time, available = true, missing = false)
            val added = edited.copy(folder = null, lastModified = null)
            lines += listOf(
                recentSecondLine(recent, NOW),
                recentSecondLine(recent.copy(folder = "Work"), NOW),
                favoriteSecondLine(edited.copy(folder = null), null, NOW),
                favoriteSecondLine(edited, null, NOW),
                favoriteSecondLine(added, null, NOW),
            ).joinToString(" | ")
        }
    }

    /** The question about kept edits: kept today, just after one o'clock, at eleven, and last week. */
    private fun draftSentences(): List<String> = buildList {
        for (diskChanged in listOf(false, true)) {
            for (savedAt in listOf(NOW, NOW - 13 * HOUR, NOW - 3 * HOUR, NOW - 7 * DAY)) {
                val time = draftTime(ApplicationProvider.getApplicationContext(), savedAt)
                draft = DraftDialogInfo("a.md", time, diskChanged)
                compose.waitForIdle()
                val body = compose.onNode(hasText(time, substring = true)).fetchSemanticsNode()
                add(body.config[SemanticsProperties.Text].joinToString(""))
            }
        }
    }

    private fun android.content.Context.locale(): Locale = resources.configuration.locales[0]

    companion object {
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR
        private const val NOW = 1_798_034_700_000L // 23 December 2026, 14:05 UTC
        private val COUNTS = listOf(1L, 2L, 5L, 21L)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "de", "es", "fr", "hi", "it", "pl", "uk", "zh-rCN")
    }
}
