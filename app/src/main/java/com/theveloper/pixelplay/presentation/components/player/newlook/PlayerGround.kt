package com.theveloper.pixelplay.presentation.components.player.newlook

import android.view.ViewTreeObserver
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.presentation.components.motion.MotionBlurState
import com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur
import com.theveloper.pixelplay.presentation.components.player.AnimatedCoverVideo
import com.theveloper.pixelplay.presentation.components.player.PlayerCoverBlur
import com.theveloper.pixelplay.presentation.components.player.PlayerCoverBlurred
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
import com.theveloper.pixelplay.presentation.components.player.PlayerHeroMath
import com.theveloper.pixelplay.presentation.components.player.PlayerVideoFade
import com.theveloper.pixelplay.presentation.components.player.heroArtTargetSize
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverAspect
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverBlur
import com.theveloper.pixelplay.presentation.components.player.rememberPlayerCoverSidePx
import com.theveloper.pixelplay.presentation.viewmodel.AnimatedCoverStateHolder
import kotlin.math.abs
import kotlin.math.min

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
 * How the ground looks, the same for every song.
 *
 * @param colorful false = a plain surface in place of the cover's colours: with high contrast text.
 * @param surface that plain surface. It also stands in until a cover's colours are made.
 */
@Immutable
internal class GroundLook(val colorful: Boolean, val darkTheme: Boolean, val surface: () -> Color)

/**
 * Everything behind the portrait player's text and buttons: the cover at the top, melting straight
 * into a ground made of its own colours, and a soft dark scrim for the status bar. Fills its size.
 *
 * On a song change the old cover and its ground lie under the new ones for about 0.7 s: both slide a
 * little, grow a little and pass through their blurred copies, which were baked long before. No blur
 * effect runs. The moving cover has one video player for good; while its song leaves it stays with
 * that song, so what blurs out is what was on screen.
 *
 * All lambdas are read outside of composition (while drawing, or once per song change).
 *
 * @param titleTopPx top of the title from the top of the player, 0 while unknown. Two lines or a
 *   short screen pull the melt up so the text keeps 4.5:1 on any cover.
 * @param artistTopPx the same for the artist line; 0 = it stands below one full-size title line.
 * @param direction which way the last change went: -1 back, else on.
 * @param animateChanges false while the player is closed, prewarmed or covered: the cover just swaps.
 */
@Composable
internal fun PlayerGround(
    song: Song,
    albumArtQuality: AlbumArtQuality,
    animatedCover: AnimatedCoverStateHolder?,
    videoActive: Boolean,
    look: GroundLook,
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
    val video = remember { PlayerVideoFade() }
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
                it.show(
                    cover = cover,
                    direction = direction(),
                    change = change,
                    // Not laid out for the new song yet: this is where the old text stands.
                    text = PlayerGroundMath.TextPlace(titleTopPx(), artistTopPx()),
                    videoShows = video.of(it.videoStop.cover.songId) > 0f,
                )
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

    val textPlace = { stop: PlayerGroundMath.Stop -> stop.text ?: PlayerGroundMath.TextPlace(titleTopPx(), artistTopPx()) }
    val stillAspect = rememberPlayerCoverAspect()
    // Reads the raw drag offset (its spring back included); the defaults are the cover's thresholds.
    val swipeBlur = rememberMotionBlur(horizontal = true, positionPx = dragOffsetPx)
    val still = @Composable { stop: PlayerGroundMath.Stop ->
        val moves = track.passing.isNotEmpty() && !track.plain
        CoverPlace(
            track = track,
            stop = stop,
            // Under an opaque video nothing of it shows: a layer with alpha 0 is not drawn at all.
            opacity = { if (video.of(stop.cover.songId) >= 1f) 0f else 1f },
            look = look,
            textPlace = textPlace,
            aspect = stillAspect,
            blur = if (moves) rememberPlayerCoverBlur(stop.cover.uri).value else null,
            blurCropped = true,
            dragOffsetPx = dragOffsetPx,
            swipeBlur = swipeBlur,
        ) { pictureModifier -> StillCover(stop.cover, albumArtQuality, pictureModifier) }
    }
    Box(modifier.clipToBounds()) {
        for (stop in track.passing) {
            key(stop.step, stop.cover.songId) {
                Box(Modifier.zIndex(stop.step.toFloat()).clearAndSetSemantics { }) { still(stop) }
            }
        }
        Box(Modifier.zIndex(track.current.step.toFloat())) { still(track.current) }
        if (animatedCover != null) {
            val stop = track.videoStop
            // On the same step as its still cover, and after it: over it.
            Box(Modifier.zIndex(stop.step.toFloat())) {
                AnimatedCoverVideo(
                    songId = stop.cover.songId,
                    leaving = stop.step != track.current.step,
                    holder = animatedCover,
                    active = videoActive,
                    fade = video,
                ) { aspect, frame, picture ->
                    CoverPlace(
                        track = track,
                        stop = stop,
                        opacity = { video.of(stop.cover.songId) },
                        look = look,
                        textPlace = textPlace,
                        aspect = aspect,
                        blur = frame,
                        blurCropped = false,
                        dragOffsetPx = dragOffsetPx,
                        swipeBlur = swipeBlur,
                        picture = picture,
                    )
                }
            }
        }
    }
}

