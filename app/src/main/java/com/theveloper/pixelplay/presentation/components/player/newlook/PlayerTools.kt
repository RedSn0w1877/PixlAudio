package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.player.PlayerOutputKind
import com.theveloper.pixelplay.presentation.components.player.iconPainter
import com.theveloper.pixelplay.presentation.components.player.label
import com.theveloper.pixelplay.presentation.components.player.resolvePlayerOutput
import com.theveloper.pixelplay.presentation.components.player.spokenDescription
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel

/**
 * Sound, output and queue, with the output the music really plays on: this phone's speaker as in
 * the approved picture, any other device with its own icon, and TalkBack says its name.
 *
 * It collects the output itself, so earbuds connecting or a cast route recompose these three
 * buttons only, never the page around them.
 */
@Composable
internal fun PlayerTools(
    playerViewModel: PlayerViewModel,
    isCastConnecting: Boolean,
    isExpanded: Boolean,
    scheme: () -> ColorScheme,
    onSound: () -> Unit,
    onOutput: () -> Unit,
    onQueue: () -> Unit,
) {
    val isCastRemoteActive by playerViewModel.isRemotePlaybackActive.collectAsStateWithLifecycle()
    val castRouteName by playerViewModel.selectedRouteName.collectAsStateWithLifecycle()
    val connectChip by playerViewModel.spotifyConnect.topBarDevice.collectAsStateWithLifecycle()
    val localOutput by playerViewModel.localAudioOutput.collectAsStateWithLifecycle()
    // The route callbacks can miss an Output Switcher move; opening the player reads it again.
    LaunchedEffect(isExpanded) {
        if (isExpanded) playerViewModel.refreshLocalAudioOutput()
    }
    val output = resolvePlayerOutput(isCastConnecting, isCastRemoteActive, castRouteName, connectChip, localOutput)
    ConnectedButtons(
        onSound = onSound,
        onOutput = onOutput,
        onQueue = onQueue,
        scheme = scheme,
        soundName = stringResource(R.string.player_cd_sound),
        outputName = output.spokenDescription(output.label()),
        outputIcon = if (output.kind == PlayerOutputKind.PHONE) {
            painterResource(R.drawable.rounded_speaker_24)
        } else {
            output.iconPainter()
        },
        outputBusy = output.isConnecting,
    )
}
