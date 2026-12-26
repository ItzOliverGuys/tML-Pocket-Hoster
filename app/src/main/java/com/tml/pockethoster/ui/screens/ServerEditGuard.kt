package com.tml.pockethoster.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.tml.pockethoster.R

/** Use the same policy for the system gesture, toolbar and Cancel. Keep the handler registered
 * during writes so a parent handler can't close the entire server. */
@Composable
internal fun guardedServerExit(dirty: Boolean, saving: Boolean, onExit: () -> Unit): () -> Unit {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (!saving) {
            if (dirty) confirm = true else onExit()
        }
    }
    BackHandler(onBack = leave)
    if (confirm && !saving) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.guard_discard_changes)) },
        text = { Text(stringResource(R.string.guard_your_changes_to_this_server_have)) },
        confirmButton = { TextButton(onClick = { confirm = false; onExit() }) { Text(stringResource(R.string.editor_discard)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.editor_keep_editing)) } },
    )
    return leave
}
