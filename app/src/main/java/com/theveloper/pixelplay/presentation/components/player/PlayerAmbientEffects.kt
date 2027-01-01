package com.theveloper.pixelplay.presentation.components.player

import android.media.audiofx.Visualizer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.player.newlook.SideBackground
import com.theveloper.pixelplay.presentation.components.player.newlook.glows
import com.theveloper.pixelplay.ui.theme.accentFill
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import timber.log.Timber

/**
 * The player's ambient background — exclusive styles, not layered: [style] picks exactly one
 * of blended/blurred album art, a slow flowing gradient, a low-poly moving mesh, or an
 * audio-reactive waveform. Every style here is a `drawBehind`/`Canvas`-only effect (no extra
 * composition, no double-draw risk), so switching styles is cheap either way.
 *
 * See `UserPreferencesRepository.playerAmbientStyleFlow` for the persisted choice.
 */
@Composable
fun PlayerAmbientBackground(
    style: PlayerAmbientStyle,
    albumArtUri: String?,
    /** Read while drawing: the colours fade when the song changes. */
    colorScheme: () -> ColorScheme,
    audioSessionIdProvider: () -> Int,
    isPlayingProvider: () -> Boolean,
    modifier: Modifier = Modifier
) {
    when (style) {
        PlayerAmbientStyle.OFF -> Unit
        PlayerAmbientStyle.BLENDED_COVER -> {
            SmartImage(
                model = albumArtUri,
                contentDescription = null,
                modifier = modifier
                    .fillMaxSize()
                    .blur(72.dp)
                    .graphicsLayer { alpha = SideBackground.COVER },
                targetSize = coil.size.Size(200, 200),
                allowHardware = false
            )
        }
        PlayerAmbientStyle.FLOWING_GRADIENT -> {
            PlayerFlowingGradient(colorScheme = colorScheme, modifier = modifier.fillMaxSize())
        }
        PlayerAmbientStyle.LOW_POLY_MESH -> {
            PlayerLowPolyMesh(colorScheme = colorScheme, modifier = modifier.fillMaxSize())
        }
        PlayerAmbientStyle.AUDIO_WAVEFORM -> {
            PlayerAudioWaveform(
                audioSessionIdProvider = audioSessionIdProvider,
                isPlayingProvider = isPlayingProvider,
                colorScheme = colorScheme,
                modifier = modifier.fillMaxSize()
            )
        }
    }
}

/**
 * A slow-moving gradient in the page's own hues ([glows]): three round glows drift in a loose
 * Lissajous path. The period is tens of seconds on purpose, so it reads as "ambient" and not as an
 * obvious loop.
 */
@Composable
private fun PlayerFlowingGradient(
    colorScheme: () -> ColorScheme,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "PlayerFlowingGradient")
    val time = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 50_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "time"
    )
    val glows = remember { GlowBrushes() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val angleA = time.value * 2f * Math.PI.toFloat()
        val angleB = time.value * 2f * Math.PI.toFloat() * 0.63f + 1.7f
        val angleC = time.value * 2f * Math.PI.toFloat() * 0.47f + 3.4f
        // They reach far over one another: that turns three spots into one field of moving colour.
        val radius = min(w, h) * 0.78f
        val (brushA, brushB, brushC) = glows.of(colorScheme(), radius)

        fun glow(brush: Brush, x: Float, y: Float) = translate(x, y) { drawCircle(brush, radius, Offset.Zero) }

        glow(brushC, w * (0.5f + 0.26f * cos(angleC + 2.1f)), h * (0.5f + 0.26f * sin(angleC)))
        glow(brushB, w * (0.5f + 0.30f * cos(angleB + Math.PI.toFloat())), h * (0.68f + 0.20f * sin(angleB)))
        glow(brushA, w * (0.5f + 0.32f * cos(angleA)), h * (0.32f + 0.22f * sin(angleA * 1.3f)))
    }
}

/** The glows stand around zero and are moved about: a frame builds no gradient. */
private class GlowBrushes {
    private var scheme: ColorScheme? = null
    private var radius = 0f
    private var brushes: List<Brush> = emptyList()

    fun of(scheme: ColorScheme, radius: Float): List<Brush> {
        if (scheme !== this.scheme || radius != this.radius) {
            this.scheme = scheme
            this.radius = radius
            brushes = scheme.glows().map { color ->
                Brush.radialGradient(
                    0f to color.copy(alpha = SideBackground.GLOW),
                    SideBackground.GLOW_SHOULDER to color.copy(alpha = SideBackground.GLOW * SideBackground.GLOW_AT_SHOULDER),
                    1f to color.copy(alpha = 0f),
                    center = Offset.Zero,
                    radius = radius
                )
            }
        }
        return brushes
    }
}

private class MeshPoint(val phaseX: Float, val phaseY: Float, val speed: Float, val baseX: Float, val baseY: Float)

/**
 * A sparse low-poly "constellation": a handful of points drifting slowly, joined by thin lines
 * where they are close enough. The places are worked out from the animated time while drawing.
 */
