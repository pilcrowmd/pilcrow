// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

/** A formula node whose signs are plain escaped brackets to every other Markdown reader (S8-A181). */
interface EscapedBrackets {
    /** The formula as those readers show it: `(x)` for `\(x\)`. */
    val asText: String
}
