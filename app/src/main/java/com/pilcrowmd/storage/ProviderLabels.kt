// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.storage

import android.content.pm.PackageManager

/**
 * S8-A152: the name of the app behind a document provider ("Downloads", "Drive"), for a file-panel
 * row whose URI does not name its folder. A Binder call: call it off the main thread.
 */
fun interface ProviderLabels {
    fun labelOf(authority: String): String?

    companion object {
        val NONE = ProviderLabels { null }
    }
}

/** [ProviderLabels] from the package manager: the provider's own label, else its app's. */
class PackageManagerProviderLabels(private val pm: PackageManager) : ProviderLabels {
    override fun labelOf(authority: String): String? = runCatching {
        val info = pm.resolveContentProvider(authority, 0) ?: return null
        info.loadLabel(pm).toString().trim().ifEmpty { null }
    }.getOrNull()
}
