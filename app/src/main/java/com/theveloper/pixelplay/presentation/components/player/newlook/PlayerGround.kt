package com.theveloper.pixelplay.presentation.components.player.newlook

import android.view.ViewTreeObserver
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.presentation.components.hero.ScrimTint
import com.theveloper.pixelplay.presentation.components.player.PlayerCoverContinuation
import com.theveloper.pixelplay.presentation.components.player.PlayerExtendedCover
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleedCover
import com.theveloper.pixelplay.presentation.components.player.PlayerHeroMath
import com.theveloper.pixelplay.presentation.components.player.heroArtTargetSize
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverAspect
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverBlur
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverBlurFade
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverSidePx
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.flow.collectLatest

/** The text and line colours that belong on the ground, in light and dark. Read them while drawing. */
internal object PlayerInk {
    fun title(scheme: ColorScheme): Color = scheme.onSurface

    /** The artist, both times and the quality text. */
    fun quiet(scheme: ColorScheme): Color = scheme.onSurfaceVariant

    /** The heart when it is on, the played part of the seek bar. */
    fun accent(scheme: ColorScheme): Color = scheme.primary

    /** The part of the seek bar that is still to come. */
    fun rest(scheme: ColorScheme): Color = scheme.onSurface.copy(alpha = 0.22f)
}

/**
 * Everything behind the portrait player's text and buttons: the cover at the top with its blurred
 * continuation, melting into the song's surface colour, and a soft dark scrim for the status bar.
 * Fills its whole size and replaces both old scrims.
 *
 * The playing song is drawn by the existing [PlayerFullBleedCover], one instance for good, so its
 * moving cover keeps its video player and the sideways drag ([dragOffsetPx]) works as before. On a
 * song change the old cover lies under it for about 0.7 s: both slide a little, grow a little and
 * pass through their blurred copies, which were baked long before. No blur effect runs.
 *
 * All lambdas are read outside of composition (while drawing, or once per song change).
 *
 * @param surface the surface colour of the song's scheme, faded or not.
 * @param titleTopPx top of the title from the top of the player, 0 while unknown. Two lines or a
 *   short screen pull the melt up so the text keeps 4.5:1 on any cover.
 * @param artistTopPx the same for the artist line. Only a title smaller than 48 needs it; 0 = the
 *   artist stands below one full-size line.
 * @param direction which way the last change went: -1 back, else on.
 * @param animateChanges false while the player is closed, prewarmed or covered: the cover just swaps.
 */
@Composable
internal fun PlayerGround(
    song: Song,
    albumArtQuality: AlbumArtQuality,
    animatedCover: AnimatedCoverStateHolder?,
    videoActive: Boolean,
    darkTheme: Boolean,
    surface: () -> Color,
    titleTopPx: () -> Int,
    direction: () -> Int,
    animateChanges: () -> Boolean,
    reduceMotion: Boolean,
    dragOffsetPx: () -> Float,
    modifier: Modifier = Modifier,
    artistTopPx: () -> Int = { 0 },
) {
    val cover = remember(song.id, song.albumArtUriString, song.title) {
        PlayerGroundMath.Cover(song.id, song.albumArtUriString, song.title)
    }
    val covers = remember { PlayerGroundMath.CoverTrack(cover) }
    // During composition on purpose: an effect would show the new cover in full for one frame first.
    // Unobserved, or every frame of a change would recompose the ground.
    val track = remember(cover) {
        covers.also {
            Snapshot.withoutReadObservation {
                val change = when {
                    !animateChanges() -> PlayerGroundMath.Change.CUT
                    reduceMotion -> PlayerGroundMath.Change.FADE
                    else -> PlayerGroundMath.Change.ROLL
                }
                it.show(cover, direction(), change)
            }
        }
    }
    LaunchedEffect(track, track.run) {
        var last = withFrameNanos { it }
        do {
            val moving = withFrameNanos { now ->
                track.advance((now - last) / 1e9f).also { last = now }
            }
        } while (moving)
    }

    Box(modifier.clipToBounds().drawBehind { drawRect(surface()) }) {
        Box(Modifier.fillMaxSize()) {
            for (stop in track.passing) {
                key(stop.step, stop.cover.songId) {
                    CoverPlace(track, stop, dragOffsetPx, Modifier.clearAndSetSemantics { }) {
                        PassingCover(stop.cover, albumArtQuality, dragOffsetPx)
                    }
                }
            }
            CoverPlace(track, track.current, dragOffsetPx) {
                PlayerFullBleedCover(
                    song = song,
                    albumArtQuality = albumArtQuality,
                    animatedCover = animatedCover,
                    videoActive = videoActive,
                    dragOffsetPx = dragOffsetPx,
                )
            }
        }
        GroundMelt(darkTheme, surface, titleTopPx, artistTopPx, animateChanges, Modifier.fillMaxSize())
    }
}

