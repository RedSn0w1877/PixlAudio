package com.theveloper.pixelplay.presentation.screens.coverflow

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.motion.motionBlur
import com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur
import com.theveloper.pixelplay.presentation.components.motion.springyPress
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignFilterChip
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.viewmodel.CoverFlowBack
import com.theveloper.pixelplay.presentation.viewmodel.CoverFlowItem
import com.theveloper.pixelplay.presentation.viewmodel.CoverFlowKind
import com.theveloper.pixelplay.presentation.viewmodel.CoverFlowViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.FlexFitPolicy
import com.theveloper.pixelplay.ui.theme.FlexFitText
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.flexColor
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Cover Flow (owner item 5): the iPod classic's carousel, made Material 3 Expressive. Every number lives in
 * CoverFlowMath (geometry, springs, timings) or below (layout dp); handoff/2026-12-03-cover-flow.md lists them all.
 *
 *  portrait   status bar + 8 dp; 48 dp row (16 dp gutter): Back (48 dp circle, surfaceContainerHigh), 12 dp, "Cover Flow"
 *             28/34 bold, play/pause (48 dp circle) while something is loaded. 12 dp; chips Albums / Playlists / Artists
 *             (36 dp, 8 dp apart). The carousel fills the rest: cover S = min(0.66 W, 0.62 H), its centre at 46 % of the area.
 *             Under it: title (Google Sans Flex 26/32 w700, fit wide-to-narrow on one line), subtitle 16/22, the brain's
 *             note 13/18 primary; 8 dp; the scrubber (44 dp touch, 4 dp track); 12 dp; Shuffle (64 dp pill, primary,
 *             26 dp icon, 18/24 w600, min 200 dp); navigation bar + 16 dp.
 *  landscape  one 48 dp top row (back, title, chips, play/pause); S = min(0.30 W, 0.66 H); title 22/28; the scrubber and a
 *             48 dp Shuffle pill share the bottom row.
 */

private val TitleStyle = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp)
private val TitleStyleLandscape = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
private val TitleSpec = FlexSpec(weight = 700f, width = 100f)
private val TitlePolicy = FlexFitPolicy(minWidth = 60f, maxWidth = 125f, multiLineMaxWidth = 100f, maxLines = 1)
private val SubtitleStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
private val NoteStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
private val ShuffleLabelStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
private val LetterStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp)
private val TrackNumberStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
private val TrackTitleStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
private val TrackTimeStyle = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)

private val ShufflePillShape = RoundedCornerShape(32.dp)
private val ShuffleCompactShape = RoundedCornerShape(24.dp)
private val BackButtonShape = RoundedCornerShape(20.dp)

/** Where the shuffle landed and why (shown while that cover is in the middle). */
private class LandingNote(val index: Int, val reason: CoverFlowPick.Reason)