/**
 * One cover with its ground, where the change has it: the ground, the sharp picture, its blurred
 * copy while it is on the move, and the ground again, rising over the picture's lower part.
 */
@Composable
private fun CoverPlace(
    track: PlayerGroundMath.CoverTrack,
    stop: PlayerGroundMath.Stop,
    opacity: () -> Float,
    look: GroundLook,
    textPlace: (PlayerGroundMath.Stop) -> PlayerGroundMath.TextPlace,
    aspect: Float,
    blur: PlayerCoverBlur?,
    blurCropped: Boolean,
    dragOffsetPx: () -> Float,
    swipeBlur: MotionBlurState,
    picture: @Composable (Modifier) -> Unit,
) {
    val step = stop.step
    val ground = rememberCoverGround(stop.cover.uri)
    val density = LocalDensity.current.density
    val melt = remember(stop, aspect, density, look.darkTheme, textPlace) {
        { size: Size ->
            val text = textPlace(stop)
            PlayerGroundMath.melt(
                coverHeight = PlayerFullBleed.topAreaHeight(size.width.toInt(), aspect).toFloat(),
                titleTop = text.title.toFloat(),
                artistTop = text.artist.toFloat(),
                density = density,
                dark = look.darkTheme,
            )
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val away = track.position - step
                // The higher step lies on top and fades over the lower one, whichever of them is new.
                alpha = PlayerGroundMath.coverAlpha(away) * opacity()
                if (!track.plain) {
                    val scale = PlayerGroundMath.coverScale(away)
                    scaleX = scale
                    scaleY = scale
                    // Never further than the growth covers, or a narrow window would show a gap.
                    translationX = PlayerGroundMath.coverTravel(away) *
                        min(PlayerGroundMath.COVER_TRAVEL_DP * this.density, size.width * PlayerGroundMath.COVER_GROWTH / 2f)
                }
            }
    ) {
        GroundFill(ground, look.colorful, look.darkTheme, look.surface, Modifier.fillMaxSize(), melt)
        // A drag carries the picture along; the ground stays. The still and the video blur alike:
        // the video is a TextureView, which Compose draws into this layer (unlike a SurfaceView).
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                followDrag(dragOffsetPx())
                renderEffect = swipeBlur.effect()
                clip = true
            }
        ) {
            picture(Modifier.fillMaxWidth().aspectRatio(aspect))
            if (blur != null && track.passing.isNotEmpty() && !track.plain) {
                PlayerCoverBlurred(
                    blur = blur,
                    areaAspect = aspect,
                    crop = blurCropped,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = PlayerGroundMath.coverBlur(track.position - step)
                        // One rect: it can take the alpha itself, without an off-screen buffer.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                )
            }
        }
        CoverMelt(ground, look.colorful, look.darkTheme, look.surface, melt, Modifier.fillMaxSize())
    }
}

/** Every cover asks for the same size, so one that leaves comes straight from memory. */
@Composable
private fun StillCover(cover: PlayerGroundMath.Cover, albumArtQuality: AlbumArtQuality, modifier: Modifier) {
    val sidePx = rememberPlayerCoverSidePx()
    val targetSize = remember(albumArtQuality, sidePx) { heroArtTargetSize(albumArtQuality, sidePx) }
    OptimizedAlbumArt(uri = cover.uri, title = cover.title, modifier = modifier, targetSize = targetSize)
}

/** The picture under a finger: it follows at a third and gets fainter. */
private fun GraphicsLayerScope.followDrag(dragPx: Float) {
    val width = size.width
    if (width <= 0f) return
    val offset = PlayerHeroMath.dragOffset(dragPx, width)
    translationX = offset
    alpha = 1f - abs(offset) / width * 0.6f
}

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
