package com.theveloper.pixelplay.presentation.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.canvas.CanvasIsrcFinder
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder

/**
 * Developer mode › Maintenance: the animated cover of the song that is playing. One row; the
 * subtitle is the status (found / playing / none / error / waiting for Wi-Fi / no ISRC), the step it
 * stopped at when it stopped (1 ISRC, 2 token, 3 lookup, 4 network rule, 5 rendition, 6 device
 * setting, 7 video player) with the exact reason, where the ISRC came from, then the source id,
 * the shape and rendition, whether the answer came from the cache and whether the video is already
 * on disk. Recomposes only when that status changes (a few times per song).
 */
@Composable
internal fun AnimatedCoverDiagnosticsRow(holder: AnimatedCoverStateHolder) {
    val diagnostics by holder.diagnostics.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsItem(
        title = stringResource(R.string.dev_animated_cover_title),
        subtitle = describeAnimatedCover(diagnostics, context::getString),
        leadingIcon = { Icon(Icons.Outlined.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
        onClick = {},
    )
}

/** The row's subtitle, as plain text. */
internal fun describeAnimatedCover(d: AnimatedCoverStateHolder.Diagnostics, str: (Int) -> String): String {
    val status = when (d.status) {
        AnimatedCoverStateHolder.Status.IDLE -> return str(R.string.dev_animated_cover_idle)
        AnimatedCoverStateHolder.Status.OFF -> return str(R.string.dev_animated_cover_off)
        AnimatedCoverStateHolder.Status.NO_ISRC -> str(R.string.dev_animated_cover_no_isrc)
        AnimatedCoverStateHolder.Status.LOOKING -> str(R.string.dev_animated_cover_looking)
        AnimatedCoverStateHolder.Status.WAITING_FOR_WIFI -> str(R.string.dev_animated_cover_waiting)
        AnimatedCoverStateHolder.Status.FOUND -> str(R.string.dev_animated_cover_found)
        AnimatedCoverStateHolder.Status.PLAYING -> str(R.string.dev_animated_cover_playing)
        AnimatedCoverStateHolder.Status.NONE -> str(R.string.dev_animated_cover_none)
        AnimatedCoverStateHolder.Status.ERROR -> str(R.string.dev_animated_cover_error)
    }
    val parts = ArrayList<String>(9)
    parts += status
    d.step?.let { parts += str(R.string.dev_animated_cover_stopped_at).replace("%1\$s", str(stepLabel(it))) }
    d.detail?.let { parts += it }
    d.isrcOrigin?.let {
        parts += str(
            if (it == CanvasIsrcFinder.Origin.SEARCH) R.string.dev_animated_cover_isrc_search
            else R.string.dev_animated_cover_isrc_library
        )
    }
    if (d.status == AnimatedCoverStateHolder.Status.NO_ISRC || d.status == AnimatedCoverStateHolder.Status.LOOKING) {
        return parts.joinToString(" · ")
    }
    d.sourceId?.let { parts += it }
    d.shape?.let { parts += it.storageKey }
    d.variant?.let { parts += it }
    parts += str(if (d.cacheHit) R.string.dev_animated_cover_cache_hit else R.string.dev_animated_cover_cache_miss)
    if (d.videoCached) parts += str(R.string.dev_animated_cover_video_cached)
    return parts.joinToString(" · ")
}

private fun stepLabel(step: AnimatedCoverStateHolder.Step): Int = when (step) {
    AnimatedCoverStateHolder.Step.ISRC -> R.string.dev_animated_cover_step_isrc
    AnimatedCoverStateHolder.Step.TOKEN -> R.string.dev_animated_cover_step_token
    AnimatedCoverStateHolder.Step.LOOKUP -> R.string.dev_animated_cover_step_lookup
    AnimatedCoverStateHolder.Step.NETWORK -> R.string.dev_animated_cover_step_network
    AnimatedCoverStateHolder.Step.RENDITION -> R.string.dev_animated_cover_step_rendition
    AnimatedCoverStateHolder.Step.DEVICE -> R.string.dev_animated_cover_step_device
    AnimatedCoverStateHolder.Step.PLAYER -> R.string.dev_animated_cover_step_player
}