@Composable
fun CoverFlowScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    openedByRotation: Boolean,
    viewModel: CoverFlowViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val reduceMotion = remember(context) { readReduceMotion(context) }
    val reflections = remember(context) { !reduceMotion && !isLowRam(context) }
    val refreshHz = remember(view) { view.display?.refreshRate ?: 60f }
    val controller = remember(scope, reduceMotion, refreshHz) { CoverFlowController(scope, refreshHz, reduceMotion) }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val back by viewModel.back.collectAsStateWithLifecycle()
    val items = state.items
    SideEffect { controller.count = items.size }

    val currentSong by remember(playerViewModel) {
        playerViewModel.stablePlayerState.map { it.currentSong }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val isPlaying by remember(playerViewModel) {
        playerViewModel.stablePlayerState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    // Opened by turning the phone: turning it back closes it, like the iPod.
    if (openedByRotation) {
        LaunchedEffect(landscape) { if (!landscape) navController.popBackStack() }
    }

    // ── Flip (the centre cover turns round to show its tracks) ──
    val flip = remember { Animatable(0f) }
    var flipIndex by remember { mutableIntStateOf(-1) }
    val flipSpec = remember(reduceMotion) {
        if (reduceMotion) tween<Float>(220, easing = FastOutSlowInEasing)
        else spring(dampingRatio = CoverFlowMath.FLIP_DAMPING, stiffness = CoverFlowMath.FLIP_STIFFNESS)
    }
    fun openFlip(index: Int) {
        val item = items.getOrNull(index) ?: return
        controller.stop()
        controller.snapTo(index)
        flipIndex = index
        viewModel.openBack(item)
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch { flip.animateTo(180f, flipSpec) }
    }
    fun closeFlip() {
        if (flipIndex < 0) return
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch {
            flip.animateTo(0f, flipSpec)
            flipIndex = -1
            viewModel.closeBack()
        }
    }
    BackHandler(enabled = flipIndex >= 0) { closeFlip() }

    // ── The kind and where it starts: the playing album / artist when there is one, else the first ──
    var positionedKind by remember { mutableStateOf<CoverFlowKind?>(null) }
    var note by remember { mutableStateOf<LandingNote?>(null) }
    LaunchedEffect(state.kind, items) {
        if (items.isEmpty()) return@LaunchedEffect
        if (positionedKind != state.kind) {
            positionedKind = state.kind
            val song = currentSong
            val start = when {
                song == null -> 0
                state.kind == CoverFlowKind.ALBUMS -> items.indexOfFirst { it.id == song.albumId.toString() }
                state.kind == CoverFlowKind.ARTISTS -> items.indexOfFirst { it.id == song.artistId.toString() }
                else -> 0
            }.coerceAtLeast(0)
            controller.snapTo(start)
        } else if (controller.position > items.size - 1) {
            controller.snapTo(items.size - 1)
        }
    }
    fun selectKind(kind: CoverFlowKind) {
        if (kind == state.kind) return
        flipIndex = -1
        scope.launch { flip.snapTo(0f) }
        note = null
        controller.stop()
        viewModel.select(kind)
    }

    val centre by remember(controller) { derivedStateOf { CoverFlowMath.centreIndex(controller.position, controller.count) } }

    // A tick per cover passed, at most one per 28 ms.
    LaunchedEffect(controller, haptics) {
        var lastTick = 0L
        snapshotFlow { CoverFlowMath.centreIndex(controller.position, controller.count) }
            .distinctUntilChanged()
            .drop(1)
            .collect {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastTick >= CoverFlowMath.TICK_MIN_INTERVAL_MS) {
                    lastTick = now
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
            }
    }

    // ── Playback ──
    fun play(item: CoverFlowItem, songs: List<Song>, start: Song? = null, shuffled: Boolean = false) {
        if (songs.isEmpty()) return
        val playlistId = if (item.kind == CoverFlowKind.PLAYLISTS) item.id else null
        if (shuffled) playerViewModel.playSongsShuffled(songs, item.title, playlistId)
        else playerViewModel.playSongs(songs, start ?: songs.first(), item.title, playlistId)
    }

    fun shuffle() {
        if (controller.spinning || items.isEmpty() || flipIndex >= 0) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        note = null
        scope.launch {
            val choice = viewModel.pickShuffle(items, centre) ?: return@launch
            val list = items
            controller.spinTo(choice.index) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                if (choice.reason != CoverFlowPick.Reason.NONE) note = LandingNote(choice.index, choice.reason)
                val item = list.getOrNull(choice.index) ?: return@spinTo
                scope.launch { play(item, viewModel.songsOf(item), shuffled = true) }
            }
        }
    }

    val flipped = flipIndex >= 0
    val dim by remember { derivedStateOf { 1f - (1f - CoverFlowMath.FLIPPED_DIM_ALPHA) * (flip.value / 180f).coerceIn(0f, 1f) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)).height(8.dp))
        TopRow(
            landscape = landscape,
            kind = state.kind,
            onKind = ::selectKind,
            onBack = { if (flipped) closeFlip() else navController.popBackStack() },
            showPlayPause = currentSong != null,
            isPlaying = isPlaying,
            onPlayPause = { playerViewModel.playPause() },
        )
        if (!landscape) {
            Spacer(Modifier.height(12.dp))
            KindChips(kind = state.kind, onKind = ::selectKind, modifier = Modifier.padding(horizontal = Redesign.Gutter))
        }
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val density = LocalDensity.current
            val areaW = maxWidth
            val areaH = maxHeight
            val coverDp: Dp = if (landscape) minOf(areaW * 0.30f, areaH * 0.66f) else minOf(areaW * 0.66f, areaH * 0.62f)
            if (items.isEmpty()) {
                if (!state.loading) {
                    Text(
                        text = stringResource(
                            when (state.kind) {
                                CoverFlowKind.ALBUMS -> R.string.cover_flow_empty_albums
                                CoverFlowKind.PLAYLISTS -> R.string.cover_flow_empty_playlists
                                CoverFlowKind.ARTISTS -> R.string.cover_flow_empty_artists
                            }
                        ),
                        style = SubtitleStyle,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            } else {
                Carousel(
                    items = items,
                    controller = controller,
                    centre = centre,
                    coverDp = coverDp,
                    areaW = areaW,
                    areaH = areaH,
                    reflections = reflections,
                    flip = flip,
                    flipIndex = flipIndex,
                    dim = { dim },
                    back = back,
                    currentSongId = currentSong?.id,
                    onOpenFlip = ::openFlip,
                    onCloseFlip = ::closeFlip,
                    onPlay = { item, songs, start, shuffled -> play(item, songs, start, shuffled) },
                    densityScale = density.density,
                )
            }
        }
        val item = items.getOrNull(centre)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Redesign.Gutter)
                .graphicsLayer { alpha = dim },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (item != null) {
                FlexFitText(
                    text = item.title,
                    style = if (landscape) TitleStyleLandscape else TitleStyle,
                    color = flexColor(scheme.onSurface),
                    spec = TitleSpec,
                    policy = TitlePolicy,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = item.subtitle.ifEmpty { pluralStringResource(R.plurals.cover_flow_song_count, item.songCount, item.songCount) },
                    style = SubtitleStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                val landing = note
                Box(Modifier.heightIn(min = 18.dp), contentAlignment = Alignment.Center) {
                    if (landing != null && landing.index == centre) {
                        Text(
                            text = stringResource(noteText(landing.reason)),
                            style = NoteStyle,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(if (landscape) 4.dp else 8.dp))
        if (landscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Redesign.Gutter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Scrubber(controller, items, enabled = !flipped, modifier = Modifier.weight(1f))
                ShuffleButton(compact = true, enabled = !flipped && items.isNotEmpty(), onClick = ::shuffle)
            }
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).height(8.dp))
        } else {
            Scrubber(controller, items, enabled = !flipped, modifier = Modifier.padding(horizontal = Redesign.Gutter))
            Spacer(Modifier.height(12.dp))
            ShuffleButton(
                compact = false,
                enabled = !flipped && items.isNotEmpty(),
                onClick = ::shuffle,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).height(16.dp))
        }
    }
}