@Composable
private fun PlayerLowPolyMesh(
    colorScheme: () -> ColorScheme,
    modifier: Modifier = Modifier
) {
    val points = remember {
        val random = kotlin.random.Random(1337)
        List(SideBackground.MESH_POINTS) { i ->
            MeshPoint(
                phaseX = random.nextFloat() * 6.28f,
                phaseY = random.nextFloat() * 6.28f,
                speed = 0.6f + random.nextFloat() * 0.8f,
                baseX = (i % SideBackground.MESH_COLUMNS + random.nextFloat()) / SideBackground.MESH_COLUMNS,
                baseY = (i / SideBackground.MESH_COLUMNS + random.nextFloat()) / SideBackground.MESH_ROWS
            )
        }
    }
    val xs = remember { FloatArray(SideBackground.MESH_POINTS) }
    val ys = remember { FloatArray(SideBackground.MESH_POINTS) }
    val infiniteTransition = rememberInfiniteTransition(label = "PlayerLowPolyMesh")
    val time = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 60_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "meshTime"
    )

    Canvas(modifier = modifier) {
        val scheme = colorScheme()
        val t = time.value * 2f * Math.PI.toFloat()
        for (i in points.indices) {
            val p = points[i]
            xs[i] = size.width * (p.baseX + 0.06f * cos(t * p.speed + p.phaseX)).coerceIn(0f, 1f)
            ys[i] = size.height * (p.baseY + 0.06f * sin(t * p.speed + p.phaseY)).coerceIn(0f, 1f)
        }
        val reach = SideBackground.meshReach(size.width, size.height)
        val thickness = SideBackground.MESH_LINE_DP.dp.toPx()
        for (i in points.indices) {
            for (j in i + 1 until points.size) {
                val distance = hypot(xs[i] - xs[j], ys[i] - ys[j])
                if (distance >= reach) continue
                drawLine(
                    color = scheme.tertiary,
                    start = Offset(xs[i], ys[i]),
                    end = Offset(xs[j], ys[j]),
                    strokeWidth = thickness,
                    alpha = SideBackground.MESH_LINE * SideBackground.meshLine(distance, reach)
                )
            }
        }
        for (i in points.indices) {
            drawCircle(scheme.tertiaryContainer, SideBackground.MESH_DOT_DP.dp.toPx(), Offset(xs[i], ys[i]), SideBackground.MESH_DOT)
        }
    }
}

/**
 * A gradient-colored waveform driven by real playback audio via [Visualizer], attached to the
 * currently active ExoPlayer's audio session ([DualPlayerEngine.getAudioSessionId]).
 *
 * No `RECORD_AUDIO` permission is needed: [Visualizer] only requires it when capturing session
 * 0 (the global output mix) — attaching to a session this app itself owns (its own player) is
 * always allowed. Falls back to a flat idle line if the session isn't ready yet or capture
 * fails, rather than crashing the player.
 */
@Composable
private fun PlayerAudioWaveform(
    audioSessionIdProvider: () -> Int,
    isPlayingProvider: () -> Boolean,
    colorScheme: () -> ColorScheme,
    modifier: Modifier = Modifier
) {
    var waveform by remember { mutableStateOf(FloatArray(48) { 0f }) }
    val sessionId = audioSessionIdProvider()

    DisposableEffect(sessionId) {
        if (sessionId == 0) {
            return@DisposableEffect onDispose { }
        }
        val visualizer = runCatching {
            Visualizer(sessionId).apply {
                captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(viz: Visualizer?, bytes: ByteArray?, samplingRate: Int) {
                            if (bytes == null || bytes.isEmpty()) return
                            val bucketCount = 48
                            val bucketSize = (bytes.size / bucketCount).coerceAtLeast(1)
                            val next = FloatArray(bucketCount)
                            for (i in 0 until bucketCount) {
                                val start = i * bucketSize
                                if (start >= bytes.size) break
                                // 8-bit unsigned PCM centered at 128; normalize to 0..1 amplitude.
                                val sample = bytes[start].toInt() and 0xFF
                                next[i] = kotlin.math.abs(sample - 128) / 128f
                            }
                            waveform = next
                        }

                        override fun onFftDataCapture(viz: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                            // Unused — waveform (time-domain) is enough for a bar visualizer.
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    true,
                    false
                )
                enabled = true
            }
        }.onFailure { Timber.w(it, "PlayerAudioWaveform: couldn't attach Visualizer to session $sessionId") }
            .getOrNull()

        onDispose {
            runCatching {
                visualizer?.enabled = false
                visualizer?.release()
            }
        }
    }

    // Decays the last captured frame toward silence while paused, instead of freezing mid-bar.
    val isPlaying = isPlayingProvider()
    val displayedWaveform = if (isPlaying) waveform else FloatArray(waveform.size) { waveform[it] * 0.3f }

    Canvas(modifier = modifier) {
        val scheme = colorScheme()
        val barColorTop = scheme.accentFill.copy(alpha = SideBackground.WAVE_TOP)
        val barColorBottom = scheme.tertiary.copy(alpha = SideBackground.WAVE_FOOT)
        val w = size.width
        val h = size.height
        val bars = displayedWaveform.size
        if (bars == 0) return@Canvas
        val barWidth = w / bars
        val baseline = h * 0.92f
        val maxBarHeight = h * 0.22f

        for (i in 0 until bars) {
            val amplitude = displayedWaveform[i].coerceIn(0f, 1f)
            val barHeight = maxBarHeight * amplitude
            val x = i * barWidth + barWidth / 2f
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(barColorTop, barColorBottom),
                    startY = baseline - barHeight,
                    endY = baseline
                ),
                start = Offset(x, baseline),
                end = Offset(x, baseline - barHeight),
                strokeWidth = (barWidth * 0.55f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
        }
    }
}
