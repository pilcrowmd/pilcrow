// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.view.View
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.pilcrowmd.R

/** S8-A174: shows the name of a long-pressed View button inside the reader. A tag on its RecyclerView. */
fun interface ButtonNameHandler {
    fun show(button: View)
}

/**
 * A long-press on this icon-only button shows its name (its content description) and does not click it.
 * TalkBack reads the button as before: the long-press is not offered there, as it only repeats the label.
 * Outside a reader (the PDF export) nothing happens.
 */
internal fun View.showNameOnLongPress() {
    setOnLongClickListener { button ->
        val handler = generateSequence(button) { it.parent as? View }
            .firstNotNullOfOrNull { it.getTag(R.id.button_name_handler) as? ButtonNameHandler }
        handler?.show(button)
        true
    }
    ViewCompat.setAccessibilityDelegate(
        this,
        object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isLongClickable = false
                info.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK)
            }
        },
    )
}
