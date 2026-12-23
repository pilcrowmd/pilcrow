// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

/** S8-A171 (#49): the "PDF margins" setting. Persisted by name, like [PdfColors]. */
enum class PdfMargins {
    NORMAL, // The default: the margins every version before 1.1.8 printed.
    NARROW, // About half of them, on all four sides.
}
