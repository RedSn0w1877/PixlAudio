package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText

/** What was taken out of the queue last. [visible] for a few seconds. */
@Immutable
internal data class QueueRemoved(val visible: Boolean = false, val title: String = "", val count: Int = 0)

/** "Espresso removed" with Undo, for a few seconds at the bottom of the queue. */
@Composable
internal fun QueueUndoBar(removed: QueueRemoved, onUndo: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    // The words are kept while the bar fades out: by then nothing is removed any more.
    var words by remember { mutableStateOf(removed) }
    if (removed.visible) words = removed
    AnimatedVisibility(
        visible = removed.visible,
        modifier = modifier,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
    ) {
        PageTheme(colors) {
            val scheme = MaterialTheme.colorScheme
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.inverseSurface,
                shadowElevation = 6.dp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (words.count > 1) {
                        Text(
                            text = pluralStringResource(R.plurals.queue_songs_removed, words.count, words.count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.inverseOnSurface,
                        )
                    } else {
                        Text(
                            text = words.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.inverseOnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.queue_song_removed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.inverseOnSurface,
                        )
                    }
                    TextButton(onClick = onUndo) {
                        Text(stringResource(R.string.common_undo), color = undoInk(scheme, LocalHighContrastText.current), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Material's own colour for it is a little too pale for whoever asked for high contrast text. */
internal fun undoInk(scheme: ColorScheme, highContrastText: Boolean): Color =
    if (highContrastText) scheme.inverseOnSurface else scheme.inversePrimary
