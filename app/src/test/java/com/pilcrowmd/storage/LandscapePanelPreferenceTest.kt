// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.usecase.ParseMarkdownHeadingsUseCase
import com.pilcrowmd.domain.usecase.SearchMarkdownUseCase
import com.pilcrowmd.viewmodel.MarkdownViewModel
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** S8-A214: the Files button's choice on a tablet held sideways: shown until changed, kept by a new process. */
@RunWith(RobolectricTestRunner::class)
class LandscapePanelPreferenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file by lazy { tempFolder.newFile("s8_a214.preferences_pb") }

    /** Runs [block] on a store of its own over the same file, closed after: one run of the app. */
    private fun run(block: suspend (LocalStorageManager) -> Unit) = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        block(LocalStorageManager(context, store))
        job.cancelAndJoin()
    }

    @Test
    fun `the panel shows until the user hides it, and the choice survives a restart`() {
        run { assertTrue("the default", it.landscapePanelShown.first()) }
        run { it.setLandscapePanelShown(false) }
        run { assertFalse(it.landscapePanelShown.first()) }
    }

    /** Two quick taps end where they began: the write never comes here, so only the tap itself can answer. */
    @Test
    fun `a tap counts before it is stored`() = run { stored ->
        val slow = object : StorageManager by stored {
            override suspend fun setLandscapePanelShown(shown: Boolean) = CompletableDeferred<Unit>().await()
        }
        val parse = ParseMarkdownHeadingsUseCase()
        val vm = MarkdownViewModel(
            repository = mockk(relaxed = true),
            storage = slow,
            parseHeadingsUseCase = parse,
            searchUseCase = SearchMarkdownUseCase(parse),
            pdfExporter = mockk(relaxed = true),
            appInfo = mockk(relaxed = true),
        )
        for (tapped in listOf(false, true)) {
            vm.setLandscapePanelShown(tapped)
            // The ViewModel works on the main thread, which is this one: let it run instead of suspending here.
            val deadline = System.currentTimeMillis() + WAIT_MS
            while (vm.landscapePanelShown.value != tapped && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(POLL_MS)
            }
            assertEquals(tapped, vm.landscapePanelShown.value)
        }

        // Stored is still "shown". A rotation right after the tap must not wait for the two to agree.
        vm.setLandscapePanelShown(false)
        val ready = CoroutineScope(Dispatchers.Main.immediate).launch { vm.awaitAppearance() }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!ready.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
        val completed = ready.isCompleted
        ready.cancel()
        assertTrue("the start waits for the store", completed)
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
