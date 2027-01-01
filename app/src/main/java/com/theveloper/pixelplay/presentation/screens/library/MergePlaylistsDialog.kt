package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/** Makes one playlist out of the chosen ones, and asks for its name. */
@Composable
internal fun MergePlaylistsDialog(ids: List<String>, playlists: PlaylistViewModel, onDismiss: () -> Unit, onMerged: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AdaptiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.merge_playlists_dialog_title)) },
        text = {
            Column {
                Text(stringResource(R.string.merge_playlists_dialog_prompt))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.merge_playlists_dialog_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.merge_playlists_dialog_body, ids.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotEmpty()) {
                        playlists.mergePlaylistsIntoOne(ids, name)
                        onMerged()
                    }
                },
            ) { Text(stringResource(R.string.common_merge)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
    )
}
