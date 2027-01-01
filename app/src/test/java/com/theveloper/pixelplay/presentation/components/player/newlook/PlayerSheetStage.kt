package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.media3.common.Player
import androidx.navigation.compose.rememberNavController
import androidx.work.Configuration
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.blocking.BlockedArtistIndex
import com.theveloper.pixelplay.data.cloudstudio.CloudStudioState
import com.theveloper.pixelplay.data.listenparty.ListenPartyUiState
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.canvas.AnimatedCoversMode
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.FullPlayerLoadingTweaks
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.data.repository.LyricsRepository
import com.theveloper.pixelplay.data.service.player.AutoplayUiState
import com.theveloper.pixelplay.data.spatial.SpatialAudible
import com.theveloper.pixelplay.data.spatial.SpatialSettings
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectUiState
import com.theveloper.pixelplay.presentation.components.UnifiedPlayerSheetV2
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.queue.ApprovedQueue
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import com.theveloper.pixelplay.presentation.lyrics.render.LyricsDemoContent
import com.theveloper.pixelplay.presentation.lyrics.sync.LyricsSyncEntryPoint
import com.theveloper.pixelplay.presentation.utils.BlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.BrainUi
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost
import com.theveloper.pixelplay.presentation.utils.PlayerGestureHost
import com.theveloper.pixelplay.presentation.viewmodel.AudioOutputCategory
import com.theveloper.pixelplay.presentation.viewmodel.CloudStudioUiState
import com.theveloper.pixelplay.presentation.viewmodel.CloudStudioViewModel
import com.theveloper.pixelplay.presentation.viewmodel.ListenPartyViewModel
import com.theveloper.pixelplay.presentation.viewmodel.LocalAudioOutput
import com.theveloper.pixelplay.presentation.viewmodel.LyricsSearchUiState
import com.theveloper.pixelplay.presentation.viewmodel.LyricsSyncEditorStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.LyricsTranslateUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.presentation.viewmodel.SongDropViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongTapSettingsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SpatialAudioViewModel
import com.theveloper.pixelplay.data.spatial.SpatialStatusLine
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.presentation.viewmodel.SyncPhase
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import dagger.hilt.android.internal.builders.ViewModelComponentBuilder
import dagger.hilt.internal.GeneratedComponent
import dagger.hilt.internal.GeneratedComponentManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.lang.reflect.Proxy
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.robolectric.Shadows.shadowOf

/** An application that has what the song's menu asks it for. */
internal class SheetStageApp : Application(), GeneratedComponentManager<Any> {
    private val component = object : GeneratedComponent, LyricsSyncEntryPoint {
        override fun lyricsSyncEditor(): LyricsSyncEditorStateHolder = mockk(relaxed = true)
        override fun lyricsRepository(): LyricsRepository = mockk(relaxed = true)
    }

    override fun generatedComponent(): Any = component

    override fun onCreate() {
        super.onCreate()
        shadowOf(packageManager).addOrUpdateActivity(ActivityInfo().also {
            it.packageName = packageName
            it.name = SheetStageActivity::class.java.name
            // What a manifest gives the app's own. Without the chip nothing in the window has a shadow.
            it.theme = android.R.style.Theme_Material_Light_NoActionBar
            it.flags = it.flags or ActivityInfo.FLAG_HARDWARE_ACCELERATED
        })
    }
}

/** An activity that lets `hiltViewModel()` ask, and has nothing of its own: the ViewModels are in the stage's store. */
class SheetStageActivity : ComponentActivity(), GeneratedComponentManager<Any> {
    private val component = Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(GeneratedComponent::class.java, Class.forName("dagger.hilt.android.internal.lifecycle.HiltViewModelFactory\$ActivityCreatorEntryPoint")),
    ) { _, method, _ ->
        if (method.name == "getViewModelKeys") emptyMap<Class<*>, Boolean>() else mockk<ViewModelComponentBuilder>(relaxed = true)
    }

    override fun generatedComponent(): Any = component
}

/**
 * The whole player sheet of the app, open, over pretended ViewModels: the page with its buttons, the lyrics,
 * the queue, the menu and the sheets, all wired as they are in the app.
 */
