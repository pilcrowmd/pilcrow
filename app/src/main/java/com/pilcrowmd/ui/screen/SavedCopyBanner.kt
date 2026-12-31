// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.screen

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pilcrowmd.R

/**
 * S8-A210: the open note is the app's own copy of one another app lent, from [savedAt]. Nobody may take it for
 * the original, so unlike the read-only notice it cannot be closed. A tap saves a copy, as on the other notices.
 */
@Composable
internal fun SavedCopyBanner(savedAt: Long, enabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val date = remember(context, savedAt) {
        DateUtils.formatDateTime(context, savedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }
    TransientBanner(
        text = stringResource(R.string.main_banner_saved_copy, date),
        enabled = enabled,
        onClick = onClick,
        onClickLabel = stringResource(R.string.main_action_save_a_copy),
    )
}