/** Puts one cover where the change has it, with its blurred copy over it while it is on the move. */
@Composable
private fun CoverPlace(
    track: PlayerGroundMath.CoverTrack,
    stop: PlayerGroundMath.Stop,
    dragOffsetPx: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val step = stop.step
    Box(
        modifier
            .fillMaxSize()
            // The higher step on top: it fades over the lower one, whichever of them is new.
            .zIndex(step.toFloat())
            .graphicsLayer {
                val away = track.position - step
                alpha = PlayerGroundMath.coverAlpha(away)
                if (!track.plain) {
                    val scale = PlayerGroundMath.coverScale(away)
                    scaleX = scale
                    scaleY = scale
                    // Never further than the growth covers, or a narrow window would show a gap.
                    translationX = PlayerGroundMath.coverTravel(away) *
                        min(PlayerGroundMath.COVER_TRAVEL_DP * density, size.width * PlayerGroundMath.COVER_GROWTH / 2f)
                }
            }
    ) {
        content()
        if (track.passing.isNotEmpty() && !track.plain) {
            val blur by rememberPlayerCoverBlur(stop.cover.uri)
            PlayerCoverContinuation(
                fade = rememberPlayerCoverBlurFade(blur),
                areaAspect = rememberPlayerCoverAspect(),
                ramps = BlurredAllOver,
                crop = true,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        followDrag(dragOffsetPx())
                        alpha *= PlayerGroundMath.coverBlur(track.position - step)
                        // Its rects may blend one by one: no off-screen buffer for this layer.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            )
        }
    }
}

/** The still cover of a song that is leaving, exactly as [PlayerFullBleedCover] had it on screen. */
@Composable
private fun PassingCover(
    cover: PlayerGroundMath.Cover,
    albumArtQuality: AlbumArtQuality,
    dragOffsetPx: () -> Float,
) {
    // The same size as the playing cover asks for, so the picture comes straight from memory.
    val sidePx = rememberPlayerCoverSidePx()
    val targetSize = remember(albumArtQuality, sidePx) { heroArtTargetSize(albumArtQuality, sidePx) }
    val blur by rememberPlayerCoverBlur(cover.uri)
    PlayerExtendedCover(
        fade = rememberPlayerCoverBlurFade(blur),
        areaAspect = rememberPlayerCoverAspect(),
        ramps = PlayerFullBleed.STILL,
        crop = true,
        modifier = Modifier.fillMaxSize().graphicsLayer { followDrag(dragOffsetPx()) },
    ) { pictureModifier ->
        OptimizedAlbumArt(uri = cover.uri, title = cover.title, modifier = pictureModifier, targetSize = targetSize)
    }
}

/** What [PlayerFullBleedCover] does with a sideways drag, so a swipe carries the old cover along too. */
private fun GraphicsLayerScope.followDrag(dragPx: Float) {
    val width = size.width
    if (width <= 0f) return
    val offset = PlayerHeroMath.dragOffset(dragPx, width)
    translationX = offset
    alpha = 1f - abs(offset) / width * 0.6f
}

/** The soft copy from the very top edge on: its ramp ends above the picture. */
private val BlurredAllOver = PlayerFullBleed.STILL.copy(softStart = -1f, softEnd = -0.5f)

private val StatusBarScrim = PlayerFullBleed.topScrimStops(PlayerGroundMath.STATUS_SCRIM_ALPHA)

/** The surface colour rising over the cover, and the scrim under the status bar. */
@Composable
private fun GroundMelt(
    darkTheme: Boolean,
    surface: () -> Color,
    titleTopPx: () -> Int,
    artistTopPx: () -> Int,
    animateChanges: () -> Boolean,
    modifier: Modifier,
) {
    // One line or two: the melt glides to the new title instead of jumping under the cover's change.
    val titleTop = remember { Animatable(Snapshot.withoutReadObservation { titleTopPx() }.toFloat()) }
    val latestTitleTop by rememberUpdatedState(titleTopPx)
    val latestAnimate by rememberUpdatedState(animateChanges)
    LaunchedEffect(titleTop) {
        snapshotFlow { latestTitleTop() }.collectLatest { top ->
            if (titleTop.value <= 0f || !latestAnimate()) {
                titleTop.snapTo(top.toFloat())
            } else {
                titleTop.animateTo(top.toFloat(), spring(dampingRatio = 1f, stiffness = 120f))
            }
        }
    }
    val tint = remember { ScrimTint() }
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            // An alpha mask, coloured while drawing: the fade between two songs builds no gradient.
            val melt = blackGradient(
                PlayerGroundMath.groundStops(
                    widthPx = size.width,
                    heightPx = size.height,
                    titleTopPx = titleTop.value,
                    artistTopPx = artistTopPx().toFloat(),
                    density = density,
                    dark = darkTheme,
                ),
                size.height,
            )
            val scrimHeight = min(PlayerGroundMath.STATUS_SCRIM_DP.dp.toPx(), size.height)
            val scrim = blackGradient(StatusBarScrim, scrimHeight)
            onDrawBehind {
                drawRect(melt, colorFilter = tint.filterFor(surface()))
                drawRect(scrim, size = Size(size.width, scrimHeight))
            }
        }
    )
}

private fun blackGradient(stops: List<Pair<Float, Float>>, height: Float): Brush =
    Brush.verticalGradient(
        *Array(stops.size) { i -> stops[i].first to Color.Black.copy(alpha = stops[i].second) },
        startY = 0f,
        endY = height,
    )

/**
 * White status bar icons while [open], in both themes: the player has a cover and a dark scrim
 * there. Afterwards the page behind gets back what it asked for last. Call it once, with [open]
 * false while the player is closed or something else (the lyrics) covers its top.
 */
@Composable
internal fun PlayerStatusBarIcons(open: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window
    DisposableEffect(open, view, window) {
        if (!open || window == null || view.isInEditMode) return@DisposableEffect onDispose { }
        val bars = WindowCompat.getInsetsController(window, view)
        var darkIconsBehind = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        // A page behind the player may still set its own icons (its colours arrived late): note it
        // for later and stay white. Runs with frames that are drawn anyway, and only while open.
        val keepWhite = ViewTreeObserver.OnPreDrawListener {
            if (bars.isAppearanceLightStatusBars) {
                darkIconsBehind = true
                bars.isAppearanceLightStatusBars = false
            }
            true
        }
        view.viewTreeObserver.addOnPreDrawListener(keepWhite)
        onDispose {
            view.viewTreeObserver.removeOnPreDrawListener(keepWhite)
            bars.isAppearanceLightStatusBars = darkIconsBehind
        }
    }
}
