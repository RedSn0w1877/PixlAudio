package com.theveloper.pixelplay.presentation.components.player

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.spotify.connect.SpotifyDeviceKind
import com.theveloper.pixelplay.presentation.components.spotifyDeviceIcon
import com.theveloper.pixelplay.presentation.viewmodel.AudioOutputCategory
import com.theveloper.pixelplay.presentation.viewmodel.LocalAudioOutput
import com.theveloper.pixelplay.presentation.viewmodel.SpotifyConnectChip

/*
 * Where the music plays, for the player's output button (newlook/PlayerTools): the icon shows the
 * kind of device and TalkBack says its name, or what kind of output it is when the system gives none.
 */

internal enum class PlayerOutputKind { PHONE, BLUETOOTH, WIRED, USB, DIGITAL, OTHER, CAST, SPOTIFY_CONNECT }

@Immutable
internal data class PlayerOutputUi(
    val kind: PlayerOutputKind,
    /** The device's own name; null when there is none (the label then falls back to the kind). */
    val name: String?,
    /** It plays on another device. */
    val isRemote: Boolean = false,
    /** A Cast route or a Connect session is starting ("Connecting…" and a ring). */
    val isConnecting: Boolean = false,
    /** The Connect device's type, for its icon. */
    val connectKind: SpotifyDeviceKind? = null,
)

/**
 * One output for the button, from what plays where. Cast connecting first (it is the user's latest
 * action), then a Connect device before a Cast route (the precedence the pill had before), then
 * where this phone routes its audio.
 */
internal fun resolvePlayerOutput(
    isCastConnecting: Boolean,
    isCastRemoteActive: Boolean,
    castRouteName: String?,
    connect: SpotifyConnectChip?,
    local: LocalAudioOutput,
): PlayerOutputUi = when {
    isCastConnecting -> PlayerOutputUi(PlayerOutputKind.CAST, name = null, isConnecting = true)
    connect != null -> PlayerOutputUi(
        kind = PlayerOutputKind.SPOTIFY_CONNECT,
        name = connect.name,
        isRemote = !connect.connecting,
        isConnecting = connect.connecting,
        connectKind = connect.kind,
    )
    isCastRemoteActive -> PlayerOutputUi(
        PlayerOutputKind.CAST,
        name = castRouteName?.takeIf { it.isNotBlank() },
        isRemote = true,
    )
    else -> when (local.category) {
        AudioOutputCategory.BuiltIn -> PlayerOutputUi(PlayerOutputKind.PHONE, name = null)
        AudioOutputCategory.Bluetooth -> PlayerOutputUi(PlayerOutputKind.BLUETOOTH, local.name)
        AudioOutputCategory.Usb -> PlayerOutputUi(PlayerOutputKind.USB, local.name)
        AudioOutputCategory.Wired -> PlayerOutputUi(PlayerOutputKind.WIRED, local.name)
        AudioOutputCategory.Cast -> PlayerOutputUi(PlayerOutputKind.DIGITAL, local.name)
        AudioOutputCategory.Other -> PlayerOutputUi(PlayerOutputKind.OTHER, local.name)
    }
}

/** The output's name: null on the phone speaker, "Connecting…" while starting. */
@Composable
internal fun PlayerOutputUi.label(): String? = when {
    kind == PlayerOutputKind.PHONE -> null
    isConnecting -> stringResource(R.string.player_connecting)
    else -> name ?: stringResource(
        when (kind) {
            PlayerOutputKind.BLUETOOTH -> R.string.settings_devcaps_output_bluetooth
            PlayerOutputKind.USB -> R.string.settings_devcaps_output_usb
            PlayerOutputKind.WIRED -> R.string.settings_devcaps_output_wired
            PlayerOutputKind.DIGITAL -> R.string.settings_devcaps_output_digital
            PlayerOutputKind.CAST, PlayerOutputKind.SPOTIFY_CONNECT -> R.string.player_cd_cast
            PlayerOutputKind.OTHER, PlayerOutputKind.PHONE -> R.string.settings_devcaps_output_other
        }
    )
}

/** What TalkBack reads for the output button ("Playing on <device>" / "Playing on this phone"). */
@Composable
internal fun PlayerOutputUi.spokenDescription(label: String?): String = when {
    kind == PlayerOutputKind.PHONE || label == null -> stringResource(R.string.player_cd_output_this_phone)
    isConnecting -> name?.let { stringResource(R.string.player_cd_output_connecting_to, it) }
        ?: stringResource(R.string.player_connecting)
    else -> stringResource(R.string.player_cd_output_playing_on, label)
}

@DrawableRes
private fun iconResFor(kind: PlayerOutputKind): Int = when (kind) {
    PlayerOutputKind.PHONE -> R.drawable.rounded_mobile_speaker_24
    PlayerOutputKind.BLUETOOTH -> R.drawable.rounded_bluetooth_24
    PlayerOutputKind.WIRED, PlayerOutputKind.USB -> R.drawable.rounded_headphones_24
    PlayerOutputKind.DIGITAL -> R.drawable.rounded_tv_24
    PlayerOutputKind.OTHER -> R.drawable.rounded_speaker_24
    PlayerOutputKind.CAST, PlayerOutputKind.SPOTIFY_CONNECT -> R.drawable.rounded_cast_24
}

/** The output's icon; a Connect device shows its own type (speaker, TV, car…), as on iOS. */
@Composable
internal fun PlayerOutputUi.iconPainter(): Painter =
    if (kind == PlayerOutputKind.SPOTIFY_CONNECT) {
        rememberVectorPainter(spotifyDeviceIcon(connectKind ?: SpotifyDeviceKind.UNKNOWN))
    } else {
        painterResource(iconResFor(kind))
    }
