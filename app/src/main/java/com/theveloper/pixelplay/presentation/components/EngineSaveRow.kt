package com.theveloper.pixelplay.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R

/**
 * The line under a Recently Played row of a track from outside the library (docs/brain-spec.md, 7.2): a
 * "Save" that imports it for good, through the same importer Like uses. Without it a listener cannot keep
 * the song autoplay just played them.
 */
@Composable
fun EngineSaveRow(onSave: () -> Unit, modifier: Modifier = Modifier) {
    var saved by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().padding(end = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = {
                saved = true
                onSave()
            },
            enabled = !saved,
        ) {
            Text(stringResource(if (saved) R.string.brain_mix_saved else R.string.brain_recent_save))
        }
    }
}
