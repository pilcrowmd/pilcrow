// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors

/**
 * The dialog of a Settings card with a few fixed choices (PDF colors, PDF margins, Start tab), built like
 * [LanguageDialog]: choosing a row reports it and closes. [choices] pairs each value with its label.
 */
@Composable
internal fun <T> ChoiceDialog(
    title: String,
    choices: List<Pair<T, Int>>,
    selected: T,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = mdColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.secondarySurface,
        titleContentColor = c.primaryText,
        textContentColor = c.secondaryText,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                choices.forEach { (choice, labelRes) ->
                    val isSelected = choice == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = isSelected, role = Role.RadioButton) {
                                onSelected(choice)
                                onDismiss()
                            },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = c.accent,
                                unselectedColor = c.secondaryText,
                            ),
                        )
                        Text(text = stringResource(labelRes), color = c.primaryText)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_language_cancel), color = c.primaryText)
            }
        },
    )
}
