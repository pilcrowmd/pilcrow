// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

/**
 * S8-A171: the "Start tab" setting, the file panel tab a fresh start of the app opens. Persisted by name,
 * like [PdfColors]; the names are those of the panel's own tabs (`FilePanelTab`), which a test holds.
 */
enum class StartTab {
    RECENT, // The default: the tab every version before 1.1.8 started on.
    FAVORITES,
    MY_FOLDERS,
}
