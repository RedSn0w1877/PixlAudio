package com.theveloper.pixelplay.presentation.components

import androidx.compose.runtime.SideEffect
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerMenu
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerMenuCard
import com.theveloper.pixelplay.presentation.components.player.newlook.SongMenuActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.withFrameNanos


import androidx.compose.foundation.clickable
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.PhonelinkRing
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.subcomps.AutoSizingTextToFill
import com.theveloper.pixelplay.utils.formatDuration
import com.theveloper.pixelplay.utils.shapes.RoundedStarShape
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.theveloper.pixelplay.data.media.CoverArtUpdate
import com.theveloper.pixelplay.ui.theme.MontserratFamily
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SongInfoBottomSheetViewModel.ToneTarget
import kotlinx.coroutines.launch

import androidx.compose.ui.graphics.TransformOrigin
import com.theveloper.pixelplay.presentation.screens.TabAnimation
import com.theveloper.pixelplay.data.brain.LibraryTrackCatalog
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.utils.AudioMetaUtils
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.components.subcomps.TightWrapText
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import dagger.hilt.android.EntryPointAccessors


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun SongInfoBottomSheet(
    song: Song,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onPlaySong: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit,
    onAddToPlayList: () -> Unit,
    onDeleteFromDevice: (activity: Activity, song: Song, onResult: (Boolean) -> Unit) -> Unit,
    onNavigateToAlbum: () -> Unit,
    onNavigateToArtist: () -> Unit,
    onNavigateToArtistById: (Long) -> Unit = { onNavigateToArtist() },
    onNavigateToGenre: () -> Unit,
    onEditSong: (
        title: String,
        artist: String,
        album: String,
        albumArtist: String,
        composer: String,
        genre: String,
        lyrics: String?,
        trackNumber: Int,
        discNumber: Int?,
        replayGainTrackGainDb: String,
        replayGainAlbumGainDb: String,
        coverArtUpdate: CoverArtUpdate?
    ) -> Unit,
    removeFromListTrigger: () -> Unit,
    /**
     * Rows shown first on the Options page when the sheet is opened for the song that is playing
     * (the player's Spatial audio and Sing, new UI stage 3). Null everywhere else.
     */
    playerExtras: (@Composable () -> Unit)? = null,
    /** The page it opens with: 1 = everything there is to know about the song. */
    startPage: Int = 0,
    /** Opened with the player's three dots, which become a card with the same things to do. Null = this sheet. */
    playerMenu: PlayerMenu? = null,
    songInfoViewModel: SongInfoBottomSheetViewModel = hiltViewModel(),
    songDropViewModel: com.theveloper.pixelplay.presentation.viewmodel.SongDropViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val ringtonePermissionMissingMsg = stringResource(R.string.song_info_ringtone_permission_missing)
    val ringtoneFailedFormat = stringResource(R.string.song_info_ringtone_failed)
    val shareChooserTitle = stringResource(R.string.song_info_share_chooser_title)
    val errorShareSongFormat = stringResource(R.string.song_info_error_share_song)
    var showEditSheet by remember { mutableStateOf(false) }
    var showArtistPicker by remember { mutableStateOf(false) }
    var showTonePickerDialog by remember { mutableStateOf(false) }
    var toneConfirmationTarget by remember { mutableStateOf<ToneTarget?>(null) }
    var pendingTonePermissionSong by remember { mutableStateOf<Song?>(null) }
    var pendingTonePermissionTarget by remember { mutableStateOf<ToneTarget?>(null) }
    val audioMeta by songInfoViewModel.audioMeta.collectAsStateWithLifecycle()
    val resolvedArtists by songInfoViewModel.resolvedArtists.collectAsStateWithLifecycle()
    val isPixelPlayWatchAvailable by songInfoViewModel.isPixelPlayWatchAvailable.collectAsStateWithLifecycle()
    val isWatchAvailabilityResolved by songInfoViewModel.isWatchAvailabilityResolved.collectAsStateWithLifecycle()
    val isSendingToWatch by songInfoViewModel.isSendingToWatch.collectAsStateWithLifecycle()
    val watchTransfers by songInfoViewModel.watchTransfers.collectAsStateWithLifecycle()
    val watchSongIds by songInfoViewModel.watchSongIds.collectAsStateWithLifecycle()
    val reachableWatchNodeIds by songInfoViewModel.reachableWatchNodeIds.collectAsStateWithLifecycle()
    val latestSongWatchTransfer = remember(song.id, watchTransfers) {
        watchTransfers.values
            .asSequence()
            .filter { it.songId == song.id }
            .maxByOrNull { it.updatedAtMillis }
    }
    val currentSongTransfer = latestSongWatchTransfer?.takeIf {
        it.status == com.theveloper.pixelplay.shared.WearTransferProgress.STATUS_TRANSFERRING
    }
    val currentSongTransferPercent = ((currentSongTransfer?.progress ?: 0f) * 100f).toInt().coerceIn(0, 100)
    val isSongSavedOnWatch = remember(
        song.id,
        watchSongIds,
        reachableWatchNodeIds,
        currentSongTransfer,
    ) {
        currentSongTransfer == null && songInfoViewModel.isSongSavedOnAllReachableWatches(song.id)
    }
    val canSendToWatch = remember(song.path, song.contentUriString) {
        songInfoViewModel.isLocalSongForWatchTransfer(song)
    }

    LaunchedEffect(songInfoViewModel) {
        songInfoViewModel.refreshWatchAvailability()
    }

    val ringtonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingSong = pendingTonePermissionSong
        val pendingTarget = pendingTonePermissionTarget
        pendingTonePermissionSong = null
        pendingTonePermissionTarget = null
        if (pendingSong == null || pendingTarget == null) {
            return@rememberLauncherForActivityResult
        }
        if (songInfoViewModel.hasSystemWritePermission()) {
            songInfoViewModel.setSongAsTone(pendingSong, pendingTarget) { result ->
                val message = when (result) {
                    is SongInfoBottomSheetViewModel.ToneActionResult.Success -> result.message
                    is SongInfoBottomSheetViewModel.ToneActionResult.Error -> result.message
                    is SongInfoBottomSheetViewModel.ToneActionResult.NeedsSystemWritePermission -> result.message
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(
                context,
                ringtonePermissionMissingMsg,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun requestToneSystemWritePermission(songToSet: Song, target: ToneTarget, message: String) {
        pendingTonePermissionSong = songToSet
        pendingTonePermissionTarget = target
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        try {
            ringtonePermissionLauncher.launch(songInfoViewModel.createSystemWriteSettingsIntent())
        } catch (_: ActivityNotFoundException) {
            try {
                ringtonePermissionLauncher.launch(Intent(Settings.ACTION_SETTINGS))
            } catch (e: Exception) {
                pendingTonePermissionSong = null
                pendingTonePermissionTarget = null
                Toast.makeText(
                    context,
                    ringtoneFailedFormat.format(e.localizedMessage ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun handleToneResult(
        songToSet: Song,
        target: ToneTarget,
        result: SongInfoBottomSheetViewModel.ToneActionResult
    ) {
        when (result) {
            is SongInfoBottomSheetViewModel.ToneActionResult.Success -> {
                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            }
            is SongInfoBottomSheetViewModel.ToneActionResult.Error -> {
                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
            }
            is SongInfoBottomSheetViewModel.ToneActionResult.NeedsSystemWritePermission -> {
                requestToneSystemWritePermission(songToSet, target, result.message)
            }
        }
    }

    fun setCurrentSongAsTone(target: ToneTarget) {
        songInfoViewModel.setSongAsTone(song, target) { result ->
            handleToneResult(song, target, result)
        }
    }

    var lastShownWatchTransferError by remember(song.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(
        latestSongWatchTransfer?.requestId,
        latestSongWatchTransfer?.status,
        latestSongWatchTransfer?.error,
    ) {
        val failedTransfer = latestSongWatchTransfer?.takeIf {
            it.status == com.theveloper.pixelplay.shared.WearTransferProgress.STATUS_FAILED &&
                    !it.error.isNullOrBlank()
        } ?: return@LaunchedEffect
        val errorKey = "${failedTransfer.requestId}:${failedTransfer.error}"
        if (lastShownWatchTransferError == errorKey) return@LaunchedEffect
        lastShownWatchTransferError = errorKey
        Toast.makeText(context, failedTransfer.error, Toast.LENGTH_SHORT).show()
    }

    val shouldOfferWatchTransfer = remember(
        canSendToWatch,
        currentSongTransfer,
        isPixelPlayWatchAvailable,
        isSongSavedOnWatch,
        isWatchAvailabilityResolved,
    ) {
        currentSongTransfer == null &&
                canSendToWatch &&
                isWatchAvailabilityResolved &&
                isPixelPlayWatchAvailable &&
                !isSongSavedOnWatch
    }
    val shouldShowWatchTransferLoading = remember(
        canSendToWatch,
        isWatchAvailabilityResolved,
    ) {
        canSendToWatch &&
                !isWatchAvailabilityResolved
    }

    val evenCornerRadiusElems = 26.dp

    val listItemShape = remember {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = 20.dp, smoothnessAsPercentBR = 60, cornerRadiusBR = 20.dp,
            smoothnessAsPercentTL = 60, cornerRadiusTL = 20.dp, smoothnessAsPercentBL = 60,
            cornerRadiusBL = 20.dp, smoothnessAsPercentTR = 60
        )
    }
    val albumArtShape = remember(evenCornerRadiusElems) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = evenCornerRadiusElems, smoothnessAsPercentBR = 60, cornerRadiusBR = evenCornerRadiusElems,
            smoothnessAsPercentTL = 60, cornerRadiusTL = evenCornerRadiusElems, smoothnessAsPercentBL = 60,
            cornerRadiusBL = evenCornerRadiusElems, smoothnessAsPercentTR = 60
        )
    }
    val playButtonShape = remember(evenCornerRadiusElems) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = evenCornerRadiusElems, smoothnessAsPercentBR = 60, cornerRadiusBR = evenCornerRadiusElems,
            smoothnessAsPercentTL = 60, cornerRadiusTL = evenCornerRadiusElems, smoothnessAsPercentBL = 60,
            cornerRadiusBL = evenCornerRadiusElems, smoothnessAsPercentTR = 60
        )
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { true }
    )


    val infoSegmentContainerShape = remember {
        RoundedCornerShape(20.dp)
    }
    val infoSegmentItemShape = remember {
        RoundedCornerShape(8.dp)
    }

    val audioMetaLabel = remember(audioMeta) {
        val meta = audioMeta ?: return@remember null
        val formatLabel = AudioMetaUtils.mimeTypeToFormat(meta.mimeType)
            .takeIf { it != "-" }
            ?.uppercase(java.util.Locale.getDefault())
        val parts = buildList {
            meta.sampleRate?.takeIf { it > 0 }
                ?.let { add(String.format(java.util.Locale.US, "%.1f kHz", it / 1000.0)) }
            meta.bitrate?.takeIf { it > 0 }
                ?.let { add("${it / 1000} kbps") }
            formatLabel?.let { add(it) }
        }
        parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
    val songLocationInfo = remember(song.path, song.contentUriString) {
        songInfoViewModel.getSongLocationInfo(song)
    }

    LaunchedEffect(song.id) {
        songInfoViewModel.loadAudioMeta(song)
        songInfoViewModel.loadArtistsForSong(song)
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(initialPage = startPage, pageCount = { 2 })
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val configuration = LocalConfiguration.current
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    val maxPagerHeight = (
        configuration.screenHeightDp.dp -
            safeInsets.calculateTopPadding() -
            safeInsets.calculateBottomPadding() -
            180.dp
        ).coerceAtLeast(280.dp)

    // The file check stats storage, so it runs on IO; the first frame uses the
    // same answer minus the stat (a listed local file almost always exists).
    // Until the library has answered: a made-up id is mostly that of a song from outside it.
    val hasAlbum by produceState(
        initialValue = song.albumId != -1L && song.spotifyId?.let(LibraryTrackCatalog::isSyntheticId) != true,
        song.id, song.albumId
    ) { value = songInfoViewModel.hasAlbum(song) }
    val isEditable by produceState(
        initialValue = remember(song) { songInfoViewModel.isSongLikelyEditable(song) },
        song
    ) {
        value = withContext(Dispatchers.IO) { songInfoViewModel.isSongEditable(song) }
    }
    val onShareClick: () -> Unit = {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, song.contentUriString.toUri())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(
                    shareIntent,
                    shareChooserTitle
                )
            )
        } catch (e: Exception) {
            Toast.makeText(
                context,
                errorShareSongFormat.format(e.localizedMessage ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val onSongDropClick: () -> Unit = {
        // Song Drop: AirDrop style. The picker opens (Song Tap, Send) with this song; the nearby phone is chosen there.
        songDropViewModel.start(song)
        onDismiss()
    }
    val onDeleteClick: () -> Unit = {
        (context as? Activity)?.let { activity ->
            onDeleteFromDevice(activity, song) { result ->
                if (result) {
                    removeFromListTrigger()
                    onDismiss()
                }
            }
        }
    }
    val onSendToWatchClick: () -> Unit = {
        songInfoViewModel.sendSongToWatch(song) { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val instrumentalCard: @Composable () -> Unit = {
        // Only BS-RoFormer is hidden here (showRoformerTools defaults to
        // false) — that specific render pipeline is still flaky for Beta 1.
        // "Process on-device" and "Process in cloud" both stay on as normal.
        com.theveloper.pixelplay.presentation.components.tais.TaisStudioProgressCard(
            song = song,
            onInstrumentalReady = {
                Toast.makeText(
                    context,
                    "Instrumental ready for ${song.title} — play it from the lyrics screen.",
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    if (playerMenu != null) {
        // What the menu has opened lives in here too, and has to outlive the menu itself.
        val lingers = showEditSheet || showArtistPicker || showTonePickerDialog || toneConfirmationTarget != null || pendingTonePermissionSong != null
        SideEffect { playerMenu.onLinger(lingers) }
        PlayerMenuCard(
            song = song,
            isFavorite = isFavorite,
            menu = playerMenu,
            actions = SongMenuActions(
                onAddToPlaylist = onAddToPlayList,
                onAlbum = if (hasAlbum) onNavigateToAlbum else null,
                onArtist = { if (song.artists.size > 1) showArtistPicker = true else onNavigateToArtist() },
                onShare = onShareClick,
                onSongDrop = onSongDropClick,
                onPlayNext = onAddNextToQueue,
                onAddToQueue = onAddToQueue,
                onPlay = onPlaySong,
                onLike = onToggleFavorite,
                onDownload = { songInfoViewModel.downloadSong(it) },
                onRemoveDownload = { songInfoViewModel.removeDownloadedSong(it) },
                onTone = { showTonePickerDialog = true },
                onEdit = if (isEditable) ({ showEditSheet = true }) else null,
                onDelete = onDeleteClick,
                watch = when {
                    currentSongTransfer != null -> stringResource(R.string.song_info_transferring_percent, currentSongTransferPercent)
                    shouldShowWatchTransferLoading -> stringResource(R.string.song_info_checking_watch)
                    shouldOfferWatchTransfer -> stringResource(R.string.song_info_send_to_watch)
                    else -> null
                },
                onSendToWatch = if (shouldOfferWatchTransfer && !isSendingToWatch) onSendToWatchClick else null,
            ),
            more = instrumentalCard,
        )
    } else AdaptiveModalBottomSheet(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        onDismissRequest = {
            android.util.Log.d("PixelPlayerDebug", "ModalBottomSheet: onDismissRequest called, showEditSheet=$showEditSheet")
            if (!showEditSheet) {
                onDismiss()
            }
        },
        sheetState = sheetState,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        // Fila para la carátula del álbum y el título (Always visible)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SmartImage(
                                model = song.albumArtUriString,
                                contentDescription = stringResource(R.string.common_album_art),
                                shape = albumArtShape,
                                modifier = Modifier.size(80.dp),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                AutoSizingTextToFill(
                                    modifier = Modifier.padding(end = 4.dp),
                                    fontWeight = FontWeight.Light,
                                    text = song.title
                                )
                            }
                            if (isEditable) {
                                FilledTonalIconButton(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(vertical = 6.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    onClick = { showEditSheet = true },
                                ) {
                                    Icon(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.song_info_cd_edit_metadata)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(28.dp))

                    // Swipeable Content
                    //
                    // No animateContentSize here on purpose. It measures its child once,
                    // then smooths every SUBSEQUENT size change from that first reading —
                    // but HorizontalPager's first layout pass can under-report page 0's
                    // true height before its scroll state has settled, and the follow-up
                    // corrected size then reads as just another "change" to animate rather
                    // than the real initial size. The result: the box freezes at whatever
                    // that first undersized measurement was (here, roughly Row1Actions'
                    // height) and everything after it — Row2/Row3/ringtone — never
                    // becomes reachable, not even by scrolling, since the box itself
                    // never grows. Losing the page-height transition animation is a much
                    // smaller cost than a sheet that's stuck half-rendered.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxPagerHeight)
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .wrapContentHeight()
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) { page ->
                                when (page) {
                                    0 -> { // Options / Actions
                                        Column(
                                            modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer {
                                                val pageOffset = page - (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                                val progress = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                                                scaleX = 1f + 0.15f * progress * (1f - progress)
                                                translationX = pageOffset * size.width * 0.15f
                                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                            }
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        playerExtras?.invoke()

                                        Row1Actions(
                                            isFavorite = isFavorite,
                                            onPlaySong = onPlaySong,
                                            onToggleFavorite = onToggleFavorite,
                                            onShareClick = onShareClick,
                                            onSongDropClick = onSongDropClick,
                                            playButtonShape = playButtonShape,
                                            evenCornerRadiusElems = evenCornerRadiusElems
                                        )

                                        Row2Actions(
                                            onAddToQueue = onAddToQueue,
                                            onAddNextToQueue = onAddNextToQueue
                                        )

                                        // Music brain (8.3, 8.5): a station from this song, and "Not for me".
                                        BrainSongActions(song = song, onDone = onDismiss)

                                        Row3Actions(
                                            onAddToPlaylist = onAddToPlayList,
                                            onDelete = onDeleteClick
                                        )

                                        val shouldRenderWatchTransferRow =
                                            currentSongTransfer != null ||
                                                    shouldOfferWatchTransfer ||
                                                    shouldShowWatchTransferLoading
                                        if (shouldRenderWatchTransferRow) {
                                            Row4Actions(
                                                isPixelPlayWatchAvailable = isPixelPlayWatchAvailable,
                                                isSendingToWatch = isSendingToWatch,
                                                shouldOfferWatchTransfer = shouldOfferWatchTransfer,
                                                shouldShowWatchTransferLoading = shouldShowWatchTransferLoading,
                                                currentSongTransferPercent = currentSongTransferPercent,
                                                currentSongTransferStatus = currentSongTransfer?.status,
                                                currentSongTransferTotalBytes = currentSongTransfer?.totalBytes ?: 0L,
                                                onRingtoneClick = { showTonePickerDialog = true },
                                                onSendToWatchClick = onSendToWatchClick
                                            )
                                        } else {
                                            RingtoneActionButton(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 66.dp),
                                                showText = true,
                                                onClick = { showTonePickerDialog = true },
                                            )
                                        }

                                        instrumentalCard()

                                        // Se descarta sola en canciones locales (ya suenan sin
                                        // conexión), así que no hace falta condicionarla aquí.
                                        OfflineDownloadCard(
                                            song = song,
                                            onDownload = { songInfoViewModel.downloadSong(it) },
                                            onRemoveDownload = { songInfoViewModel.removeDownloadedSong(it) }
                                        )

                                        Spacer(Modifier.height(80.dp))
                                    }
                                }
                                1 -> { // Details / Info
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer {
                                                val pageOffset = page - (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                                val progress = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                                                scaleX = 1f + 0.15f * progress * (1f - progress)
                                                translationX = pageOffset * size.width * 0.15f
                                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                            }
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(infoSegmentContainerShape),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_info_duration_label),
                                                supporting = formatDuration(song.duration),
                                                icon = Icons.Rounded.Schedule,
                                                iconDescription = stringResource(R.string.song_info_duration_label),
                                                shape = infoSegmentItemShape,
                                            )

                                            if (!song.genre.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_info_genre_label),
                                                    supporting = song.genre,
                                                    icon = Icons.Rounded.MusicNote,
                                                    iconDescription = stringResource(R.string.song_info_genre_label),
                                                    shape = infoSegmentItemShape,
                                                    onClick = onNavigateToGenre,
                                                )
                                            }

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_info_album_label),
                                                supporting = song.album,
                                                icon = Icons.Rounded.Album,
                                                iconDescription = stringResource(R.string.song_info_album_label),
                                                shape = infoSegmentItemShape,
                                                onClick = onNavigateToAlbum.takeIf { hasAlbum },
                                            )

                                            SongInfoSegmentedListItem(
                                                headline = stringResource(R.string.song_info_artist_label),
                                                supporting = song.displayArtist,
                                                icon = Icons.Rounded.Person,
                                                iconDescription = stringResource(R.string.song_info_artist_label),
                                                shape = infoSegmentItemShape,
                                                onClick = {
                                                    if (song.artists.size > 1) {
                                                        showArtistPicker = true
                                                    } else {
                                                        onNavigateToArtist()
                                                    }
                                                },
                                            )

                                            // Block / unblock each credited artist (Settings > Playback > Blocked artists lists them all).
                                            com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi.current?.let { blockedUi ->
                                                song.artists.ifEmpty { listOf(song.primaryArtist) }.take(4).forEach { credit ->
                                                    val creditBlocked = blockedUi.index.contains(credit.id, credit.name)
                                                    val toastText = stringResource(
                                                        if (creditBlocked) R.string.blocked_artist_toast_unblocked
                                                        else R.string.blocked_artist_toast_blocked,
                                                        credit.name
                                                    )
                                                    SongInfoSegmentedListItem(
                                                        headline = stringResource(
                                                            if (creditBlocked) R.string.blocked_unblock_named else R.string.blocked_block_named,
                                                            credit.name
                                                        ),
                                                        supporting = stringResource(R.string.blocked_item_supporting),
                                                        icon = Icons.Rounded.Block,
                                                        iconDescription = stringResource(R.string.blocked_block_artist),
                                                        shape = infoSegmentItemShape,
                                                        onClick = {
                                                            if (creditBlocked) blockedUi.unblock(credit.id, credit.name)
                                                            else blockedUi.block(credit.id, credit.name)
                                                            Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
                                                            onDismiss()
                                                        },
                                                    )
                                                }
                                            }

                                            if (!audioMetaLabel.isNullOrEmpty()) {
                                                SongInfoSegmentedListItem(
                                                    headline = stringResource(R.string.song_info_audio_format_label),
                                                    supporting = audioMetaLabel,
                                                    icon = Icons.Rounded.Info,
                                                    iconDescription = stringResource(R.string.song_info_audio_format_label),
                                                    shape = infoSegmentItemShape,
                                                )
                                            }

                                            SongInfoSegmentedListItem(
                                                headline = songLocationInfo.label,
                                                supporting = songLocationInfo.value,
                                                icon = if (songLocationInfo.isCloud) Icons.Rounded.Cloud else Icons.Rounded.AudioFile,
                                                iconDescription = stringResource(
                                                    if (songLocationInfo.isCloud) {
                                                        R.string.song_info_cd_provider
                                                    } else {
                                                        R.string.song_info_cd_file
                                                    }
                                                ),
                                                shape = infoSegmentItemShape,
                                            )
                                        }
                                        Spacer(Modifier.height(80.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Tab Bar
                PrimaryTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(5.dp),
                    containerColor = Color.Transparent,
                    divider = {},
                    indicator = {}
                ) {
                    TabAnimation(
                        index = 0,
                        title = stringResource(R.string.song_info_tab_options),
                        selectedIndex = pagerState.currentPage,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        },
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.song_info_tab_options),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.song_info_tab_options_badge),
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    TabAnimation(
                        index = 1,
                        title = stringResource(R.string.song_info_tab_info),
                        selectedIndex = pagerState.currentPage,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(1)
                            }
                        },
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = stringResource(R.string.song_info_tab_info),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.song_info_tab_info_badge),
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // Timed lyrics the user (or a catalog) stored: Edit song shows them as words plus
    // "Change the words" / "Fix timing", which open the sync editor in the player.
    val lyricsSyncAccess = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            com.theveloper.pixelplay.presentation.lyrics.sync.LyricsSyncEntryPoint::class.java
        )
    }
    var storedLyricsDoc by remember(song.id) {
        mutableStateOf<com.theveloper.pixelplay.data.model.LyricsDoc?>(null)
    }
    LaunchedEffect(showEditSheet, song.id) {
        if (showEditSheet) {
            storedLyricsDoc = runCatching {
                lyricsSyncAccess.lyricsRepository().getStoredLyrics(song)?.first?.document
            }.getOrNull()
        }
    }

    EditSongSheet(
        visible = showEditSheet,
        song = song,
        onDismiss = { showEditSheet = false },
        storedLyricsDoc = storedLyricsDoc,
        onSyncLyrics = { changeWords ->
            showEditSheet = false
            val editor = lyricsSyncAccess.lyricsSyncEditor()
            val opening = editor.requestOpen(
                song,
                if (changeWords) com.theveloper.pixelplay.presentation.viewmodel.SyncEntry.WORDS
                else com.theveloper.pixelplay.presentation.viewmodel.SyncEntry.FIX_TIMING
            )
            // While Cast or Spotify Connect plays the editor explains instead of opening: starting
            // this song would send it to the speaker.
            if (opening && !editor.isCurrentSong(song.id)) onPlaySong()
            onDismiss()
        },
        onSave = { title, artist, album, albumArtist, composer, genre, lyrics, trackNumber, discNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArt ->
            onEditSong(
                title,
                artist,
                album,
                albumArtist,
                composer,
                genre,
                lyrics,
                trackNumber,
                discNumber,
                replayGainTrackGainDb,
                replayGainAlbumGainDb,
                coverArt
            )
            showEditSheet = false
        },
    )

    val artistPickerSheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    if (showArtistPicker && resolvedArtists.isNotEmpty()) {
        com.theveloper.pixelplay.presentation.components.player.PlayerArtistPickerBottomSheet(
            song = song,
            artists = resolvedArtists,
            sheetState = artistPickerSheetState,
            onDismiss = { showArtistPicker = false },
            onArtistClick = { artist ->
                showArtistPicker = false
                onNavigateToArtistById(artist.id)
            }
        )
    }

    if (showTonePickerDialog) {
        ToneTargetPickerDialog(
            onDismiss = { showTonePickerDialog = false },
            onTargetSelected = { target ->
                showTonePickerDialog = false
                toneConfirmationTarget = target
            }
        )
    }

    toneConfirmationTarget?.let { target ->
        ToneConfirmationDialog(
            song = song,
            target = target,
            onDismiss = { toneConfirmationTarget = null },
            onConfirm = {
                toneConfirmationTarget = null
                setCurrentSongAsTone(target)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToneTargetPickerDialog(
    onDismiss: () -> Unit,
    onTargetSelected: (ToneTarget) -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        AdaptiveDialogSurface(
            shape = AbsoluteSmoothCornerShape(
                cornerRadiusTR = 32.dp,
                smoothnessAsPercentBR = 60,
                cornerRadiusBR = 32.dp,
                smoothnessAsPercentTL = 60,
                cornerRadiusTL = 32.dp,
                smoothnessAsPercentBL = 60,
                cornerRadiusBL = 32.dp,
                smoothnessAsPercentTR = 60,
            ),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDialogIcon(target = null)
                    Text(
                        text = stringResource(R.string.song_info_tone_picker_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = stringResource(R.string.song_info_tone_picker_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier.clip(RoundedCornerShape(22.dp)),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    ToneTarget.values().forEach { target ->
                        ToneTargetOption(
                            target = target,
                            onClick = { onTargetSelected(target) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneTargetOption(
    target: ToneTarget,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape = RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
        leadingContent = {
            ToneDialogIcon(
                target = target,
                modifier = Modifier.size(42.dp),
                iconModifier = Modifier.size(22.dp),
            )
        },
        headlineContent = {
            Text(
                text = stringResource(target.titleResId),
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = {
            Text(stringResource(target.subtitleResId))
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToneConfirmationDialog(
    song: Song,
    target: ToneTarget,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        AdaptiveDialogSurface(
            shape = AbsoluteSmoothCornerShape(
                cornerRadiusTR = 32.dp,
                smoothnessAsPercentBR = 60,
                cornerRadiusBR = 32.dp,
                smoothnessAsPercentTL = 60,
                cornerRadiusTL = 32.dp,
                smoothnessAsPercentBL = 60,
                cornerRadiusBL = 32.dp,
                smoothnessAsPercentTR = 60,
            ),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDialogIcon(target = target)
                    Text(
                        text = stringResource(R.string.song_info_tone_confirm_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.song_info_tone_confirm_body,
                        song.title,
                        stringResource(target.confirmLabelResId),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    FilledTonalButton(onClick = onConfirm) {
                        Text(stringResource(R.string.song_info_tone_confirm_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneDialogIcon(
    target: ToneTarget?,
    modifier: Modifier = Modifier.size(56.dp),
    iconModifier: Modifier = Modifier.size(28.dp),
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when (target) {
            ToneTarget.Ringtone -> Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            ToneTarget.Notification -> Icon(
                painter = painterResource(R.drawable.rounded_notifications_active_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            ToneTarget.Alarm -> Icon(
                painter = painterResource(R.drawable.rounded_alarm_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            null -> Icon(
                painter = painterResource(R.drawable.rounded_notifications_active_24),
                contentDescription = null,
                modifier = iconModifier,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun RingtoneActionButton(
    modifier: Modifier,
    showText: Boolean,
    compactText: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }

    if (showText) {
        Row(
            modifier = modifier
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.secondaryContainer)
                .actionButtonClickable(onClick = onClick, enabled = true, shape = CircleShape, interactionSource = source)
                .padding(horizontal = if (compactText) 12.dp else 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSecondaryContainer) {
                Icon(
                    modifier = Modifier.size(if (compactText) 20.dp else 24.dp),
                    painter = painterResource(R.drawable.rounded_notifications_active_24),
                    contentDescription = stringResource(R.string.song_info_cd_set_sound_as),
                )
                Spacer(Modifier.width(if (compactText) 6.dp else 8.dp))
                Text(
                    text = stringResource(
                        if (compactText) R.string.song_info_set_sound_as_short else R.string.song_info_set_sound_as_long
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.secondaryContainer)
                .actionButtonClickable(onClick = onClick, enabled = true, shape = CircleShape, interactionSource = source),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                painter = painterResource(R.drawable.rounded_notifications_active_24),
                contentDescription = stringResource(R.string.song_info_cd_set_sound_as),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

private val ToneTarget.titleResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_title
        ToneTarget.Notification -> R.string.song_info_tone_notification_title
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_title
    }

private val ToneTarget.subtitleResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_subtitle
        ToneTarget.Notification -> R.string.song_info_tone_notification_subtitle
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_subtitle
    }

private val ToneTarget.confirmLabelResId: Int
    get() = when (this) {
        ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_label
        ToneTarget.Notification -> R.string.song_info_tone_notification_label
        ToneTarget.Alarm -> R.string.song_info_tone_alarm_label
    }

@Composable
private fun SongInfoSegmentedListItem(
    headline: String,
    supporting: String,
    icon: ImageVector,
    iconDescription: String,
    shape: Shape,
    onClick: (() -> Unit)? = null,
) {
    val modifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .let { baseModifier ->
            if (onClick != null) {
                baseModifier.clickable(onClick = onClick)
            } else {
                baseModifier
            }
        }

    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(headline) },
            supportingContent = { Text(supporting) },
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDescription,
                )
            }
        )
    }
}

/**
 * The surface for the sheet's action buttons, sized/shaped exactly like the button it replaces
 * (arbitrary [Shape]) so the existing weight-squish press animation keeps working unchanged.
 */
private fun Modifier.actionButtonSurface(
    shape: Shape,
    color: Color
): Modifier = this.clip(shape).background(color)

/** The action buttons' click: clipped to [shape], with a ripple. */
private fun Modifier.actionButtonClickable(
    onClick: () -> Unit,
    enabled: Boolean,
    shape: Shape,
    interactionSource: MutableInteractionSource
): Modifier = this
    .clip(shape)
    .clickable(
        interactionSource = interactionSource,
        indication = ripple(),
        enabled = enabled,
        onClick = onClick
    )

@Composable
private fun Row1Actions(
    isFavorite: Boolean,
    onPlaySong: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShareClick: () -> Unit,
    onSongDropClick: () -> Unit,
    playButtonShape: Shape,
    evenCornerRadiusElems: androidx.compose.ui.unit.Dp
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val playInteractionSource = remember { MutableInteractionSource() }
    val isPlayPressed by playInteractionSource.collectIsPressedAsState()
    var playVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isPlayPressed) {
        if (isPlayPressed) {
            playVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            playVisualPressed = false
        }
    }

    val favoriteInteractionSource = remember { MutableInteractionSource() }
    val isFavoritePressed by favoriteInteractionSource.collectIsPressedAsState()
    var favoriteVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isFavoritePressed) {
        if (isFavoritePressed) {
            favoriteVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            favoriteVisualPressed = false
        }
    }

    val songDropInteractionSource = remember { MutableInteractionSource() }
    val shareInteractionSource = remember { MutableInteractionSource() }
    val isSharePressed by shareInteractionSource.collectIsPressedAsState()
    var shareVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isSharePressed) {
        if (isSharePressed) {
            shareVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            shareVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionPlay by animateFloatAsState(
        targetValue = if (playVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "PlayPressFraction"
    )
    val pressFractionFavorite by animateFloatAsState(
        targetValue = if (favoriteVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "FavoritePressFraction"
    )
    val pressFractionShare by animateFloatAsState(
        targetValue = if (shareVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "SharePressFraction"
    )

    val weightPlay = (0.5f + 0.08f * pressFractionPlay - 0.05f * pressFractionFavorite - 0.05f * pressFractionShare).coerceAtLeast(0.1f)
    val weightFavorite = (0.25f + 0.08f * pressFractionFavorite - 0.04f * pressFractionPlay - 0.03f * pressFractionShare).coerceAtLeast(0.05f)
    val weightShare = (0.25f + 0.08f * pressFractionShare - 0.04f * pressFractionPlay - 0.03f * pressFractionFavorite).coerceAtLeast(0.05f)

    // Local favorite button animations
    val favoriteButtonCornerRadius by animateDpAsState(
        targetValue = if (isFavorite) evenCornerRadiusElems else 60.dp,
        animationSpec = tween(durationMillis = 300), label = "FavoriteCornerAnimation"
    )
    val favoriteButtonContainerColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContainerColorAnimation"
    )
    val favoriteButtonContentColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContentColorAnimation"
    )

    val favoriteButtonShape = remember(favoriteButtonCornerRadius) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = favoriteButtonCornerRadius, smoothnessAsPercentBR = 60, cornerRadiusBR = favoriteButtonCornerRadius,
            smoothnessAsPercentTL = 60, cornerRadiusTL = favoriteButtonCornerRadius, smoothnessAsPercentBL = 60,
            cornerRadiusBL = favoriteButtonCornerRadius, smoothnessAsPercentTR = 60
        )
    }
    val heart = rememberIconMotion()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(weightPlay)
                .heightIn(min = 80.dp)
                .actionButtonSurface(playButtonShape, MaterialTheme.colorScheme.primaryContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            playVisualPressed = true
                            android.util.Log.d("PixelPlayerDebug", "Row1Actions: Play clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                playVisualPressed = false
                                clickPending = false
                                onPlaySong()
                            }
                        }
                    },
                    enabled = true,
                    shape = playButtonShape,
                    interactionSource = playInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.song_info_cd_play),
                )
                Spacer(Modifier.width(6.dp))
                TightWrapText(
                    text = stringResource(R.string.song_info_action_play),
                    modifier = Modifier.padding(end = 4.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 22.sp,
                    style = MaterialTheme.typography.titleLarge
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(weightFavorite)
                .fillMaxHeight()
                .actionButtonSurface(favoriteButtonShape, favoriteButtonContainerColor)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            favoriteVisualPressed = true
                            heart.play()
                            android.util.Log.d("PixelPlayerDebug", "Row1Actions: Favorite clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                favoriteVisualPressed = false
                                clickPending = false
                                onToggleFavorite()
                            }
                        }
                    },
                    enabled = true,
                    shape = favoriteButtonShape,
                    interactionSource = favoriteInteractionSource
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                painter = movingIcon(if (isFavorite) R.drawable.player_favorite_filled_24 else R.drawable.player_favorite_24, heart),
                contentDescription = stringResource(
                    if (isFavorite) R.string.song_info_cd_remove_from_favorites else R.string.song_info_cd_add_to_favorites
                ),
                tint = favoriteButtonContentColor
            )
        }

        Box(
            modifier = Modifier
                .weight(weightShare)
                .fillMaxHeight()
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.secondaryContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            shareVisualPressed = true
                            android.util.Log.d("PixelPlayerDebug", "Row1Actions: Share clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                shareVisualPressed = false
                                clickPending = false
                                onShareClick()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = shareInteractionSource
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                imageVector = Icons.Rounded.Share,
                contentDescription = stringResource(R.string.song_info_cd_share_song_file),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        // Song Drop, next to Share: opens the picker of phones nearby (spec 5).
        Box(
            modifier = Modifier
                .weight(0.25f)
                .fillMaxHeight()
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.tertiaryContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(120)
                                clickPending = false
                                onSongDropClick()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = songDropInteractionSource
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                imageVector = Icons.Rounded.PhonelinkRing,
                contentDescription = stringResource(R.string.songdrop_button_cd),
                tint = MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}

@Composable
private fun Row2Actions(
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val queueInteractionSource = remember { MutableInteractionSource() }
    val isQueuePressed by queueInteractionSource.collectIsPressedAsState()
    var queueVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isQueuePressed) {
        if (isQueuePressed) {
            queueVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            queueVisualPressed = false
        }
    }

    val nextInteractionSource = remember { MutableInteractionSource() }
    val isNextPressed by nextInteractionSource.collectIsPressedAsState()
    var nextVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isNextPressed) {
        if (isNextPressed) {
            nextVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            nextVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionQueue by animateFloatAsState(
        targetValue = if (queueVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "QueuePressFraction"
    )
    val pressFractionNext by animateFloatAsState(
        targetValue = if (nextVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "NextPressFraction"
    )

    val weightQueue = (0.6f + 0.08f * pressFractionQueue - 0.08f * pressFractionNext).coerceAtLeast(0.1f)
    val weightNext = (0.4f + 0.08f * pressFractionNext - 0.08f * pressFractionQueue).coerceAtLeast(0.1f)
    val queue = rememberIconMotion()
    val next = rememberIconMotion()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(weightQueue)
                .heightIn(min = 66.dp)
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.tertiaryContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            queueVisualPressed = true
                            queue.play()
                            android.util.Log.d("PixelPlayerDebug", "Row2Actions: AddToQueue clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                queueVisualPressed = false
                                clickPending = false
                                onAddToQueue()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = queueInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onTertiaryContainer) {
                Icon(
                    movingIcon(R.drawable.player_queue_music_24, queue),
                    contentDescription = stringResource(R.string.song_info_cd_add_to_queue),
                )
                Spacer(Modifier.width(6.dp))
                TightWrapText(
                    text = stringResource(R.string.song_info_action_add_to_queue),
                    modifier = Modifier.padding(end = 4.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 20.sp
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(weightNext)
                .heightIn(min = 66.dp)
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.tertiary)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            nextVisualPressed = true
                            next.play()
                            android.util.Log.d("PixelPlayerDebug", "Row2Actions: AddNextToQueue clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                nextVisualPressed = false
                                clickPending = false
                                onAddNextToQueue()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = nextInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onTertiary) {
                Icon(
                    movingIcon(R.drawable.player_queue_music_24, next),
                    contentDescription = stringResource(R.string.song_info_cd_queue_next)
                )
                Spacer(Modifier.width(6.dp))
                TightWrapText(
                    text = stringResource(R.string.song_info_action_queue_next),
                    modifier = Modifier.padding(end = 4.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

@Composable
private fun Row3Actions(
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val playlistInteractionSource = remember { MutableInteractionSource() }
    val isPlaylistPressed by playlistInteractionSource.collectIsPressedAsState()
    var playlistVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isPlaylistPressed) {
        if (isPlaylistPressed) {
            playlistVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            playlistVisualPressed = false
        }
    }

    val deleteInteractionSource = remember { MutableInteractionSource() }
    val isDeletePressed by deleteInteractionSource.collectIsPressedAsState()
    var deleteVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isDeletePressed) {
        if (isDeletePressed) {
            deleteVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            deleteVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionPlaylist by animateFloatAsState(
        targetValue = if (playlistVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "PlaylistPressFraction"
    )
    val pressFractionDelete by animateFloatAsState(
        targetValue = if (deleteVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "DeletePressFraction"
    )

    val weightPlaylist = (0.5f + 0.08f * pressFractionPlaylist - 0.08f * pressFractionDelete).coerceAtLeast(0.1f)
    val weightDelete = (0.5f + 0.08f * pressFractionDelete - 0.08f * pressFractionPlaylist).coerceAtLeast(0.1f)
    val add = rememberIconMotion()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(weightPlaylist)
                .heightIn(min = 66.dp)
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.secondaryContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            playlistVisualPressed = true
                            add.play()
                            android.util.Log.d("PixelPlayerDebug", "Row3Actions: AddToPlaylist clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                playlistVisualPressed = false
                                clickPending = false
                                onAddToPlaylist()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = playlistInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSecondaryContainer) {
                Icon(
                    movingIcon(R.drawable.symbol_playlist_add_24, add),
                    contentDescription = stringResource(R.string.song_info_cd_add_to_playlist)
                )
                Spacer(Modifier.width(6.dp))
                TightWrapText(
                    text = stringResource(R.string.common_playlist),
                    modifier = Modifier.padding(end = 4.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 20.sp
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(weightDelete)
                .heightIn(min = 66.dp)
                .actionButtonSurface(CircleShape, MaterialTheme.colorScheme.errorContainer)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            deleteVisualPressed = true
                            android.util.Log.d("PixelPlayerDebug", "Row3Actions: Delete clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                deleteVisualPressed = false
                                clickPending = false
                                onDelete()
                            }
                        }
                    },
                    enabled = true,
                    shape = CircleShape,
                    interactionSource = deleteInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onErrorContainer) {
                Icon(
                    Icons.Default.DeleteForever,
                    contentDescription = stringResource(R.string.song_info_action_delete)
                )
                Spacer(Modifier.width(6.dp))
                TightWrapText(
                    text = stringResource(R.string.song_info_action_delete),
                    modifier = Modifier.padding(end = 4.dp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Row4Actions(
    isPixelPlayWatchAvailable: Boolean,
    isSendingToWatch: Boolean,
    shouldOfferWatchTransfer: Boolean,
    shouldShowWatchTransferLoading: Boolean,
    currentSongTransferPercent: Int,
    currentSongTransferStatus: String?,
    currentSongTransferTotalBytes: Long,
    onRingtoneClick: () -> Unit,
    onSendToWatchClick: () -> Unit,
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val ringtoneInteractionSource = remember { MutableInteractionSource() }
    val isRingtonePressed by ringtoneInteractionSource.collectIsPressedAsState()
    var ringtoneVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isRingtonePressed) {
        if (isRingtonePressed) {
            ringtoneVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            ringtoneVisualPressed = false
        }
    }

    val watchInteractionSource = remember { MutableInteractionSource() }
    val isWatchPressed by watchInteractionSource.collectIsPressedAsState()
    var watchVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isWatchPressed) {
        if (isWatchPressed) {
            watchVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            watchVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionRingtone by animateFloatAsState(
        targetValue = if (ringtoneVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "RingtonePressFraction"
    )
    val pressFractionWatch by animateFloatAsState(
        targetValue = if (watchVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "WatchPressFraction"
    )

    val weightRingtone = (0.38f + 0.08f * pressFractionRingtone - 0.08f * pressFractionWatch).coerceAtLeast(0.1f)
    val weightWatch = (0.62f + 0.08f * pressFractionWatch - 0.08f * pressFractionRingtone).coerceAtLeast(0.1f)

    val sendToWatchContainerColor by animateColorAsState(
        targetValue = if (isSendingToWatch) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        animationSpec = tween(durationMillis = 250),
        label = "SendToWatchContainerColorAnimation"
    )
    val sendToWatchContentColor by animateColorAsState(
        targetValue = if (isSendingToWatch) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        animationSpec = tween(durationMillis = 250),
        label = "SendToWatchContentColorAnimation"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        RingtoneActionButton(
            modifier = Modifier
                .weight(weightRingtone)
                .fillMaxHeight(),
            showText = true,
            compactText = true,
            interactionSource = ringtoneInteractionSource,
            onClick = {
                if (clickPending) return@RingtoneActionButton
                clickPending = true
                ringtoneVisualPressed = true
                android.util.Log.d("PixelPlayerDebug", "Row4Actions: Ringtone clicked")
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    ringtoneVisualPressed = false
                    clickPending = false
                    onRingtoneClick()
                }
            },
        )

        val watchEnabled = shouldOfferWatchTransfer && !isSendingToWatch
        val watchContainerColor = if (isPixelPlayWatchAvailable) {
            sendToWatchContainerColor
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val watchContentColor = if (isPixelPlayWatchAvailable) {
            sendToWatchContentColor
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
        Row(
            modifier = Modifier
                .weight(weightWatch)
                .fillMaxHeight()
                .actionButtonSurface(CircleShape, watchContainerColor)
                .actionButtonClickable(
                    onClick = {
                        if (!clickPending) {
                            clickPending = true
                            watchVisualPressed = true
                            android.util.Log.d("PixelPlayerDebug", "Row4Actions: SendToWatch clicked")
                            coroutineScope.launch {
                                kotlinx.coroutines.delay(180)
                                watchVisualPressed = false
                                clickPending = false
                                onSendToWatchClick()
                            }
                        }
                    },
                    enabled = watchEnabled,
                    shape = CircleShape,
                    interactionSource = watchInteractionSource
                )
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides watchContentColor) {
                if (shouldShowWatchTransferLoading) {
                    LoadingIndicator(modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.song_info_checking_watch),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (isSendingToWatch) {
                    LoadingIndicator(modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            currentSongTransferStatus == com.theveloper.pixelplay.shared.WearTransferProgress.STATUS_TRANSFERRING && currentSongTransferTotalBytes > 0L ->
                                stringResource(
                                    R.string.song_info_transferring_percent,
                                    currentSongTransferPercent
                                )
                            currentSongTransferStatus == com.theveloper.pixelplay.shared.WearTransferProgress.STATUS_TRANSFERRING ->
                                stringResource(R.string.song_info_transferring_to_watch)
                            else ->
                                stringResource(R.string.song_info_transfer_in_progress)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.rounded_watch_arrow_down_24),
                        contentDescription = stringResource(
                            if (isPixelPlayWatchAvailable) {
                                R.string.song_info_cd_send_to_watch
                            } else {
                                R.string.song_info_watch_unavailable
                            }
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (isPixelPlayWatchAvailable) {
                                R.string.song_info_send_to_watch
                            } else {
                                R.string.song_info_watch_unavailable
                            }
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

