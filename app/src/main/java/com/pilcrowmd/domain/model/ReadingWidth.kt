// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

/** S8-A159: the "Reading width" setting, the tablet reader's text column. Persisted by name, like [PdfColors]. */
enum class ReadingWidth {
    NARROW, // About the 65-character column of 1.1.6 at the default text size.
    MEDIUM, // The default.
    WIDE, // No cap: the whole pane, with only the page margin.
}
