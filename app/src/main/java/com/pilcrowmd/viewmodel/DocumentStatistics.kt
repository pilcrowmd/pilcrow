// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.viewmodel

import com.pilcrowmd.domain.model.DocumentStats
import com.pilcrowmd.domain.model.RenderMode
import com.pilcrowmd.domain.usecase.CountDocumentStatsUseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Statistics dialog for [documentId] (issue #51). [stats] is null while the count runs; [counting]
 * turns true once it has run for [COUNTING_NOTICE_MS], so a large file says "Counting…" and a small
 * one opens with its numbers, without a flash.
 */
data class StatisticsDialogState(
    val documentId: DocumentId,
    val stats: DocumentStats? = null,
    val counting: Boolean = false,
)

/**
 * Runs the Statistics count for the ViewModel: once per request, off the main thread on
 * [cpuDispatcher], never while typing. Dismissing stops the count.
 */
internal class DocumentStatistics(
    private val scope: CoroutineScope,
    private val cpuDispatcher: CoroutineDispatcher,
    private val counter: CountDocumentStatsUseCase,
) {
    private val _state = MutableStateFlow<StatisticsDialogState?>(null)
    val state: StateFlow<StatisticsDialogState?> = _state.asStateFlow()
    private var job: Job? = null

    /** Counts [content] as Read mode shows it in [renderMode]; the text is this moment's, unsaved edits included. */
    fun show(documentId: DocumentId, content: String, renderMode: RenderMode) {
        job?.cancel()
        _state.value = StatisticsDialogState(documentId)
        job = scope.launch {
            val notice = launch {
                delay(COUNTING_NOTICE_MS)
                _state.update { it?.copy(counting = true) }
            }
            val stats = withContext(cpuDispatcher) { counter.count(content, renderMode) { isActive } }
            notice.cancel()
            if (stats != null) _state.value = StatisticsDialogState(documentId, stats)
        }
    }

    /** The open document is now [id]: a dialog opened on another one closes and its count stops. */
    fun onDocument(id: DocumentId?) {
        val shown = _state.value ?: return
        if (shown.documentId != id) dismiss()
    }

    /** Closes the dialog and stops a count still running. */
    fun dismiss() {
        job?.cancel()
        job = null
        _state.value = null
    }

    companion object {
        const val COUNTING_NOTICE_MS = 300L
    }
}
