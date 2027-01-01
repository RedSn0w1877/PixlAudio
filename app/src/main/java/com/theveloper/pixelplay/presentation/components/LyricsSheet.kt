package com.theveloper.pixelplay.presentation.components

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.dataStore
import com.theveloper.pixelplay.data.repository.LyricsSearchResult
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.TintCache
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsControlActions
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsControlsBottom
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsDetailsDialog
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsMenu
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsMenuActions
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsMenuCard
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsPageControls
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsPageHead
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsResetDialog
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.LyricsTranslate
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.SingStageHost
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.SingStageState
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.behindStage
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.isTimedByListener
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPlayerProgressState
import com.theveloper.pixelplay.presentation.components.subcomps.FetchLyricsDialog
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsView
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.lyrics.LyricsFontCoverage
import com.theveloper.pixelplay.presentation.lyrics.background.LyricsArtworkBackground
import com.theveloper.pixelplay.presentation.lyrics.background.rememberLyricsBackgroundState
import com.theveloper.pixelplay.presentation.lyrics.lyricsEdgeFade
import com.theveloper.pixelplay.presentation.lyrics.model.LyricsDisplay
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyrics
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import com.theveloper.pixelplay.presentation.lyrics.model.plainLinesFor
import com.theveloper.pixelplay.presentation.lyrics.model.resolveLyricsDisplay
import com.theveloper.pixelplay.presentation.lyrics.model.sanitizeLyricLineText
import com.theveloper.pixelplay.presentation.lyrics.rememberLyricsClock
import com.theveloper.pixelplay.presentation.lyrics.rememberLyricsEngine
import com.theveloper.pixelplay.presentation.model.LocalDeveloperMode
import com.theveloper.pixelplay.presentation.viewmodel.LyricsSearchUiState
import com.theveloper.pixelplay.presentation.viewmodel.LyricsTranslateUiState
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.LyricsDisplayFamily
import com.theveloper.pixelplay.ui.theme.accentFill
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import com.theveloper.pixelplay.utils.MultiLangRomanizer
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LyricsSheet(
    stablePlayerStateFlow: StateFlow<StablePlayerState>,
    playbackPositionFlow: StateFlow<Long>,
    // Frame-accurate, speed-aware position for the karaoke lyrics (main thread, every frame).
    positionProvider: LongSource = LongSource { playbackPositionFlow.value },
    // Render-ready synced lyrics (built off-thread by LyricsStateHolder); null = build here.
    preparedLyricsFlow: StateFlow<PreparedLyrics?>? = null,
    studioInstrumentalActiveFlow: StateFlow<Boolean> = MutableStateFlow(false),
    /** The no-lyrics card's "Play original" (Sing's own path: toggles the instrumental off). */
    onToggleStudioInstrumental: () -> Unit = {},
    onPlayInstrumental: (String) -> Unit = {},
    /** The Translate button's on-device translation state (LyricsTranslationStateHolder). */
    translationStateFlow: StateFlow<LyricsTranslateUiState>? = null,
    /** The Sing button (LyricsSingStateHolder). */
    singUiFlow: StateFlow<SingUi>? = null,
    /** Sing: vocals off / on, rendering the instrumental first when there is none. */
    onSing: () -> Unit = {},
    /** While the stage of Sing is open the song does not change over by itself. */
    onHoldSing: (Boolean) -> Unit = {},
    /**
     * Keeps the screen on while the lyrics are open (owner decision: always, paused too). The full
     * player stays composed when it collapses, so the caller passes false while it is collapsed:
     * lyrics left open must not keep the library awake.
     */
    screenAwake: Boolean = true,
    lyricsSearchUiState: LyricsSearchUiState,
    resetLyricsForCurrentSong: () -> Unit,
    onSearchLyrics: (Boolean) -> Unit,
    onPickResult: (LyricsSearchResult) -> Unit,
    onManualSearch: (String, String?) -> Unit,
    onImportLyrics: () -> Unit,
    onDismissLyricsSearch: () -> Unit,
    lyricsSyncOffset: Int,
    onLyricsSyncOffsetChange: (Int) -> Unit,
    lyricsTextStyle: TextStyle,
    /** What the moving artwork and the dialogs wear. */
    colorScheme: ColorScheme,
    /** What the buttons wear: the cover's dark colours, in both themes. */
    page: PageScheme,
    onBackClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    immersiveLyricsEnabled: Boolean,
    immersiveLyricsTimeout: Long,
    isImmersiveTemporarilyDisabled: Boolean,
    onSetImmersiveTemporarilyDisabled: (Boolean) -> Unit,
    onSaveLyricsToFile: (Song, Lyrics, Boolean) -> Unit,
    onTranslateViaAi: () -> Unit,
    // For its menu
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    isFavoriteProvider: () -> Boolean,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the "sync it yourself" editor; null hides its entry points (e.g. while casting). */
    onSyncYourself: (() -> Unit)? = null,
    /** Looks the song's lyrics up again (the not-found state's "Try again"); null hides the button. */
    onRetryLyrics: (() -> Unit)? = null,
    /** The user closed the "Make the words light up" chip for this song. */
    syncChipDismissed: Boolean = true,
    onDismissSyncChip: () -> Unit = {},
    swipeThreshold: Dp = 100.dp,
    // Kept for source compatibility; the karaoke view anchors and animates lines itself.
    @Suppress("UNUSED_PARAMETER") highlightZoneFraction: Float = 0.08f,
    @Suppress("UNUSED_PARAMETER") highlightOffsetDp: Dp = 32.dp,
    @Suppress("UNUSED_PARAMETER") autoscrollAnimationSpec: AnimationSpec<Float>? = null
) {
    // The State object is held, never read in this body: each field below is derived, so the sheet
    // recomposes only when one it shows changes (not on buffering flips, index, shuffle, …).
    val playerState = stablePlayerStateFlow.collectAsStateWithLifecycle()
    val studioInstrumentalActive by studioInstrumentalActiveFlow.collectAsStateWithLifecycle()
    val isLoadingLyrics by remember(playerState) { derivedStateOf { playerState.value.isLoadingLyrics } }
    val lyrics by remember(playerState) { derivedStateOf { playerState.value.lyrics } }
    val isPlaying by remember(playerState) { derivedStateOf { playerState.value.isPlaying } }
    val currentSong by remember(playerState) { derivedStateOf { playerState.value.currentSong } }
    val totalDuration by remember(playerState) { derivedStateOf { playerState.value.totalDuration } }
    val isShuffleTransitionInProgress by remember(playerState) {
        derivedStateOf { playerState.value.isShuffleTransitionInProgress }
    }

    val hasTranslatedLyrics = remember(lyrics) {
        // Translated lyrics read same timestamp on the lrc, not possible in plain type lyrics
        lyrics?.synced?.any { !it.translation.isNullOrBlank() } == true
    }

    val hasRomanizedLyrics = remember(lyrics) {
        val hasSynced = lyrics?.synced?.any { !it.romanization.isNullOrBlank() } == true
        val hasPlain = lyrics?.plain?.any { line ->
            MultiLangRomanizer.isScriptThatNeedsRomanization(line)
        } == true
        hasSynced || hasPlain
    }

    val context = LocalContext.current

    // The lyrics look preferences, read through the helper the sync editor's Preview shares.
    val appearancePrefs by com.theveloper.pixelplay.presentation.lyrics.rememberLyricsAppearancePrefs()
    val lyricsAlignment = appearancePrefs.alignment
    val showLyricsTranslation = appearancePrefs.showTranslation
    val showLyricsRomanization = appearancePrefs.showRomanization

    val coroutineScope = rememberCoroutineScope()

    // The screen stays on while the lyrics are open, playing or paused (owner decision; the old
    // opt-in "Keep screen on" switch and its preference are gone). View.keepScreenOn only acts
    // while the window is visible, so leaving the app needs no lifecycle handling. It is the
    // view flag on purpose, not the window flag the sync editor holds for its own session:
    // clearing this one on dispose can never end the editor's.
    val view = LocalView.current
    DisposableEffect(view, screenAwake) {
        view.keepScreenOn = screenAwake
        onDispose { view.keepScreenOn = false }
    }

    var showFetchLyricsDialog by remember { mutableStateOf(false) }
    // Flag to prevent dialog from showing briefly after reset
    var wasResetTriggered by remember { mutableStateOf(false) }
    // Save lyrics dialog state
    var showSaveLyricsDialog by remember { mutableStateOf(false) }
    var showSyncControls by remember { mutableStateOf(false) }

    // Synced vs plain is automatic: synced when there are synced lines.
    val showSyncedLyrics: Boolean? = remember(lyrics) {
        when (resolveLyricsDisplay(lyrics, plainOverride = false)) {
            LyricsDisplay.SYNCED -> true
            LyricsDisplay.PLAIN -> false
            LyricsDisplay.NONE -> null
        }
    }

    val hasSyncedLyrics = remember(lyrics) {
        !lyrics?.synced.isNullOrEmpty()
    }

    // Line-only or plain lyrics can be word-synced by hand ("sync it yourself").
    val lyricsLackWordTiming = remember(lyrics) {
        val current = lyrics
        current != null &&
            current.document?.metadata?.source != com.theveloper.pixelplay.data.lyrics.sync.LyricsTapSync.SOURCE_USER &&
            current.synced.orEmpty().none { !it.words.isNullOrEmpty() } &&
            current.document?.lines.orEmpty().none { it.syllables.isNotEmpty() } &&
            (!current.synced.isNullOrEmpty() || !current.plain.isNullOrEmpty())
    }
    val showSyncChip = onSyncYourself != null && !syncChipDismissed && lyricsLackWordTiming

    // Immersive Mode State
    var immersiveMode by remember { mutableStateOf(false) }
    // Last touch, kept out of composition: every pointer-down and every drag event writes it,
    // and an observed state here would recompose the whole sheet on each of them.
    val lastInteractionAt = remember { longArrayOf(SystemClock.uptimeMillis()) }
    val menu = rememberButtonWindow(WindowKind.CARD)
    val translateMenu = rememberButtonWindow(WindowKind.CARD)
    var showResetDialog by remember { mutableStateOf(false) }
    var showDetailsDialog by remember { mutableStateOf(false) }

    // Swipe Gesture State
    val hapticFeedback = LocalHapticFeedback.current
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var isSwipeActive by remember { mutableStateOf(false) }
    var hasTriggeredAction by remember { mutableStateOf(false) }
    val swipeThresholdPx = with(LocalDensity.current) { swipeThreshold.toPx() }
    val overlayTranslation = remember { Animatable(0f) }
    // Overlay progress, written straight from each drag event (no coroutine per move event, so
    // the overlay moves in the finger's frame) and by the release tween below.
    val swipeProgress = remember { mutableFloatStateOf(0f) }
    val swipeRelease = remember { arrayOfNulls<Job>(1) }
    // Thresholds of the per-event drag state: composition only hears when they flip.
    val swipeOverlayVisible by remember { derivedStateOf { isSwipeActive || swipeProgress.floatValue > 0f } }
    val swipeTowardsNext by remember { derivedStateOf { dragOffset < 0 } }

    // Auto-hide controls logic
    // One long-lived timer per mode: it sleeps until the last touch is `timeout` old instead of
    // restarting on every touch. Showing the controls (immersiveMode → false) re-arms it.
    LaunchedEffect(immersiveLyricsEnabled, showSyncedLyrics, isImmersiveTemporarilyDisabled, immersiveMode) {
        if (immersiveLyricsEnabled && showSyncedLyrics == true && !isImmersiveTemporarilyDisabled) {
            if (!immersiveMode) {
                while (true) {
                    // Not under an open menu, and not for somebody who finds the buttons by ear.
                    if (menu.isOpen || translateMenu.isOpen || context.isReadOut()) lastInteractionAt[0] = SystemClock.uptimeMillis()
                    val remaining = immersiveLyricsTimeout - (SystemClock.uptimeMillis() - lastInteractionAt[0])
                    if (remaining <= 0L) {
                        immersiveMode = true
                        break
                    }
                    delay(remaining)
                }
            }
        } else {
            immersiveMode = false
        }
    }

    // El estilo llega con `fontFamily = null` a propósito (ver FullPlayerContent). Se usa la
    // fuente de las letras solo cuando esta canción entera está cubierta por ella (su mapa de
    // caracteres real: latín, acentos, vietnamita, comillas; ver LyricsFontCoverage); en cuanto
    // aparece un carácter que no lo está (hangul, kana, cirílico...), esa canción se queda con la
    // fuente del sistema. Se decide una vez por canción y no por línea, para que una misma letra
    // no mezcle dos tipografías.
    val lyricsFontFamily = remember(lyrics) {
        val loaded = lyrics // `lyrics` es una propiedad delegada: no admite smart cast.
        if (loaded != null && LyricsFontCoverage.isCovered(loaded)) LyricsDisplayFamily else null
    }

    // ─── Karaoke lyrics: model, clock, engine, look ─────────────────────────
    val localPreparedFlow = remember(preparedLyricsFlow) {
        if (preparedLyricsFlow != null) null else MutableStateFlow<PreparedLyrics?>(null)
    }
    if (localPreparedFlow != null) {
        LaunchedEffect(lyrics) {
            val source = lyrics
            localPreparedFlow.value = if (source == null) null else withContext(Dispatchers.Default) {
                runCatching { PreparedLyricsBuilder.build(source) }.getOrNull()
            }
        }
    }
    val preparedLyrics by (preparedLyricsFlow ?: localPreparedFlow!!).collectAsStateWithLifecycle()

    // Song change: the outgoing lines fade out in place (their clock frozen) instead of being cut,
    // then the next song's lines cascade in from below. `shownPrepared` is what is on screen.
    var shownPrepared by remember { mutableStateOf(preparedLyrics) }
    val shownSongId = remember { mutableStateOf(currentSong?.id) }
    val karaokeFade = remember { Animatable(1f) }
    val lastModeSynced = remember { booleanArrayOf(true) }
    SideEffect { showSyncedLyrics?.let { lastModeSynced[0] = it } }
    LaunchedEffect(preparedLyrics) {
        val next = preparedLyrics
        if (next != null) {
            karaokeFade.snapTo(1f)
            shownSongId.value = stablePlayerStateFlow.value.currentSong?.id
            shownPrepared = next
        } else if (shownPrepared != null) {
            if (lastModeSynced[0]) {
                karaokeFade.animateTo(0f, tween(SONG_CHANGE_FADE_MS, easing = FastOutLinearInEasing))
            }
            shownPrepared = null
            karaokeFade.snapTo(1f)
        }
    }

    val reduceMotion = remember(context) { readReduceMotion(context) }
    // The controls are there when the page opens, like all of it.
    val controlsVisibility = remember { Animatable(1f) }
    val awake by rememberUpdatedState(screenAwake)
    val progress = rememberPlayerProgressState(
        songId = currentSong?.id.orEmpty(),
        positionSource = positionProvider,
        reportedDurationMs = totalDuration,
        songDurationMs = currentSong?.duration ?: 0L,
        isPlaying = { isPlaying },
        // No frame loop behind buttons that are gone, or in a player that is closed.
        isVisible = { awake && controlsVisibility.value > 0.001f },
        isLive = { true },
        reduceMotion = reduceMotion,
    )

    val currentPositionProvider by rememberUpdatedState(positionProvider)
    val syncOffsetState = rememberUpdatedState(lyricsSyncOffset)
    val lastRawPosition = remember { longArrayOf(0L) }
    val lyricsClock = rememberLyricsClock(
        positionProvider = {
            if (stablePlayerStateFlow.value.currentSong?.id != shownSongId.value) {
                // The lines on screen belong to the previous song: hold them still while they fade.
                lastRawPosition[0]
            } else {
                // While the seek bar is being dragged the lyrics follow the finger.
                val raw = progress.fingerMs() ?: currentPositionProvider.getAsLong()
                lastRawPosition[0] = raw
                raw
            }
        },
        offsetMsProvider = { syncOffsetState.value.toLong() }
    )
    val lyricsEngine = rememberLyricsEngine(lyricsClock)
    // The page opens finished: lines that are there already stand in their places from the first frame on,
    // and run at the song's pace while the window around them still grows. Those of the next song come up
    // from below as ever.
    remember(lyricsEngine) { shownPrepared?.let { lyricsEngine.setLyrics(it, animateIn = false) } }
    val backgroundState = rememberLyricsBackgroundState()
    val highContrast = appearancePrefs.highContrast
    val karaokeAppearance = remember(lyricsFontFamily, lyricsTextStyle.fontSize, backgroundState.isBrightArt, appearancePrefs) {
        appearancePrefs.toAppearance(lyricsFontFamily, lyricsTextStyle.fontSize, backgroundState.isBrightArt)
    }
    // Plain (unsynced) lyrics: 20 sp, weight 500, white at 0.85, normal scroll (§1.1).
    val plainLyricsStyle = remember(lyricsFontFamily, karaokeAppearance.textScale) {
        val plainSize = (PLAIN_LYRICS_TEXT_SP * karaokeAppearance.textScale.coerceIn(0.6f, 2f)).sp
        TextStyle(
            fontFamily = com.theveloper.pixelplay.ui.theme.lyricsFamilyAtSize(lyricsFontFamily, plainSize),
            fontWeight = FontWeight.Medium,
            fontSize = plainSize,
            lineHeight = 1.35.em,
            letterSpacing = (-0.005).em
        )
    }

    fun resetImmersiveTimer() {
        lastInteractionAt[0] = SystemClock.uptimeMillis()
        // Same-value writes are no-ops for snapshot state, so this costs nothing while visible.
        immersiveMode = false
    }

    fun setShowTranslation(enabled: Boolean) {
        resetImmersiveTimer()
        coroutineScope.launch {
            context.dataStore.edit { preferences ->
                preferences[booleanPreferencesKey("show_lyrics_translation")] = enabled
            }
        }
    }

    fun setShowRomanization(enabled: Boolean) {
        resetImmersiveTimer()
        coroutineScope.launch {
            context.dataStore.edit { preferences ->
                preferences[booleanPreferencesKey("show_lyrics_romanization")] = enabled
            }
        }
    }

    // ─── Translate · Sing ───────────────────────────────────────────────────
    // Both count as touching the screen, so immersive mode never hides the controls right after.
    val translateSwitch = LyricsTranslate(
        on = hasTranslatedLyrics && showLyricsTranslation,
        available = hasSyncedLyrics,
        hasRomanization = hasRomanizedLyrics,
        showsRomanization = showLyricsRomanization,
    )
    val onTranslateTap: () -> Unit = {
        resetImmersiveTimer()
        when {
            // Plain-only lyrics have no lines to pair a translation with (as on iPhone); the long
            // press still offers Translate via AI.
            !hasSyncedLyrics -> Toast.makeText(
                context,
                context.getString(R.string.lyrics_translate_needs_synced),
                Toast.LENGTH_SHORT
            ).show()
            hasTranslatedLyrics -> setShowTranslation(!showLyricsTranslation)
            // No translation yet: translate with AI (the on-device translator was removed).
            else -> onTranslateViaAi()
        }
    }
    val onTranslateViaAiTap: () -> Unit = {
        resetImmersiveTimer()
        onTranslateViaAi()
    }
    val singStage = remember(coroutineScope) { SingStageState(coroutineScope) }
    val onSingTap: () -> Unit = {
        resetImmersiveTimer()
        singStage.isAskedFor = true
        onSing()
    }
    val idleTranslation = remember { MutableStateFlow(LyricsTranslateUiState()) }
    val idleSing = remember { MutableStateFlow(SingUi()) }

    LaunchedEffect(currentSong, lyrics, isLoadingLyrics) {
        if (lyrics != null || isLoadingLyrics) {
            showFetchLyricsDialog = false
            wasResetTriggered = false
        }
    }

    if (showFetchLyricsDialog) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes
        ) {
            FetchLyricsDialog(
                uiState = lyricsSearchUiState,
                currentSong = currentSong,
                onConfirm = onSearchLyrics,
                onPickResult = onPickResult,
                onManualSearch = onManualSearch,
                onDismiss = {
                    showFetchLyricsDialog = false
                    onDismissLyricsSearch()
                },
                onImport = onImportLyrics
            )
        }
    }

    // Save Lyrics Dialog
    if (showSaveLyricsDialog && lyrics != null && currentSong != null) {
        val hasSynced = !lyrics?.synced.isNullOrEmpty()
        val hasPlain = !lyrics?.plain.isNullOrEmpty()
        
        AdaptiveAlertDialog(
            onDismissRequest = { showSaveLyricsDialog = false },
            title = { Text(stringResource(R.string.lyrics_save_dialog_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.lyrics_save_dialog_message))
                    Spacer(modifier = Modifier.height(16.dp))
                    if (hasSynced) {
                        FilledTonalButton(
                            onClick = {
                                showSaveLyricsDialog = false
                                onSaveLyricsToFile(
                                    currentSong!!,
                                    lyrics!!,
                                    true
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.lyrics_save_synced))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (hasPlain) {
                        OutlinedButton(
                            onClick = {
                                showSaveLyricsDialog = false
                                onSaveLyricsToFile(
                                    currentSong!!,
                                    lyrics!!,
                                    false
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.lyrics_save_plain))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSaveLyricsDialog = false }) {
                    Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    

    // ─── Buttons: colours, immersive show/hide ──────────────────────────────
    val strongText = LocalHighContrastText.current || highContrast
    val colors = remember(page, strongText) { PageColors(page, dark = true, strongText) }
    val density = LocalDensity.current
    // Plain lyrics start at the top for every song.
    val staticListState = remember(currentSong?.id) { LazyListState() }

    // Immersive show/hide is one value, read only in draw / layer blocks, so nothing re-lays out and the
    // lyrics viewport never changes size.
    LaunchedEffect(immersiveMode, reduceMotion) {
        controlsVisibility.animateTo(
            if (immersiveMode) 0f else 1f,
            if (reduceMotion) tween(120) else spring(dampingRatio = 1f, stiffness = 420f)
        )
    }
    val controlsPresent by remember { derivedStateOf { controlsVisibility.value > 0.001f } }
    val karaokeAlpha: () -> Float = remember { { karaokeFade.value } }
    var controlsHeightPx by remember { mutableFloatStateOf(0f) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        isSwipeActive = true
                        hasTriggeredAction = false
                        dragOffset = 0f
                        resetImmersiveTimer()
                        swipeRelease[0]?.cancel()
                        swipeProgress.floatValue = 0f
                    },
                    onDragEnd = {
                        isSwipeActive = false
                        val committed = abs(dragOffset) > swipeThresholdPx && !hasTriggeredAction

                        if (committed) {
                            if (dragOffset > 0) onPrev() else onNext()
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        }

                        val from = swipeProgress.floatValue
                        swipeRelease[0] = coroutineScope.launch {
                            animate(from, 0f, animationSpec = tween(200)) { v, _ -> swipeProgress.floatValue = v }
                            dragOffset = 0f
                        }
                    },
                    onDragCancel = {
                        isSwipeActive = false
                        dragOffset = 0f
                        val from = swipeProgress.floatValue
                        swipeRelease[0] = coroutineScope.launch {
                            animate(from, 0f, animationSpec = tween(200)) { v, _ -> swipeProgress.floatValue = v }
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        resetImmersiveTimer()

                        if (!hasTriggeredAction) {
                            dragOffset += dragAmount.x
                            val progress = (abs(dragOffset) / swipeThresholdPx).coerceIn(0f, 1f)

                            swipeProgress.floatValue = progress
                        }
                    }
                )
            },
        // Full-bleed animated artwork behind everything (drawn below); the Scaffold stays clear.
        containerColor = Color.Transparent,
        contentColor = Color.White,
    ) { paddingValues ->
        val statusTop = paddingValues.calculateTopPadding()
        val navBottom = paddingValues.calculateBottomPadding()
        // Everything above this is chrome (status bar, header, the sync chip): lyrics are fully
        // hidden there and fade in over the next [LyricsTopFade], so they dissolve before they
        // reach the header instead of being cut by it.
        val topChrome = statusTop + LyricsHeaderInset + if (showSyncChip) SyncChipInset else 0.dp
        // The bottom chrome's current height (px): the buttons, or the quiet edge that stays when they are
        // gone. Read in the draw phase only.
        val quietBottom = navBottom + QuietBottom
        val bottomChromePx: () -> Float = remember(quietBottom, density) {
            val quietPx = with(density) { quietBottom.toPx() };
            { max(controlsHeightPx * controlsVisibility.value, quietPx * (1f - controlsVisibility.value)) }
        }
        val listPadding = remember(topChrome, density) {
            LyricsListPadding(
                top = topChrome + LyricsTopFade,
                horizontal = 24.dp,
                bottom = { with(density) { controlsHeightPx.toDp() } + LyricsBottomFade }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(remember(singStage) { Modifier.behindStage(singStage) })
                // Any touch anywhere keeps the controls up (observed, never consumed).
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.changedToDown() }) resetImmersiveTimer()
                        }
                    }
                }
        ) {
            LyricsArtworkBackground(
                artUri = currentSong?.albumArtUriString,
                modifier = Modifier
                    .matchParentSize(),
                state = backgroundState,
                colorScheme = colorScheme
            )

            // The page's own dark colour comes up behind the buttons, over bright or busy art.
            Spacer(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val high = (controlsHeightPx + ShadeExtra.toPx()).coerceAtMost(size.height)
                        val top = size.height - high
                        // One white gradient for all colours; the tint is the page's.
                        val shade = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = 0.78f),
                            1f to Color.White.copy(alpha = 0.95f),
                            startY = top,
                            endY = size.height
                        )
                        val tint = TintCache()
                        onDrawBehind {
                            drawRect(
                                shade,
                                topLeft = Offset(0f, top),
                                size = Size(size.width, high),
                                alpha = controlsVisibility.value.coerceIn(0f, 1f),
                                colorFilter = tint.of(colors.scheme().surface)
                            )
                        }
                    }
            )

            // ─── Lyrics (full-bleed, under the chrome) ───────────────────────
            val karaoke = shownPrepared
            val showKaraoke = karaoke != null &&
                (showSyncedLyrics == true || (showSyncedLyrics == null && preparedLyrics == null))
            if (showKaraoke && karaoke != null) {
                KaraokeLyricsView(
                    prepared = karaoke,
                    clock = lyricsClock,
                    engine = lyricsEngine,
                    isPlaying = isPlaying,
                    songKey = shownSongId.value,
                    appearance = karaokeAppearance,
                    topInset = topChrome,
                    topFadeLength = LyricsTopFade,
                    bottomInsetPx = bottomChromePx,
                    bottomFadeLength = LyricsBottomFade,
                    fadeAlpha = karaokeAlpha,
                    onInteraction = { resetImmersiveTimer() },
                    onSeekLine = { line ->
                        onSeekTo(
                            resolveSeekPositionMs(
                                lineTimeMs = line.startMs,
                                lyricsSyncOffsetMs = lyricsSyncOffset
                            )
                        )
                        resetImmersiveTimer()
                    },
                    footer = if (lyrics?.areFromRemote == true) {
                        {
                            Text(
                                text = lyrics?.document?.metadata?.source?.let { "Lyrics: $it" } ?: "Online lyrics",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.5f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 16.dp)
                            )
                        }
                    } else null,
                    modifier = Modifier.fillMaxSize()
                )
            }

            when (showSyncedLyrics) {
                null -> LyricsStatusContent(
                    isLoading = isLoadingLyrics,
                    song = currentSong,
                    colorScheme = colorScheme,
                    accent = colors.target.accentFill,
                    accentTrack = colors.target.accentFill.copy(alpha = 0.26f),
                    contentPadding = listPadding,
                    studioInstrumentalActive = studioInstrumentalActive,
                    onPlayInstrumental = onPlayInstrumental,
                    onPlayOriginal = onToggleStudioInstrumental,
                    onFindLyrics = { showFetchLyricsDialog = true },
                    onSyncYourself = onSyncYourself,
                    onRetry = onRetryLyrics,
                )

                true -> Unit // KaraokeLyricsView above (nothing while the model is still being built).

                false -> {
                    lyrics?.let { plainLinesFor(it) }?.let { plain ->
                        val fadeTopPx = with(density) { topChrome.toPx() }
                        val fadeLengthPx = with(density) { LyricsTopFade.toPx() }
                        val bottomFadePx = with(density) { LyricsBottomFade.toPx() }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .lyricsEdgeFade(
                                    topInsetPx = fadeTopPx,
                                    topFadePx = fadeLengthPx,
                                    bottomInsetPx = bottomChromePx,
                                    bottomFadePx = bottomFadePx
                                ),
                            state = staticListState,
                            contentPadding = listPadding
                        ) {
                            itemsIndexed(
                                items = plain,
                                key = { index, _ -> index },
                                contentType = { _, _ -> "plain_line" }
                            ) { _, line ->
                                PlainLyricsLine(
                                    line = line,
                                    style = plainLyricsStyle,
                                    lyricsAlignment = lyricsAlignment,
                                    showTranslation = if (hasTranslatedLyrics) showLyricsTranslation else true,
                                    showRomanization = if (hasRomanizedLyrics) showLyricsRomanization else true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // ─── Top: close, the song, its menu; then the "sync it yourself" chip ──
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(top = statusTop + PageTopGap)
            ) {
                LyricsPageHead(
                    song = currentSong,
                    colors = colors,
                    runs = awake && !reduceMotion,
                    onClose = onBackClick,
                    menu = menu,
                )
                // "Make the words light up - Sync it yourself": line-only or plain lyrics only.
                androidx.compose.animation.AnimatedVisibility(
                    visible = showSyncChip && !immersiveMode,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.padding(top = 8.dp, start = PageSide, end = PageSide)
                ) {
                    LyricsSyncChip(
                        colors = colors,
                        onClick = { onSyncYourself?.invoke() },
                        onDismiss = onDismissSyncChip,
                    )
                }
            }

            // ─── Bottom controls (overlaid; hidden in immersive mode) ─────────
            if (controlsPresent) {
                val sing by (singUiFlow ?: idleSing).collectAsStateWithLifecycle()
                val translation by (translationStateFlow ?: idleTranslation).collectAsStateWithLifecycle()
                LyricsPageControls(
                    colors = colors,
                    isPlaying = isPlaying,
                    progress = progress,
                    hasLyrics = showSyncedLyrics != null,
                    translate = translateSwitch.copy(busy = translation.busy),
                    translateMenu = translateMenu,
                    sing = sing,
                    timing = if (showSyncedLyrics == true && showSyncControls) lyricsSyncOffset else null,
                    actions = LyricsControlActions(
                        onPlayPause = onPlayPause,
                        onSeek = onSeekTo,
                        onTranslate = onTranslateTap,
                        onTranslateWithAi = onTranslateViaAiTap,
                        onRomanization = ::setShowRomanization,
                        onSing = onSingTap,
                        onTiming = onLyricsSyncOffsetChange,
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { controlsHeightPx = it.height.toFloat() }
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = navBottom + LyricsControlsBottom)
                        .graphicsLayer {
                            val p = controlsVisibility.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * ControlsSlide.toPx()
                        }
                )
            } else {
                // Where the buttons were a tap only brings them back: the line under it is not meant.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(quietBottom)
                        .pointerInput(Unit) { detectTapGestures { resetImmersiveTimer() } }
                )
            }

            // ─── Swipe feedback overlay ──────────────────────────────────────
            if (swipeOverlayVisible) {
                val isNext = swipeTowardsNext
                val overlayAlignment = if (isNext) Alignment.CenterEnd else Alignment.CenterStart
                val icon = if (isNext) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious

                Box(
                    modifier = Modifier
                        .align(overlayAlignment)
                        .size(100.dp)
                        .padding(
                            start = if (isNext) 0.dp else 6.dp,
                            end = if (isNext) 6.dp else 0.dp
                        )
                        .graphicsLayer {
                            val widthPx = size.width
                            val initialOffset = if (isNext) widthPx else -widthPx
                            val progress = swipeProgress.floatValue
                            translationX = initialOffset * (1f - progress)
                            scaleX = 0.8f + (progress * 0.2f)
                            scaleY = 0.8f + (progress * 0.2f)
                        }
                        .background(
                            color = colors.target.accentFill,
                            shape = RoundedCornerShape(
                                topStart = if (isNext) 360.dp else 8.dp,
                                bottomStart = if (isNext) 360.dp else 8.dp,
                                topEnd = if (isNext) 8.dp else 360.dp,
                                bottomEnd = if (isNext) 8.dp else 360.dp
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = colors.target.onPrimary
                    )
                }
            }
        }
        SingStageHost(
            stage = singStage,
            singFlow = singUiFlow ?: idleSing,
            songId = currentSong?.id,
            isFront = screenAwake,
            colors = colors,
            onHold = onHoldSing,
        )
        }

    LyricsMenuCard(
        window = menu,
        colors = colors,
        menu = LyricsMenu(
            shuffle = isShuffleEnabled,
            shuffleLocked = isShuffleTransitionInProgress,
            repeatMode = repeatMode,
            isFavorite = isFavoriteProvider,
            hasLyrics = lyrics != null,
            isOwnTiming = lyrics?.isTimedByListener() == true,
            hasWordTiming = lyrics?.synced.orEmpty().any { !it.words.isNullOrEmpty() },
            timing = if (showSyncedLyrics == true) showSyncControls else null,
            translation = if (hasTranslatedLyrics) showLyricsTranslation else null,
            romanization = if (hasRomanizedLyrics) showLyricsRomanization else null,
            buttonsStay = if (showSyncedLyrics == true && immersiveLyricsEnabled) isImmersiveTemporarilyDisabled else null,
            alignment = lyricsAlignment,
            isDeveloper = LocalDeveloperMode.current,
        ),
        actions = LyricsMenuActions(
            onShuffle = onShuffleToggle,
            onRepeat = onRepeatToggle,
            onLike = onFavoriteToggle,
            onSyncYourself = if (currentSong != null) onSyncYourself else null,
            onTiming = {
                resetImmersiveTimer()
                showSyncControls = !showSyncControls
            },
            onTranslation = ::setShowTranslation,
            onRomanization = ::setShowRomanization,
            onButtonsStay = {
                resetImmersiveTimer()
                onSetImmersiveTemporarilyDisabled(it)
            },
            onAlign = { way ->
                coroutineScope.launch {
                    context.dataStore.edit { preferences -> preferences[stringPreferencesKey("lyrics_alignment")] = way }
                }
            },
            onTranslateWithAi = onTranslateViaAi,
            onSave = { showSaveLyricsDialog = true },
            onReset = { showResetDialog = true },
            onDetails = { showDetailsDialog = true },
        ),
    )
    if (showResetDialog) LyricsResetDialog(lyrics?.isTimedByListener() == true, colors, onDismiss = { showResetDialog = false }) {
        wasResetTriggered = true
        resetLyricsForCurrentSong()
    }
    if (showDetailsDialog) LyricsDetailsDialog(lyrics, colors) { showDetailsDialog = false }
}

/** Somebody finds the buttons by ear: then they may not go away. */
private fun android.content.Context.isReadOut(): Boolean =
    getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.run { isEnabled && isTouchExplorationEnabled } == true

/** Content padding for the plain/status lists; the bottom follows the measured controls. */
@androidx.compose.runtime.Stable
private class LyricsListPadding(
    private val top: Dp,
    private val horizontal: Dp,
    private val bottom: () -> Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection): Dp = horizontal
    override fun calculateTopPadding(): Dp = top
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection): Dp = horizontal
    // Read during the list's measure, so a new controls height re-measures, never recomposes.
    override fun calculateBottomPadding(): Dp = bottom()
}