internal class PlayerSheetStage(
    private val covers: PlayerPageCovers,
    song: Int = FIVE_O_FIVE,
    lyrics: Lyrics? = LyricsDemoContent.words,
    own: Song? = null,
    next: List<Song> = ApprovedQueue.drop(1),
) {
    /** One of [Songs], or a song of its own. */
    val song: Song = own ?: Songs[song]
    val player = mockk<PlayerViewModel>(relaxed = true)
    val playlists = mockk<PlaylistViewModel>(relaxed = true)
    val info = mockk<SongInfoBottomSheetViewModel>(relaxed = true)
    private val drop = mockk<SongDropViewModel>(relaxed = true)
    private val tap = mockk<SongTapSettingsViewModel>(relaxed = true)
    private val party = mockk<ListenPartyViewModel>(relaxed = true)
    private val spatial = mockk<SpatialAudioViewModel>(relaxed = true)
    private val cloud = mockk<CloudStudioViewModel>(relaxed = true)

    /** What was asked for, in words. */
    val done = mutableListOf<String>()
    var positionMs = LyricsDemoContent.MID_LINE_MS
    val queue = MutableStateFlow((listOf(this.song) + next).toImmutableList())
    val stable = MutableStateFlow(
        StablePlayerState(
            currentSong = this.song, currentMediaItemIndex = 0, isPlaying = true, playWhenReady = true, totalDuration = this.song.duration,
            lyrics = lyrics, repeatMode = Player.REPEAT_MODE_OFF,
        )
    )
    val sheet = MutableStateFlow(PlayerSheetState.EXPANDED)
    val expansion = Animatable(1f)
    val phase = MutableStateFlow<SyncPhase>(SyncPhase.Closed)
    val timer = MutableStateFlow<String?>(null)
    val singing = MutableStateFlow(SingUi())
    var isComposed by mutableStateOf(true)

    /** The library has the album of the song. */
    var hasAlbum = true

    /** As the phone draws its clock: what the app asked for last. */
    var hasDarkClock by mutableStateOf(false)
    val gestures = PlayerGestureHost(
        songOptionsRequests = MutableSharedFlow(extraBufferCapacity = 1),
        toggleFavoriteCurrent = { done += "like" }, skipNext = { done += "next" }, skipPrevious = { done += "previous" },
        queueSongIfAbsent = { _, _ -> true }, showToast = {},
    )
    val brain = BrainUi(
        startSongStation = { done += "station ${it.title}" }, startArtistStation = { name, _ -> done += "station of $name" },
        notForMe = { done += "not for me" }, showWhy = { _, _, _, _, _ -> }, showHowPicksWork = {},
        moreLikeThis = { done += "more like this" }, dontCount = { done += "don't count" },
    )

    init {
        val schemes = covers.schemes(this.song)
        with(player) {
            every { stablePlayerState } returns stable
            every { queueFlow } returns queue
            every { playerUiState } returns MutableStateFlow(PlayerUiState(currentQueueSourceName = "Liked songs"))
            every { sheetState } returns sheet
            every { playerContentExpansionFraction } returns expansion
            every { predictiveBackCollapseFraction } returns MutableStateFlow(0f)
            every { predictiveBackSwipeEdge } returns MutableStateFlow(null)
            every { playerConfigSlice } returns MutableStateFlow(PlayerViewModel.PlayerConfigSlice(fullPlayerLoadingTweaks = FullPlayerLoadingTweaks()))
            every { fullPlayerSlice } returns MutableStateFlow(PlayerViewModel.FullPlayerSlice(showPlayerFileInfo = false))
            every { currentPlaybackPosition } returns MutableStateFlow(positionMs)
            every { currentPositionForLyrics() } answers { positionMs }
            every { isCurrentSongFavorite } returns MutableStateFlow(true)
            every { isRemotePlaybackActive } returns MutableStateFlow(false)
            every { isCastConnecting } returns MutableStateFlow(false)
            every { isQueueSheetVisible } returns MutableStateFlow(false)
            every { activePlayerColorSchemePair } returns MutableStateFlow(schemes)
            every { currentThemedAlbumArtUri } returns MutableStateFlow(this@PlayerSheetStage.song.albumArtUriString)
            every { themeStateHolder.peekPlayerSchemes(any()) } returns schemes.vivid
            every { preparedLyrics } returns MutableStateFlow(lyrics?.let(PreparedLyricsBuilder::build))
            every { lyricsSearchUiState } returns MutableStateFlow(LyricsSearchUiState.Idle)
            every { lyricsTranslationState } returns MutableStateFlow(LyricsTranslateUiState())
            every { lyricsSyncEditor.phase } returns phase
            every { lyricsSyncEditor.chipDismissedSongIds } returns flowOf(emptySet())
            every { studioInstrumentalActive } returns MutableStateFlow(false)
            every { singUi } returns singing
            every { audioQuality } returns MutableStateFlow(AudioQuality.entries.first())
            every { playerAmbientStyle } returns MutableStateFlow(PlayerAmbientStyle.OFF)
            every { audioSessionId } returns MutableStateFlow(0)
            every { animatedCover.playable } returns MutableStateFlow(null)
            every { animatedCover.mode } returns MutableStateFlow(AnimatedCoversMode.entries.first())
            every { localAudioOutput } returns MutableStateFlow(LocalAudioOutput(AudioOutputCategory.BuiltIn, null))
            every { selectedRouteName } returns MutableStateFlow(null)
            every { selectedRoute } returns MutableStateFlow(null)
            every { castRoutes } returns MutableStateFlow(emptyList())
            every { routeVolume } returns MutableStateFlow(0)
            every { isRefreshingRoutes } returns MutableStateFlow(false)
            every { isWifiEnabled } returns MutableStateFlow(true)
            every { isWifiRadioOn } returns MutableStateFlow(true)
            every { wifiName } returns MutableStateFlow("Home")
            every { isBluetoothEnabled } returns MutableStateFlow(true)
            every { bluetoothName } returns MutableStateFlow(null)
            every { bluetoothAudioDeviceStates } returns MutableStateFlow(emptyList())
            every { trackVolume } returns MutableStateFlow(0.8f)
            every { spotifyConnect.topBarDevice } returns MutableStateFlow(null)
            every { spotifyConnect.playingOnName } returns MutableStateFlow(null)
            every { spotifyConnect.uiState } returns MutableStateFlow(SpotifyConnectUiState())
            every { activeTimerValueDisplay } returns timer
            every { activeTimerDurationMinutes } returns MutableStateFlow(null)
            every { playCount } returns MutableStateFlow(1f)
            every { isEndOfTrackTimerActive } returns MutableStateFlow(false)
            every { showQueueHistory } returns MutableStateFlow(false)
            every { albumNavigationRequests } returns MutableSharedFlow()
            every { artistNavigationRequests } returns MutableSharedFlow()
            every { toastEvents } returns MutableSharedFlow()
            every { showNoInternetDialog } returns MutableSharedFlow()
            every { writePermissionRequest } returns MutableSharedFlow()
            every { deletePermissionRequest } returns MutableSharedFlow()
            every { observeSong(any()) } returns flowOf(this@PlayerSheetStage.song)
            with(brainSession) {
                every { autoplayUiState } returns MutableStateFlow(AutoplayUiState())
                every { engineQueueIds } returns MutableStateFlow(emptySet())
                every { queueWhy } returns MutableStateFlow(persistentMapOf())
                every { endless.active } returns MutableStateFlow(false)
                every { endless.hostNotesEnabled } returns MutableStateFlow(false)
                coEvery { setNoteHistory.heardSongIds(any()) } returns emptySet()
            }
            every { toggleShuffle(any()) } answers { stable.value = stable.value.copy(isShuffleEnabled = !stable.value.isShuffleEnabled) }
            every { cycleRepeatMode() } answers { stable.value = stable.value.copy(repeatMode = if (stable.value.repeatMode == Player.REPEAT_MODE_OFF) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_ONE) }
            every { collapsePlayerSheet(any()) } answers { sheet.value = PlayerSheetState.COLLAPSED }
        }
        every { playlists.uiState } returns MutableStateFlow(PlaylistUiState())
        with(info) {
            every { audioMeta } returns MutableStateFlow(null)
            every { resolvedArtists } returns MutableStateFlow(emptyList())
            every { isPixelPlayWatchAvailable } returns MutableStateFlow(false)
            every { isWatchAvailabilityResolved } returns MutableStateFlow(true)
            every { isSendingToWatch } returns MutableStateFlow(false)
            every { watchTransfers } returns MutableStateFlow(emptyMap())
            every { watchSongIds } returns MutableStateFlow(emptySet())
            every { reachableWatchNodeIds } returns MutableStateFlow(emptySet())
            coEvery { hasAlbum(any()) } answers { hasAlbum }
            every { isSongLikelyEditable(any()) } returns true
            every { isSongEditable(any()) } returns true
            every { getSongLocationInfo(any()) } returns SongInfoBottomSheetViewModel.SongLocationInfo("File", "Music/505.m4a", false)
        }
        every { cloud.ui } returns MutableStateFlow(CloudStudioUiState())
        every { cloud.engineState } returns MutableStateFlow(CloudStudioState())
        every { cloud.messages } returns MutableSharedFlow()
        every { tap.allowed } returns MutableStateFlow(false)
        every { party.ui } returns MutableStateFlow(ListenPartyUiState())
        with(spatial.spatial) {
            every { storedSettings } returns MutableStateFlow(SpatialSettings(cloud = false))
            every { settings } returns MutableStateFlow(SpatialSettings(cloud = false))
            every { audible } returns MutableStateFlow(SpatialAudible())
            every { statusLine } returns MutableStateFlow(SpatialStatusLine.NONE)
            every { currentSong } returns MutableStateFlow(null)
        }
    }

    private val owner = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }.also { owner ->
        val made = mapOf<Class<*>, ViewModel>(
            PlayerViewModel::class.java to player, PlaylistViewModel::class.java to playlists, SongInfoBottomSheetViewModel::class.java to info,
            SongDropViewModel::class.java to drop, SongTapSettingsViewModel::class.java to tap, ListenPartyViewModel::class.java to party,
            SpatialAudioViewModel::class.java to spatial, CloudStudioViewModel::class.java to cloud,
        )
        val provider = ViewModelProvider(owner.viewModelStore, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = made.getValue(modelClass) as T
        })
        // Whoever asks for one later finds it here.
        for (type in made.keys) @Suppress("UNCHECKED_CAST") provider[type as Class<ViewModel>]
    }

    @Composable
    fun Player(dark: Boolean) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalPlayerGestureHost provides gestures,
                LocalBrainUi provides brain,
                LocalBlockedArtistsUi provides BlockedArtistsUi(BlockedArtistIndex(emptyList()), {}, { _, _ -> }, { _, _ -> }),
            ) {
                WindowLayerHost(Modifier.testTag("player")) {
                    Box(Modifier.fillMaxSize().background(Color.Gray)) {
                        val scheme = covers.schemes(song).vivid!!.let { if (dark) it.dark else it.light }
                        val collapsed = with(LocalDensity.current) { 680.dp.toPx() }
                        if (isComposed) UnifiedPlayerSheetV2(
                            playerViewModel = player,
                            sheetCollapsedTargetYProvider = { collapsed },
                            containerHeight = LocalConfiguration.current.screenHeightDp.dp,
                            barColors = PageColors(PageScheme(scheme), dark),
                            navController = rememberNavController(),
                        )
                    }
                }
                for (isDark in listOf(false, true)) Text(
                    "9:41",
                    color = if (isDark) Color.Black else Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.offset(32.dp, 17.dp).graphicsLayer { alpha = if (hasDarkClock == isDark) 1f else 0f },
                )
            }
        }
    }

    companion object {
        /** Before the first picture of a test. */
        fun prepare(activity: ComponentActivity) {
            val context: Context = activity.applicationContext
            runCatching { WorkManager.initialize(context, Configuration.Builder().setExecutor { it.run() }.build()) }
        }
    }
}
