// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.debug

import com.pilcrowmd.repository.FileRepository
import com.pilcrowmd.repository.LocalFileRepository
import com.pilcrowmd.repository.SaveReportingFileRepository
import com.pilcrowmd.repository.SavedCopyFileRepository

/**
 * DEBUG-ONLY. The repository that owns the save journal. Since M-162b the container hands out a
 * [SaveReportingFileRepository] around it (and since S8-A210 a [SavedCopyFileRepository] around that), and the hooks' plain cast found nothing and did nothing (S8-A170).
 */
internal fun FileRepository.journalOwner(): LocalFileRepository? = this as? LocalFileRepository
    ?: (this as? SaveReportingFileRepository)?.inner?.journalOwner()
    ?: (this as? SavedCopyFileRepository)?.inner?.journalOwner()