/** Loading and "no lyrics" states. The loader only appears if loading takes a moment. */
@Composable
private fun LyricsStatusContent(
    isLoading: Boolean,
    song: Song?,
    colorScheme: ColorScheme,
    accent: Color,
    accentTrack: Color,
    contentPadding: PaddingValues,
    studioInstrumentalActive: Boolean,
    onPlayInstrumental: (String) -> Unit,
    onPlayOriginal: () -> Unit,
    onFindLyrics: () -> Unit,
    onSyncYourself: (() -> Unit)?,
    onRetry: (() -> Unit)? = null,
) {
    var loaderVisible by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading) {
        loaderVisible = false
        if (isLoading) {
            delay(LOADER_DELAY_MS)
            loaderVisible = true
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding
    ) {
        item(key = "loader_or_empty", contentType = "status") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = if (isLoading) loaderVisible else song != null,
                    enter = fadeIn(tween(250)),
                    exit = fadeOut(tween(120))
                ) {
                    if (isLoading) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.lyrics_loading),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearWavyProgressIndicator(
                                trackColor = accentTrack,
                                color = accent,
                                modifier = Modifier.width(100.dp)
                            )
                        }
                    } else if (song != null) {
                        MaterialTheme(colorScheme = colorScheme) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                com.theveloper.pixelplay.presentation.components.tais.InstrumentalRenderAction(
                                    song = song,
                                    instrumentalActive = studioInstrumentalActive,
                                    onPlayInstrumental = onPlayInstrumental,
                                    onPlayOriginal = onPlayOriginal,
                                    onFindLyrics = onFindLyrics
                                )
                                // Nothing was found (or the lookup failed): look again, or search by hand
                                // through "Find or import lyrics" above.
                                if (onRetry != null) {
                                    TextButton(
                                        onClick = onRetry,
                                        modifier = Modifier.padding(top = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Try again",
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                if (onSyncYourself != null) {
                                    TextButton(
                                        onClick = onSyncYourself,
                                        modifier = Modifier.padding(top = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.TouchApp,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.lyrics_sync_empty_button),
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlainLyricsLine(
    line: String,
    style: TextStyle,
    lyricsAlignment: String = "left",
    showTranslation: Boolean = true,
    showRomanization: Boolean = true,
    modifier: Modifier = Modifier
) {
    val sanitizedLines = remember(line) { line.split("\n") }
    val primaryText = remember(sanitizedLines) { if (sanitizedLines.isNotEmpty()) sanitizeLyricLineText(sanitizedLines[0]) else "" }

    val isRomanizedScript = remember(primaryText) {
        MultiLangRomanizer.isScriptThatNeedsRomanization(primaryText)
    }

    val translationText = remember(sanitizedLines, primaryText, isRomanizedScript) {
        if (sanitizedLines.size > 1) {
            val firstExtra = sanitizedLines[1]
            val rest = if (sanitizedLines.size > 2) sanitizedLines.drop(2).joinToString("\n") { sanitizeLyricLineText(it) } else ""
            
            val isLatin = firstExtra.any { it.code in 32..126 } 
            val isFirstRomanization = isRomanizedScript && isLatin

            if (isFirstRomanization) rest else sanitizedLines.drop(1).joinToString("\n") { sanitizeLyricLineText(it) }
        } else ""
    }

    val romanizationText = remember(sanitizedLines, primaryText, isRomanizedScript) {
         if (sanitizedLines.size > 1) {
            val firstExtra = sanitizedLines[1]
            val isLatin = firstExtra.any { it.code in 32..126 } 
            val isFirstRomanization = isRomanizedScript && isLatin
            
            if (isFirstRomanization) sanitizeLyricLineText(firstExtra) else ""
        } else ""
    }
    val textAlign = when (lyricsAlignment) {
        "center" -> TextAlign.Center
        "right" -> TextAlign.Right
        else -> TextAlign.Left
    }

    val horizontalAlignment = when (lyricsAlignment) {
        "center" -> Alignment.CenterHorizontally
        "right" -> Alignment.End
        else -> Alignment.Start
    }

    val translationStyle = remember(style) {
        style.copy(
            fontSize = (style.fontSize.value * 0.75f).sp,
            fontWeight = FontWeight.Normal
        )
    }
    val translationColor = LocalContentColor.current.copy(alpha = 0.45f)

    Column(modifier = modifier, horizontalAlignment = horizontalAlignment) {
        if (primaryText.isNotBlank()) {
            Text(text = primaryText, style = style, color = LocalContentColor.current.copy(alpha = 0.85f), textAlign = textAlign)

            if (showRomanization && romanizationText.isNotBlank()) {
                Text(
                    text = romanizationText,
                    style = translationStyle,
                    color = translationColor,
                    textAlign = textAlign,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (showTranslation && translationText.isNotBlank()) {
                Text(
                    text = translationText,
                    style = translationStyle,
                    color = translationColor,
                    textAlign = textAlign,
                    modifier = Modifier.padding(top = if (showRomanization && romanizationText.isNotBlank()) 2.dp else 4.dp)
                )
            }
        }
    }
}

/** The top of the page with its gap. The lyrics begin under it, where they always did. */
private val LyricsHeaderInset = 78.dp

/** Extra top inset while the "sync it yourself" chip sits under the header. */
private val SyncChipInset = 48.dp

/** Lines fade in over this below the header, and out over [LyricsBottomFade] above the controls. */
private val LyricsTopFade = 48.dp
private val LyricsBottomFade = 96.dp

/** At the bottom the lyrics keep this much free of the edge when the buttons are gone. */
private val QuietBottom = 76.dp

/** How far the buttons slide while they hide. */
private val ControlsSlide = 24.dp

/** The shade behind the buttons begins this far above them. */
private val ShadeExtra = 72.dp

/** Outgoing lyrics fade on a song change; the loader waits this long before showing. */
private const val SONG_CHANGE_FADE_MS = 180
private const val LOADER_DELAY_MS = 400L

/** "Make the words light up - Sync it yourself", in the colours of the buttons beside it. */
@Composable
private fun LyricsSyncChip(colors: PageColors, onClick: () -> Unit, onDismiss: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(colors.topButton()) }
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(start = 14.dp)
    ) {
        Icon(painterResource(R.drawable.symbol_touch_app_24), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = stringResource(R.string.lyrics_sync_chip),
            color = colors.onBox,
            style = PageText.SmallTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onDismiss)
        ) {
            Icon(painterResource(R.drawable.symbol_close_24), tint = colors.onBox, contentDescription = stringResource(R.string.common_dismiss), modifier = Modifier.size(18.dp))
        }
    }
}

/** `titleLarge`'s size: the lyrics text style arrives at this size unless the user scaled it. */
private const val PLAIN_LYRICS_TEXT_SP = 20f


internal fun resolveSeekPositionMs(
    lineTimeMs: Long,
    lyricsSyncOffsetMs: Int
): Long = (lineTimeMs - lyricsSyncOffsetMs.toLong()).coerceAtLeast(0L)