private fun noteText(reason: CoverFlowPick.Reason): Int = when (reason) {
    CoverFlowPick.Reason.FAVOURITE_AWAY -> R.string.cover_flow_note_favourite_away
    CoverFlowPick.Reason.FAVOURITE -> R.string.cover_flow_note_favourite
    CoverFlowPick.Reason.NEW_FROM_ARTIST -> R.string.cover_flow_note_new_from_artist
    CoverFlowPick.Reason.NEW, CoverFlowPick.Reason.NONE -> R.string.cover_flow_note_new
}

private fun isLowRam(context: Context): Boolean =
    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true

// ── Top row and chips ──

@Composable
private fun TopRow(
    landscape: Boolean,
    kind: CoverFlowKind,
    onKind: (CoverFlowKind) -> Unit,
    onBack: () -> Unit,
    showPlayPause: Boolean,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Redesign.HeaderButtonSize)
            .padding(horizontal = Redesign.Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cover_flow_back), onBack)
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.cover_flow_title),
            style = RedesignType.CompactTitle,
            color = scheme.onSurface,
            maxLines = 1,
            modifier = Modifier.semantics { heading() },
        )
        if (landscape) {
            Spacer(Modifier.width(16.dp))
            KindChips(kind = kind, onKind = onKind, modifier = Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (showPlayPause) {
            Spacer(Modifier.width(8.dp))
            RoundButton(
                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.cover_flow_play_pause),
                onClick = onPlayPause,
            )
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .springyPress(interaction)
            .size(Redesign.HeaderButtonSize)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun KindChips(kind: CoverFlowKind, onKind: (CoverFlowKind) -> Unit, modifier: Modifier = Modifier) {
    val labels = listOf(
        CoverFlowKind.ALBUMS to stringResource(R.string.cover_flow_albums),
        CoverFlowKind.PLAYLISTS to stringResource(R.string.cover_flow_playlists),
        CoverFlowKind.ARTISTS to stringResource(R.string.cover_flow_artists),
    )
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(0.dp),
    ) {
        itemsIndexed(labels, key = { _, it -> it.first.name }) { _, (k, label) ->
            RedesignFilterChip(label = label, selected = k == kind, onClick = { onKind(k) })
        }
    }
}

// ── The carousel ──

@Composable
private fun Carousel(
    items: List<CoverFlowItem>,
    controller: CoverFlowController,
    centre: Int,
    coverDp: Dp,
    areaW: Dp,
    areaH: Dp,
    reflections: Boolean,
    flip: Animatable<Float, AnimationVector1D>,
    flipIndex: Int,
    dim: () -> Float,
    back: CoverFlowBack?,
    currentSongId: String?,
    onOpenFlip: (Int) -> Unit,
    onCloseFlip: () -> Unit,
    onPlay: (CoverFlowItem, List<Song>, Song?, Boolean) -> Unit,
    densityScale: Float,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val sizePx = with(density) { coverDp.toPx() }
    val stepPx = sizePx * CoverFlowMath.FIRST_OFFSET
    val dragPx = sizePx * CoverFlowMath.DRAG_STEP
    val flat = controller.reduceMotion
    val blur = rememberMotionBlur(
        horizontal = true,
        positionPx = { controller.position * stepPx },
        enabled = !flat,
        minSpeedDpPerS = CoverFlowMath.BLUR_MIN_SPEED_DP_PER_S,
        fullSpeedDpPerS = CoverFlowMath.BLUR_FULL_SPEED_DP_PER_S,
        maxBucket = CoverFlowMath.BLUR_MAX_BUCKET,
    )
    val flipScale = minOf(
        CoverFlowMath.FLIP_MAX_SCALE,
        (areaW - 32.dp) / coverDp,
        (areaH - 16.dp) / coverDp,
    ).coerceAtLeast(1f)
    // The cover's centre sits at 46 % of the area; the card (cover + reflection) is centred, so shift it.
    val cardH = coverDp * (1f + CoverFlowMath.REFLECTION_GAP + CoverFlowMath.REFLECTION_HEIGHT)
    val shiftPx = with(density) { (areaH * 0.46f - areaH / 2 + cardH / 2 - coverDp / 2).toPx() }
    val pivotY = 0.5f / (1f + CoverFlowMath.REFLECTION_GAP + CoverFlowMath.REFLECTION_HEIGHT)
    val origin = remember(pivotY) { TransformOrigin(0.5f, pivotY) }
    val shape = remember(coverDp) { RoundedCornerShape(coverDp * CoverFlowMath.CORNER) }
    val flipped = flipIndex >= 0
    val context = LocalContext.current
    val requestSize = sizePx.roundToInt().coerceAtLeast(1)

    val nextLabel = stringResource(R.string.cover_flow_next)
    val previousLabel = stringResource(R.string.cover_flow_previous)
    val positionLabel = stringResource(R.string.cover_flow_position, centre + 1, items.size)
    val actions = remember(nextLabel, previousLabel, controller) {
        listOf(
            CustomAccessibilityAction(nextLabel) { controller.settleTo((CoverFlowMath.centreIndex(controller.position, controller.count) + 1).coerceAtMost(controller.count - 1), 0f); true },
            CustomAccessibilityAction(previousLabel) { controller.settleTo((CoverFlowMath.centreIndex(controller.position, controller.count) - 1).coerceAtLeast(0), 0f); true },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .motionBlur(blur)
            .semantics {
                stateDescription = positionLabel
                horizontalScrollAxisRange = ScrollAxisRange(
                    value = { controller.position.coerceAtLeast(0f) },
                    maxValue = { (controller.count - 1).coerceAtLeast(0).toFloat() },
                )
                scrollBy { x, _ ->
                    val c = CoverFlowMath.centreIndex(controller.position, controller.count)
                    val target = when {
                        x > 0f -> c + 1
                        x < 0f -> c - 1
                        else -> c
                    }.coerceIn(0, (controller.count - 1).coerceAtLeast(0))
                    controller.settleTo(target, 0f)
                    target != c
                }
                customActions = actions
            }
            .then(
                if (flipped) {
                    // Showing a back: a tap outside the card flips it round again.
                    Modifier.pointerInput(Unit) { detectTapGestures { onCloseFlip() } }
                } else {
                    Modifier.pointerInput(controller, sizePx, flat) {
                        val tracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val wasMoving = controller.isAnimating
                            controller.stop()
                            tracker.resetTracking()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var overSlop = 0f
                            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                change.consume()
                                overSlop = over
                            }
                            if (drag != null) {
                                controller.dragBy(-overSlop / dragPx)
                                tracker.addPosition(drag.uptimeMillis, drag.position)
                                horizontalDrag(drag.id) { change ->
                                    controller.dragBy(-change.positionChange().x / dragPx)
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    change.consume()
                                }
                                val velocity = -tracker.calculateVelocity().x / dragPx
                                controller.fling(velocity)
                            } else {
                                val up = currentEvent.changes.firstOrNull { it.id == down.id }
                                val tapped = up != null && !up.pressed && !wasMoving
                                if (tapped) {
                                    val dx = (down.position.x - size.width / 2f) / sizePx
                                    val index = CoverFlowMath.hitIndex(dx, controller.position, controller.count, flat)
                                    if (index == CoverFlowMath.centreIndex(controller.position, controller.count)) {
                                        val dy = down.position.y - (size.height / 2f + shiftPx - (cardH.toPx() - coverDp.toPx()) / 2f)
                                        if (abs(dy) <= sizePx / 2f) onOpenFlip(index)
                                    } else if (index >= 0) {
                                        controller.settleTo(index, 0f)
                                    }
                                } else {
                                    controller.settleNearest()
                                }
                            }
                        }
                    }
                }
            ),
    ) {
        val start = CoverFlowMath.windowStart(centre)
        val end = CoverFlowMath.windowEnd(centre, items.size)
        for (i in start..end) {
            val item = items[i]
            key(item.key) {
                val isFlipCard = i == flipIndex
                val painter = rememberAsyncImagePainter(
                    model = remember(item.artUri, requestSize) {
                        item.artUri?.let {
                            ImageRequest.Builder(context).data(it).size(requestSize, requestSize).crossfade(false).build()
                        }
                    },
                    contentScale = ContentScale.Crop,
                )
                // Flips over to the back at 90 degrees; derived, so the flip itself recomposes nothing in between.
                val showBack by remember(isFlipCard) { derivedStateOf { isFlipCard && flip.value >= 90f } }
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                // Draw order from the centre outwards; read at placement, so moving costs no recomposition.
                                val c = CoverFlowMath.centreIndex(controller.position, controller.count)
                                placeable.place(0, 0, zIndex = if (isFlipCard) 1f else CoverFlowMath.zIndex(i, c))
                            }
                        }
                        .graphicsLayer {
                            val d = i - controller.position
                            val angle = if (isFlipCard) flip.value else 0f
                            val progress = angle / 180f
                            translationX = CoverFlowMath.offsetX(d, flat) * sizePx
                            translationY = shiftPx
                            var s = CoverFlowMath.scale(d, flat)
                            if (isFlipCard) s *= 1f + (flipScale - 1f) * progress
                            scaleX = s
                            scaleY = s
                            var a = CoverFlowMath.alpha(d)
                            if (flat) {
                                rotationY = 0f
                                if (isFlipCard) a *= abs(1f - angle / 90f)
                            } else {
                                // Two halves: the front turns 0..90, then the back comes round from -90 to 0.
                                rotationY = CoverFlowMath.rotationY(d, false) + if (angle < 90f) angle else angle - 180f
                            }
                            alpha = if (isFlipCard) a else a * dim()
                            cameraDistance = CoverFlowMath.CAMERA_DISTANCE * densityScale
                            transformOrigin = origin
                        }
                        .semantics {
                            traversalIndex = i.toFloat()
                            contentDescription = item.title + if (item.subtitle.isNotEmpty()) ", " + item.subtitle else ""
                        }
                        .then(
                            if (isFlipCard) Modifier else Modifier.semantics {
                                onClick(label = null) {
                                    val c = CoverFlowMath.centreIndex(controller.position, controller.count)
                                    if (i == c) onOpenFlip(i) else controller.settleTo(i, 0f)
                                    true
                                }
                            }
                        ),
                ) {
                    if (showBack) {
                        CoverBack(
                            item = item,
                            back = back,
                            painter = painter,
                            coverDp = coverDp,
                            shape = shape,
                            currentSongId = currentSongId,
                            onClose = onCloseFlip,
                            onPlay = onPlay,
                        )
                        Spacer(Modifier.height(cardH - coverDp))
                    } else {
                        CoverFront(item = item, painter = painter, coverDp = coverDp, shape = shape)
                        if (reflections && !isFlipCard) {
                            Spacer(Modifier.height(coverDp * CoverFlowMath.REFLECTION_GAP))
                            Reflection(painter = painter, coverDp = coverDp, shape = shape, background = scheme.surfaceContainerHigh)
                        } else {
                            Spacer(Modifier.height(cardH - coverDp))
                        }
                    }
                }
            }
        }
    }
}

