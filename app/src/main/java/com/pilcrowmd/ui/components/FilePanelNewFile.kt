// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pilcrowmd.R
import com.pilcrowmd.domain.folders.NewNoteName
import com.pilcrowmd.ui.theme.DISABLED_ACTION_ALPHA
import com.pilcrowmd.ui.theme.mdColors
import com.pilcrowmd.viewmodel.NewNoteState

/**
 * S8-A143 T9: New file here, the name-only dialog of the + inside a folder: [NewFileForm] in a dialog
 * window. While the file is being made the dialog cannot be dismissed: the provider call cannot be
 * taken back, and the note it makes opens when it is done.
 */
@Composable
internal fun NewFileDialog(
    state: NewNoteState,
    onCreate: (String) -> Unit,
    onEdited: () -> Unit,
    onDismiss: () -> Unit,
) {
    val creating = state == NewNoteState.Creating
    Dialog(
        onDismissRequest = { if (!creating) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !creating, dismissOnClickOutside = !creating),
    ) {
        Surface(shape = RoundedCornerShape(28.dp), color = mdColors().secondarySurface) {
            NewFileForm(state = state, onCreate = onCreate, onEdited = onEdited, onDismiss = onDismiss)
        }
    }
}

/**
 * What the New file here dialog holds, apart from its window, so it can be tested on its own (a text
 * field in a dialog window never settles under Robolectric). The name gets `.md` unless it ends in
 * `.md` or `.markdown`; Create stays off for a name that cannot be a note ([NewNoteName]) and while
 * the file is being made. A name already in the folder, or a file the provider would not make as
 * named, is said under the field and the dialog stays; typing clears it.
 */
@Composable
internal fun NewFileForm(state: NewNoteState, onCreate: (String) -> Unit, onEdited: () -> Unit, onDismiss: () -> Unit) {
    val c = mdColors()
    var name by rememberSaveable { mutableStateOf("") }
    val creating = state == NewNoteState.Creating
    val problem = when (state) {
        NewNoteState.NameTaken -> stringResource(R.string.file_panel_new_file_taken)
        NewNoteState.Failed -> stringResource(R.string.file_panel_new_file_failed)
        else -> null
    }
    val canCreate = !creating && NewNoteName.fileName(name) != null
    Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
        Text(
            text = stringResource(R.string.file_panel_new_file_here),
            color = c.primaryText,
            fontSize = 22.sp,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                if (problem != null) onEdited()
            },
            label = { Text(stringResource(R.string.file_panel_new_file_name)) },
            suffix = { if (NewNoteName.fileName(name)?.let { it != name.trim() } == true) Text(NewNoteName.EXTENSION) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (canCreate) onCreate(name) }),
            enabled = !creating,
            isError = problem != null,
            supportingText = problem?.let { { Text(it) } },
            colors = newFileFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .semantics { if (problem != null) error(problem) },
        )
        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, enabled = !creating) {
                Text(stringResource(R.string.file_panel_cancel), color = if (creating) c.secondaryText else c.accent)
            }
            TextButton(onClick = { onCreate(name) }, enabled = canCreate) {
                Text(
                    stringResource(R.string.file_panel_new_file_create),
                    color = if (canCreate) c.accent else c.secondaryText,
                )
            }
        }
    }
}

/** The name field's colours, every state from the tokens: an unset slot falls back to Material's light scheme. */
@Composable
internal fun newFileFieldColors(): TextFieldColors {
    val c = mdColors()
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.primaryText,
        unfocusedTextColor = c.primaryText,
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.border,
        focusedLabelColor = c.accent,
        unfocusedLabelColor = c.secondaryText,
        cursorColor = c.accent,
        errorTextColor = c.primaryText,
        errorCursorColor = c.error,
        errorSuffixColor = c.secondaryText,
        disabledTextColor = c.primaryText.copy(alpha = DISABLED_ACTION_ALPHA),
        disabledBorderColor = c.border.copy(alpha = DISABLED_ACTION_ALPHA),
        disabledLabelColor = c.secondaryText.copy(alpha = DISABLED_ACTION_ALPHA),
        disabledSuffixColor = c.secondaryText.copy(alpha = DISABLED_ACTION_ALPHA),
        errorBorderColor = c.error,
        errorLabelColor = c.error,
        errorSupportingTextColor = c.error,
        focusedSuffixColor = c.secondaryText,
        unfocusedSuffixColor = c.secondaryText,
    )
}
