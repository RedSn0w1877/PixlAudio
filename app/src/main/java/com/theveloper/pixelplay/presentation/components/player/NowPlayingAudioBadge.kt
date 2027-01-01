package com.theveloper.pixelplay.presentation.components.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.spatial.rememberSpatialFileInfoLabel
import com.theveloper.pixelplay.presentation.viewmodel.PlaybackAudioMetadata
import com.theveloper.pixelplay.utils.AudioMetaUtils.mimeTypeToFormat
import java.util.Locale
import kotlinx.coroutines.delay

/** While a stream starts over it has no format for a moment: the text stays that long. */
private const val BADGE_KEPT_MS = 500L

/**
 * The quality text between the player's two times, or null. [metadata] is what the player reports
 * about the stream; until it belongs to [song] the library's own values are used.
 */
@Composable
internal fun rememberNowPlayingAudioBadge(
    song: Song,
    metadata: PlaybackAudioMetadata,
    showAudioFileInfo: Boolean,
    fallbackTierLabel: String,
): String? {
    val current = metadata.takeIf { it.mediaId == song.id }
    // Developer mode: say when Spatial audio is what plays (a cloud render is a FLAC the label would
    // otherwise only call "FLAC"). Collected only while the label is shown.
    val spatialFileInfo = if (showAudioFileInfo) rememberSpatialFileInfoLabel() else null
    val label = remember(song, current, showAudioFileInfo, fallbackTierLabel, spatialFileInfo) {
        formatNowPlayingAudioBadge(
            showAudioFileInfo = showAudioFileInfo,
            mimeType = current?.mimeType ?: song.mimeType,
            bitrate = current?.bitrate ?: song.bitrate,
            sampleRate = current?.sampleRate ?: song.sampleRate,
            bitDepth = current?.bitDepth,
            fallbackTierLabel = fallbackTierLabel,
            spatialFileInfo = spatialFileInfo,
        )
    }
    var shown by remember(song.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(song.id, label) {
        if (label.isNullOrBlank()) delay(BADGE_KEPT_MS)
        shown = label?.takeIf { it.isNotBlank() }
    }
    return shown
}

/**
 * Same tiers/thresholds as [com.theveloper.pixelplay.data.preferences.AudioQuality]: a raw
 * "192 kbps" means nothing to most listeners, so the player shows the tier name the playing stream
 * actually falls into instead of the number: FLAC is Pro up to 48 kHz and Studio Pro above, anything
 * else goes by its bitrate. Null when neither tells (the caller falls back to the setting).
 */
private fun streamQualityTierLabel(mimeType: String?, bitrateKbps: Int?, sampleRate: Int?): String? = when {
    mimeType?.contains("flac", ignoreCase = true) == true ->
        if (sampleRate != null && sampleRate > 48_000) "Studio Pro" else "Pro"
    bitrateKbps == null -> null
    bitrateKbps <= 96 -> "Low"
    bitrateKbps <= 160 -> "Medium"
    else -> "High"
}

internal fun formatSampleRateKhz(sampleRateHz: Int): String {
    return if (sampleRateHz % 1000 == 0) {
        "${sampleRateHz / 1000} kHz"
    } else {
        String.format(Locale.US, "%.1f kHz", sampleRateHz / 1000.0)
    }
}

internal fun formatBitDepthAndSampleRate(bitDepth: Int?, sampleRate: Int?): String? {
    val validDepth = bitDepth?.takeIf { it > 0 }
    val validRate = sampleRate?.takeIf { it > 0 }?.let(::formatSampleRateKhz)
    return when {
        validDepth != null && validRate != null -> "${validDepth}-bit/$validRate"
        validRate != null -> validRate
        validDepth != null -> "${validDepth}-bit"
        else -> null
    }
}

internal fun formatNowPlayingAudioBadge(
    showAudioFileInfo: Boolean,
    mimeType: String?,
    bitrate: Int?,
    sampleRate: Int?,
    bitDepth: Int?,
    fallbackTierLabel: String,
    spatialFileInfo: String? = null,
): String? {
    val resolution = formatBitDepthAndSampleRate(bitDepth, sampleRate)
    val streamTier = streamQualityTierLabel(mimeType, bitrate?.takeIf { it > 0 }?.let { it / 1000 }, sampleRate)
    if (showAudioFileInfo) {
        val formatLabel = mimeTypeToFormat(mimeType)
            .takeIf { it != "-" }
            ?.uppercase(Locale.getDefault())
        val tierLabel = streamTier ?: fallbackTierLabel
        val parts = buildList {
            resolution?.let(::add)
            if (formatLabel != null) add("$tierLabel \u2022 $formatLabel") else add(tierLabel)
            spatialFileInfo?.takeIf { it.isNotBlank() }?.let(::add)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" \u2022 ")
    }
    val parts = buildList {
        streamTier?.let(::add)
        resolution?.let(::add)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" \u2022 ")
}
