package com.theveloper.pixelplay.presentation.social

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyDuplicatePlayerService
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.BadgeTone
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge

/**
 * "Hide Spotify's duplicate player". The switch is Android's own (notification access), so this row
 * opens that screen, both to turn it on and off, and reads the answer on the way back.
 */
@Composable
fun SpotifyDuplicateRow(shape: Shape, tone: BadgeTone) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(SpotifyDuplicatePlayerService.isOn(context)) }
    LifecycleResumeEffect(Unit) {
        on = SpotifyDuplicatePlayerService.isOn(context)
        onPauseOrDispose { }
    }
    RedesignGroupedRow(
        title = "Hide Spotify's duplicate player",
        subtitle = if (on) "One player on your lock screen while you share."
        else "Android asks for notification access. Only Spotify's copy of your song is touched.",
        shape = shape,
        leading = { ShapeBadge(rememberVectorPainter(Icons.Rounded.VisibilityOff), BadgeShape.Cookie6, tone.container, tone.content) },
        trailing = { Switch(checked = on, onCheckedChange = { SpotifyDuplicatePlayerService.openSettings(context) }) },
        onClick = { SpotifyDuplicatePlayerService.openSettings(context) },
        minHeight = 72.dp,
    )
}