private fun kindIcon(kind: CoverFlowKind): ImageVector = when (kind) {
    CoverFlowKind.ALBUMS -> Icons.Rounded.Album
    CoverFlowKind.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
    CoverFlowKind.ARTISTS -> Icons.Rounded.Person
}

@Composable
private fun CoverFront(item: CoverFlowItem, painter: AsyncImagePainter, coverDp: Dp, shape: RoundedCornerShape) {
    val scheme = MaterialTheme.colorScheme
    val loaded = item.artUri != null && painter.state is AsyncImagePainter.State.Success
    Box(
        modifier = Modifier
            .size(coverDp)
            .clip(shape)
            .background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Icon(kindIcon(item.kind), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(coverDp * 0.32f))
        }
        if (item.artUri != null) {
            Image(painter = painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * The soft reflection: the cover mirrored under itself, faded by a gradient mask. Its own offscreen layer is
 * recorded once (and again only when the art arrives); moving the carousel only moves the parent layer.
 */
@Composable
private fun Reflection(painter: AsyncImagePainter, coverDp: Dp, shape: RoundedCornerShape, background: Color) {
    Box(
        modifier = Modifier
            .size(coverDp, coverDp * CoverFlowMath.REFLECTION_HEIGHT)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                clip = true
            }
            .drawWithCache {
                val mask = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = CoverFlowMath.REFLECTION_ALPHA),
                    1f to Color.Transparent,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        Box(
            modifier = Modifier
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .requiredSize(coverDp)
                .graphicsLayer { scaleY = -1f }
                .clip(shape)
                .background(background),
        ) {
            Image(painter = painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** The back of a flipped cover: its tracks, Play and Shuffle. Tap the header (or outside) to flip it round again. */
@Composable
private fun CoverBack(
    item: CoverFlowItem,
    back: CoverFlowBack?,
    painter: AsyncImagePainter,
    coverDp: Dp,
    shape: RoundedCornerShape,
    currentSongId: String?,
    onClose: () -> Unit,
    onPlay: (CoverFlowItem, List<Song>, Song?, Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val songs = if (back?.key == item.key) back.songs else emptyList()
    val loading = back == null || back.key != item.key || back.loading
    Column(
        modifier = Modifier
            .size(coverDp)
            .clip(shape)
            .background(scheme.surfaceContainerHigh)
            // Swallow taps on the card itself so they do not reach the "tap outside" handler.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClickLabel = stringResource(R.string.cover_flow_flip_back), onClick = onClose)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (item.artUri != null) {
                    Image(painter = painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(kindIcon(item.kind), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = TrackTitleStyle, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.cover_flow_song_count, songs.size.takeIf { !loading } ?: item.songCount, songs.size.takeIf { !loading } ?: item.songCount),
                    style = TrackTimeStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cover_flow_flip_back), tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BackAction(
                icon = Icons.Rounded.PlayArrow,
                label = stringResource(R.string.cover_flow_play),
                container = scheme.primary,
                content = scheme.onPrimary,
                enabled = songs.isNotEmpty(),
                onClick = { onPlay(item, songs, null, false) },
                modifier = Modifier.weight(1f),
            )
            BackAction(
                icon = Icons.Rounded.Shuffle,
                label = stringResource(R.string.cover_flow_shuffle),
                container = scheme.secondaryContainer,
                content = scheme.onSecondaryContainer,
                enabled = songs.isNotEmpty(),
                onClick = { onPlay(item, songs, null, true) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        if (loading || songs.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (loading) R.string.cover_flow_loading else R.string.cover_flow_no_songs),
                    style = TrackTitleStyle,
                    color = scheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                    val current = song.id == currentSongId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlay(item, songs, song, false) }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = TrackNumberStyle,
                            color = if (current) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.width(24.dp),
                        )
                        Text(
                            text = song.title,
                            style = TrackTitleStyle,
                            color = if (current) scheme.primary else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(formatDuration(song.duration), style = TrackTimeStyle, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackAction(
    icon: ImageVector,
    label: String,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .springyPress(interaction)
            .height(36.dp)
            .clip(CircleShape)
            .background(container.copy(alpha = if (enabled) 1f else 0.5f))
            .clickable(interactionSource = interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = TrackTitleStyle, color = content, maxLines = 1)
    }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return if (s < 10) "$m:0$s" else "$m:$s"
}

// ── Scrubber ──

/**
 * A thin M3-style slider for jumping through hundreds of covers: 4 dp track (surfaceContainerHighest, active part
 * primary), a 4 x 20 dp thumb (4 x 28 while scrubbing), 44 dp touch height. While scrubbing, a 56 dp primary bubble
 * 12 dp above the thumb shows the letter of the cover in the middle. Drawn from the carousel's position; no
 * recomposition while it moves.
 */
@Composable
private fun Scrubber(controller: CoverFlowController, items: List<CoverFlowItem>, enabled: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var scrubbing by remember { mutableStateOf(false) }
    val letter by remember(items) {
        derivedStateOf { items.getOrNull(CoverFlowMath.centreIndex(controller.position, controller.count))?.letter.orEmpty() }
    }
    val label = stringResource(R.string.cover_flow_scrubber)
    val count = items.size
    val track = scheme.surfaceContainerHighest
    val active = scheme.primary
    val trackHeight = with(density) { 4.dp.toPx() }
    val thumbWidth = with(density) { 4.dp.toPx() }
    val thumbRest = with(density) { 20.dp.toPx() }
    val thumbActive = with(density) { 28.dp.toPx() }
    val gap = with(density) { 6.dp.toPx() }
    val bubble = 56.dp
    val bubblePx = with(density) { bubble.toPx() }
    var widthPx by remember { mutableStateOf(0f) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = CoverFlowMath.centreIndex(controller.position, controller.count).toFloat(),
                    range = 0f..(count - 1).coerceAtLeast(0).toFloat(),
                    steps = (count - 2).coerceAtLeast(0),
                )
                setProgress { value ->
                    controller.settleTo(value.roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0)), 0f)
                    true
                }
            }
            .then(
                if (!enabled || count <= 1) Modifier else Modifier.pointerInput(count) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        scrubbing = true
                        controller.scrubTo(CoverFlowMath.scrubberIndex(down.position.x, size.width.toFloat(), count))
                        down.consume()
                        try {
                            horizontalDrag(down.id) { change ->
                                controller.scrubTo(CoverFlowMath.scrubberIndex(change.position.x, size.width.toFloat(), count))
                                change.consume()
                            }
                        } finally {
                            scrubbing = false
                        }
                    }
                }
            )
            .onSizeChanged { widthPx = it.width.toFloat() }
            .drawBehind {
                val f = CoverFlowMath.scrubberFraction(controller.position, controller.count)
                val x = f * size.width
                val cy = size.height / 2f
                val r = CornerRadius(trackHeight / 2f)
                // Inactive right of the thumb, active left of it, each stopping [gap] short of it (M3 slider).
                if (x + gap < size.width) {
                    drawRoundRect(track, Offset(x + gap, cy - trackHeight / 2f), Size(size.width - x - gap, trackHeight), r)
                }
                if (x - gap > 0f) {
                    drawRoundRect(active, Offset(0f, cy - trackHeight / 2f), Size(x - gap, trackHeight), r)
                }
                val h = if (scrubbing) thumbActive else thumbRest
                drawRoundRect(active, Offset(x - thumbWidth / 2f, cy - h / 2f), Size(thumbWidth, h), CornerRadius(thumbWidth / 2f))
            },
    ) {
        if (scrubbing && letter.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .offset {
                        val f = CoverFlowMath.scrubberFraction(controller.position, controller.count)
                        val x = (f * widthPx - bubblePx / 2f).roundToInt()
                        // Bubble bottom 12 dp above the scrubbing thumb's top (22 - 14 dp from the row's top).
                        IntOffset(x, ((22.dp - 14.dp - 12.dp).toPx() - bubblePx).roundToInt())
                    }
                    .size(bubble)
                    .clip(CircleShape)
                    .background(scheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter, style = LetterStyle, color = scheme.onPrimary)
            }
        }
    }
}

// ── Shuffle ──

@Composable
private fun ShuffleButton(compact: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val cd = stringResource(R.string.cover_flow_shuffle_cd)
    Row(
        modifier = modifier
            .springyPress(interaction)
            .height(if (compact) 48.dp else 64.dp)
            .then(if (compact) Modifier else Modifier.widthIn(min = 200.dp))
            .clip(if (compact) ShuffleCompactShape else ShufflePillShape)
            .background(if (enabled) scheme.primary else scheme.primary.copy(alpha = 0.5f))
            .clickable(interactionSource = interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = cd }
            .padding(horizontal = if (compact) 18.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(if (compact) 22.dp else 26.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.cover_flow_shuffle), style = ShuffleLabelStyle, color = scheme.onPrimary, maxLines = 1)
    }
}
