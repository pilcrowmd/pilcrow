// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.model

enum class ThemeMode {
    DARK,
    AMOLED, // M-92: a true-black page for OLED screens. Persisted by name, like the others.
    LIGHT,
}

/**
 * S8-A116: the theme on screen. With [followSystem] off it is the [chosen] one, as before; on, it is
 * Light while the system is light and the user's [nightTheme] (Dark or AMOLED) while it is dark.
 */
fun effectiveTheme(chosen: ThemeMode, followSystem: Boolean, nightTheme: ThemeMode, systemDark: Boolean): ThemeMode =
    when {
        !followSystem -> chosen
        systemDark -> nightTheme
        else -> ThemeMode.LIGHT
    }
