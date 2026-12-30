@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.theveloper.pixelplay.presentation.spotify.dashboard

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.database.SpotifyPlaylistEntity
import com.theveloper.pixelplay.data.service.PlaybackErrorInfo
import com.theveloper.pixelplay.data.spotify.SkipReason
import com.theveloper.pixelplay.data.spotify.SkippedPlaylist
import com.theveloper.pixelplay.data.youtube.PlaybackDiagnosticsReport
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.components.motion.springyPress
import com.theveloper.pixelplay.presentation.components.redesign.ActionTone
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.BadgeTone
import com.theveloper.pixelplay.presentation.components.redesign.GroupPosition
import com.theveloper.pixelplay.presentation.components.redesign.HomeSectionHeader
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignActionButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignCover
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.RedesignScreenHeader
import com.theveloper.pixelplay.presentation.components.redesign.RedesignSectionLabel
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge
import com.theveloper.pixelplay.presentation.components.redesign.badgeTones
import com.theveloper.pixelplay.presentation.components.redesign.calmOn
import com.theveloper.pixelplay.presentation.components.redesign.groupedRowShape
import com.theveloper.pixelplay.presentation.model.LocalDeveloperMode
import com.theveloper.pixelplay.presentation.social.FriendsFormat
import com.theveloper.pixelplay.presentation.social.SpotifySharingDiagnosticsCard
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.flexStyle
import kotlinx.coroutines.delay
import java.text.NumberFormat

/*
 * The Spotify page, in the language of Home and Friends (components/redesign): flat surface, 16 dp gutter, 20 dp between
 * blocks, 24 dp before a section.
 *
 *   account     28 dp corners, primaryContainer, 20 dp padding. A 60 dp Cookie9 with the account's initial at 20/20; a 216 dp Clover4
 *               (primary) and a 68 dp Sunny (tertiary) hang over the top end corner and end 112 and 104 dp down; the words start
 *               116 dp down, so no text ever lies on a shape. Name 26/30, e-mail 14/20, 16 dp, songs and playlists 16/22, 12 dp,
 *               a 10 dp bar, 10 dp, two lines about the audio (or the import that is running, in the same place), 16 dp, the actions.
 *   places      12 dp under it, 10 dp apart: Browse (tertiaryContainer, Flower) and Friends (secondaryContainer, SoftBurst), 128 dp
 *               at least; the 132 dp shapes end 70 dp down, the words start at 74. Stacked on a narrow phone or with large text.
 *   signed out  The same card, taller: shapes in the top 216 dp, words from 232.
 */

/** Everything the page can do, so the drawing below needs no ViewModel. */
@Immutable
internal data class SpotifyDashboardActions(
    val onBack: () -> Unit = {},
    val onSignIn: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onSync: () -> Unit = {},
    val onFindAudio: () -> Unit = {},
    val onBrowse: () -> Unit = {},
    val onFriends: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onTestPlayback: () -> Unit = {},
    val onDismissTest: () -> Unit = {},
    val onDeepProbe: () -> Unit = {},
    val onDismissProbe: () -> Unit = {},
    val onClearError: () -> Unit = {},
    val onConnectYouTube: () -> Unit = {},
    val onDisconnectYouTube: () -> Unit = {},
)

/**
 * Estado de la cuenta de Spotify: qué se ha importado y cuánto de eso ya tiene audio
 * emparejado en YouTube Music.
 */
@Composable
fun SpotifyDashboardScreen(
    onBackClick: () -> Unit,
    onBrowseClick: () -> Unit = {},
    onOpenYouTubeLogin: () -> Unit = {},
    onFriendsClick: () -> Unit = {},
    viewModel: SpotifyDashboardViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Los contadores de emparejamiento son una consulta puntual, no un Flow: se refrescan
    // al entrar y cada vez que termina una importación.
    LaunchedEffect(uiState.isSyncing, uiState.totalSongs) {
        viewModel.refreshMatchCounts()
    }

    // The first state is always the empty one, which looks the same as "signed out": wait a moment before saying so.
    val emptyState = remember { SpotifyDashboardUiState() }
    var settled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        settled = true
    }

    val actions = remember(viewModel, onBackClick, onBrowseClick, onOpenYouTubeLogin, onFriendsClick) {
        SpotifyDashboardActions(
            onBack = onBackClick,
            onSignIn = viewModel::signIn,
            onReconnect = viewModel::reconnect,
            onSync = viewModel::syncNow,
            onFindAudio = viewModel::matchNow,
            onBrowse = onBrowseClick,
            onFriends = onFriendsClick,
            onDisconnect = viewModel::logout,
            onTestPlayback = viewModel::runDiagnostics,
            onDismissTest = viewModel::dismissDiagnostics,
            onDeepProbe = viewModel::runDeepProbe,
            onDismissProbe = viewModel::dismissDeepProbe,
            onClearError = viewModel::clearPlaybackError,
            onConnectYouTube = onOpenYouTubeLogin,
            onDisconnectYouTube = viewModel::signOutYouTube,
        )
    }

    SpotifyDashboardContent(
        uiState = uiState,
        actions = actions,
        clientIdMissing = !viewModel.hasClientId(),
        // Playback tests, error cards and the YouTube account are testing tools: Developer mode only.
        developerMode = LocalDeveloperMode.current,
        loading = uiState == emptyState && (!settled || viewModel.isSignedInNow()),
        sharingDiagnostics = { SpotifySharingDiagnosticsCard() },
    )

    // El código que el usuario teclea en google.com/device, mientras se sondea en segundo plano.
    uiState.youTubeSignInPrompt?.let { prompt ->
        YouTubeSignInDialog(prompt = prompt, onDismiss = viewModel::cancelYouTubeSignIn)
    }

    uiState.youTubeSignInError?.let { error ->
        AdaptiveAlertDialog(
            onDismissRequest = viewModel::dismissYouTubeError,
            confirmButton = {
                TextButton(onClick = viewModel::dismissYouTubeError) { Text(stringResource(R.string.common_ok)) }
            },
            title = { Text("YouTube sign-in") },
            text = { Text(error) }
        )
    }
}

/**
 * The page itself. [sharingDiagnostics] is drawn with the developer results while signed in; it brings its own ViewModel, so
 * it comes from outside. [skippedOpenAtFirst] is for looking at the opened list in a render test.
 */
@Composable
internal fun SpotifyDashboardContent(
    uiState: SpotifyDashboardUiState,
    actions: SpotifyDashboardActions,
    clientIdMissing: Boolean,
    developerMode: Boolean,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    skippedOpenAtFirst: Boolean = false,
    sharingDiagnostics: (@Composable () -> Unit)? = null,
) {
    var skippedOpen by rememberSaveable { mutableStateOf(skippedOpenAtFirst) }
    var askingToDisconnect by rememberSaveable { mutableStateOf(false) }
    if (askingToDisconnect) {
        DisconnectDialog(
            onConfirm = { askingToDisconnect = false; actions.onDisconnect() },
            onDismiss = { askingToDisconnect = false },
        )
    }
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // How much text fits beside each other: a 320 dp phone and large text both stack what is side by side.
        val sideBySide = maxWidth / LocalDensity.current.fontScale >= SideBySideWidth
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 160.dp),
        ) {
            item(key = "header") {
                RedesignScreenHeader(wide = "Your ", accent = "Spotify", onBack = actions.onBack)
            }

            if (loading) {
                item(key = "loading") { LoadingCard(Modifier.padding(top = BlockGap)) }
                return@LazyColumn
            }

            if (uiState.reconnectRequired) {
                item(key = "login-stopped") {
                    SignInAgainCard(
                        title = "Your Spotify login stopped working",
                        text = "It has expired, or it wasn't allowed to read your library and playlists. " +
                            "Signing in again fixes it. Everything already imported and matched stays.",
                        button = "Sign in to Spotify again",
                        icon = Icons.Rounded.LinkOff,
                        urgent = true,
                        onSignIn = actions.onReconnect,
                        modifier = Modifier.padding(top = BlockGap),
                    )
                }
            }

            item(key = "account") {
                if (uiState.isLoggedIn) {
                    AccountCard(
                        uiState = uiState,
                        sideBySide = sideBySide,
                        onSync = actions.onSync,
                        onFindAudio = actions.onFindAudio,
                        modifier = Modifier.padding(top = BlockGap),
                    )
                } else {
                    ConnectCard(
                        clientIdMissing = clientIdMissing,
                        onSignIn = actions.onSignIn,
                        modifier = Modifier.padding(top = BlockGap),
                    )
                }
            }

            if (uiState.isLoggedIn) {
                item(key = "places") {
                    PlaceTiles(
                        sideBySide = sideBySide,
                        onBrowse = actions.onBrowse,
                        onFriends = actions.onFriends,
                        modifier = Modifier.padding(top = GroupTopGap),
                    )
                }
            }

            if (uiState.historyReconnectNeeded && !uiState.reconnectRequired) {
                item(key = "history-permission") {
                    SignInAgainCard(
                        title = "Smarter mixes",
                        text = "PixlAudio can learn from your recently played songs and the artists you follow on Spotify. " +
                            "Sign in once more to allow it. Everything already imported and matched stays.",
                        button = "Sign in to Spotify again",
                        icon = Icons.Rounded.History,
                        urgent = false,
                        onSignIn = actions.onReconnect,
                        modifier = Modifier.padding(top = BlockGap),
                    )
                }
            }

            if (uiState.skippedPlaylists.isNotEmpty()) {
                item(key = "skipped") {
                    SkippedPlaylists(
                        skipped = uiState.skippedPlaylists,
                        open = skippedOpen,
                        onToggle = { skippedOpen = !skippedOpen },
                        modifier = Modifier.padding(top = BlockGap),
                    )
                }
            }

            if (developerMode) {
                item(key = "developer") {
                    DeveloperRows(uiState = uiState, actions = actions, modifier = Modifier.padding(top = SectionGap))
                }
                if (uiState.isDiagnosing || uiState.diagnosticsReport != null) {
                    item(key = "developer-test") {
                        PlaybackTestCard(
                            isRunning = uiState.isDiagnosing,
                            report = uiState.diagnosticsReport,
                            onDismiss = actions.onDismissTest,
                            modifier = Modifier.padding(top = GroupTopGap),
                        )
                    }
                }
                if (uiState.isDeepProbing || uiState.deepProbeReport != null) {
                    item(key = "developer-probe") {
                        DeepProbeCard(
                            isRunning = uiState.isDeepProbing,
                            report = uiState.deepProbeReport,
                            onDismiss = actions.onDismissProbe,
                            modifier = Modifier.padding(top = GroupTopGap),
                        )
                    }
                }
                uiState.lastPlaybackError?.let { error ->
                    item(key = "developer-error") {
                        PlaybackErrorCard(
                            error = error,
                            onDismiss = actions.onClearError,
                            modifier = Modifier.padding(top = GroupTopGap),
                        )
                    }
                }
                if (uiState.isLoggedIn && sharingDiagnostics != null) {
                    item(key = "developer-sharing") {
                        // The card's own corners are 20 dp; this clip gives it the page's 28.
                        Box(
                            Modifier
                                .padding(start = Redesign.Gutter, end = Redesign.Gutter, top = GroupTopGap)
                                .fillMaxWidth()
                                .clip(CardShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) { sharingDiagnostics() }
                    }
                }
            }

            if (uiState.playlists.isNotEmpty()) {
                item(key = "playlists-title") {
                    HomeSectionHeader(wide = "Imported ", accent = "playlists", modifier = Modifier.padding(top = SectionGap))
                }
                itemsIndexed(
                    items = uiState.playlists,
                    key = { _, playlist -> "playlist-" + playlist.id },
                    contentType = { _, _ -> "playlist" },
                ) { index, playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        shape = groupedRowShape(index, uiState.playlists.size),
                        modifier = Modifier.padding(top = if (index == 0) GroupTopGap else Redesign.GroupGap),
                    )
                }
            }

            if (uiState.isLoggedIn) {
                item(key = "disconnect") {
                    RedesignGroupedRow(
                        title = "Disconnect Spotify",
                        subtitle = "Also removes what you imported.",
                        shape = groupedRowShape(0, 1),
                        leading = { RowBadge(Icons.AutoMirrored.Rounded.Logout, BadgeShape.Circle, badgeTones()[3]) },
                        onClick = { askingToDisconnect = true },
                        modifier = Modifier.padding(start = Redesign.Gutter, end = Redesign.Gutter, top = SectionGap),
                        minHeight = 68.dp,
                    )
                }
            }
        }
    }
}

// ─── The account ─────────────────────────────────────────────────────────────────────────────

/** Where the import stands: a lead, one quiet line under it, and how full the bar is (null: there is nothing to measure yet). */
@Immutable
private data class ImportStatus(val lead: String, val detail: String? = null, val fraction: Float? = null, val percent: Int? = null)

private fun importStatus(state: SpotifyDashboardUiState): ImportStatus {
    val tracked = state.matchedCount + state.pendingMatchCount + state.unmatchedCount
    return when {
        state.isSyncing -> ImportStatus(
            lead = if (state.matchStatus == null) "Importing from Spotify" else "Importing and finding audio",
            detail = state.syncStatus ?: "You can leave this page while it runs",
            fraction = (state.syncPercent ?: 0) / 100f,
            percent = state.syncPercent,
        )
        state.matchStatus != null -> ImportStatus(
            lead = "Finding audio",
            detail = state.matchStatus,
            fraction = (state.matchPercent ?: 0) / 100f,
            percent = state.matchPercent,
        )
        tracked > 0 -> {
            val rest = buildList {
                if (state.pendingMatchCount > 0) add("${grouped(state.pendingMatchCount)} still looking")
                if (state.unmatchedCount > 0) add("${grouped(state.unmatchedCount)} with no match")
            }
            ImportStatus(
                lead = when {
                    rest.isEmpty() -> "All ready to play"
                    state.matchedCount == 0 -> "None ready to play yet"
                    else -> "${grouped(state.matchedCount)} ready to play"
                },
                detail = rest.joinToString(", ").ifEmpty { null },
                fraction = state.matchedCount.toFloat() / tracked,
            )
        }
        state.totalSongs == 0 -> ImportStatus("Nothing imported yet", "Sync brings in your liked songs and playlists")
        else -> ImportStatus("Checking what is ready to play", fraction = 0f)
    }
}

@Composable
private fun AccountCard(
    uiState: SpotifyDashboardUiState,
    sideBySide: Boolean,
    onSync: () -> Unit,
    onFindAudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val quiet = scheme.onPrimaryContainer.copy(alpha = 0.86f)
    val status = importStatus(uiState)
    LoudCard(modifier) {
        AccountShapes()
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            AccountBadge(uiState.accountName)
            Spacer(Modifier.height(36.dp))
            Text(
                text = uiState.accountName ?: "Spotify account",
                style = flexStyle(NameBase, WideSpec),
                color = scheme.onPrimaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            uiState.accountEmail?.let {
                Text(it, style = BodyText, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(200))
                    .semantics(mergeDescendants = true) {}
            ) {
                if (uiState.totalSongs > 0 || uiState.playlists.isNotEmpty()) {
                    Text(
                        text = songCount(uiState.totalSongs) + " in " +
                            pluralStringResource(R.plurals.spotify_playlists_count, uiState.playlists.size, uiState.playlists.size),
                        style = RedesignType.RowTitle,
                        color = scheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (status.fraction != null) {
                    ReadyBar(status.fraction)
                    Spacer(Modifier.height(10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(status.lead, style = RedesignType.Label, color = scheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                    if (status.percent != null) {
                        Text("${status.percent}%", style = RedesignType.Label, color = scheme.onPrimaryContainer, maxLines = 1)
                    }
                }
                if (status.detail != null) {
                    // While something runs this line changes all the time: one line, cut in the middle, so the card stays put.
                    val running = uiState.isSyncing || uiState.matchStatus != null
                    Text(
                        text = status.detail,
                        style = RedesignType.RowSubtitle,
                        color = quiet,
                        maxLines = if (running) 1 else 3,
                        overflow = if (running) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            val sync: @Composable (Modifier, GroupPosition) -> Unit = { buttonModifier, position ->
                RedesignActionButton(
                    label = if (uiState.isSyncing) "Syncing" else "Sync",
                    onClick = onSync,
                    modifier = buttonModifier,
                    icon = Icons.Rounded.Sync,
                    position = position,
                    busy = uiState.isSyncing,
                )
            }
            val find: @Composable (Modifier, GroupPosition) -> Unit = { buttonModifier, position ->
                RedesignActionButton(
                    label = "Find audio",
                    onClick = onFindAudio,
                    modifier = buttonModifier,
                    icon = Icons.Rounded.Search,
                    position = position,
                    enabled = uiState.totalSongs > 0,
                    containerColor = calmOn(scheme.onPrimaryContainer),
                    contentColor = scheme.onPrimaryContainer,
                )
            }
            if (sideBySide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
                    sync(Modifier.weight(1f), GroupPosition.First)
                    find(Modifier.weight(1f), GroupPosition.Last)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sync(Modifier.fillMaxWidth(), GroupPosition.Single)
                    find(Modifier.fillMaxWidth(), GroupPosition.Single)
                }
            }
        }
    }
}

/** The page's loud card: primaryContainer, 28 dp corners, whatever hangs over its edge cut off. */
@Composable
private fun LoudCard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        content = content,
    )
}

/** The account card's decoration; ends 112 dp down (see the note at the top). */
@Composable
private fun BoxScope.AccountShapes() {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.matchParentSize()) {
        HangingShape(MaterialShapes.Clover4Leaf.toShape(), scheme.primary, 216.dp, x = 48.dp, y = (-104).dp)
        HangingShape(MaterialShapes.Sunny.toShape(), scheme.tertiary, 68.dp, x = (-130).dp, y = 36.dp)
    }
}

/** A shape at a card's [corner], moved by [x] and [y] and never squeezed by the card. */
@Composable
private fun BoxScope.HangingShape(shape: Shape, color: Color, size: Dp, x: Dp, y: Dp, corner: Alignment = Alignment.TopEnd) {
    Box(
        Modifier
            .align(corner)
            .wrapContentSize(corner, unbounded = true)
            .offset(x = x, y = y)
            .size(size)
            .background(color, shape)
    )
}

/** Whose account it is: the first letter of the name, or a person while there is no name. */
@Composable
private fun AccountBadge(name: String?) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(60.dp)
            .background(scheme.onPrimaryContainer, MaterialShapes.Cookie9Sided.toShape())
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (name.isNullOrBlank()) {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = scheme.primaryContainer, modifier = Modifier.size(30.dp))
        } else {
            Text(FriendsFormat.initial(name), style = InitialText, color = scheme.primaryContainer, maxLines = 1)
        }
    }
}

/** How many songs have their audio, or how far the running import is: a 10 dp round bar. Read only while drawing. */
@Composable
private fun ReadyBar(fraction: Float, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val target = fraction.coerceIn(0f, 1f)
    val shown = animateFloatAsState(targetValue = target, animationSpec = tween(220), label = "readyBar")
    val track = scheme.onPrimaryContainer.copy(alpha = 0.16f)
    val fill = scheme.primary
    Box(
        modifier
            .fillMaxWidth()
            .height(10.dp)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }
            .drawBehind {
                val round = CornerRadius(size.height / 2f)
                drawRoundRect(track, cornerRadius = round)
                if (shown.value > 0f) {
                    val filled = (size.width * shown.value).coerceAtLeast(size.height)
                    val from = if (layoutDirection == LayoutDirection.Rtl) size.width - filled else 0f
                    drawRoundRect(fill, topLeft = Offset(from, 0f), size = Size(filled, size.height), cornerRadius = round)
                }
            }
    )
}

/** Not signed in: what signing in brings, and the button. */
@Composable
private fun ConnectCard(clientIdMissing: Boolean, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    LoudCard(modifier) {
        Box(Modifier.matchParentSize()) {
            HangingShape(MaterialShapes.Clover4Leaf.toShape(), scheme.primary, 264.dp, x = 64.dp, y = (-72).dp)
            HangingShape(MaterialShapes.Cookie9Sided.toShape(), scheme.tertiary, 140.dp, x = 28.dp, y = 76.dp, corner = Alignment.TopStart)
            HangingShape(MaterialShapes.SoftBurst.toShape(), scheme.secondary, 84.dp, x = (-26).dp, y = (-26).dp, corner = Alignment.TopStart)
            HangingShape(MaterialShapes.Flower.toShape(), scheme.secondaryContainer, 56.dp, x = (-28).dp, y = 148.dp)
            Box(
                Modifier
                    .offset(x = 128.dp, y = 40.dp)
                    .size(84.dp)
                    .background(scheme.onPrimaryContainer, MaterialShapes.Sunny.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = scheme.primaryContainer, modifier = Modifier.size(38.dp))
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 232.dp, bottom = 20.dp)) {
            Text(
                "Connect Spotify",
                style = flexStyle(ConnectBase, WideSpec),
                color = scheme.onPrimaryContainer,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Sign in to bring your liked songs and playlists into PixlAudio.",
                style = BodyText,
                color = scheme.onPrimaryContainer,
            )
            if (clientIdMissing) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                    Text("Spotify sign-in is not set up in this build.", style = RedesignType.Label, color = scheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(20.dp))
            RedesignActionButton(
                label = "Sign in with Spotify",
                onClick = onSignIn,
                enabled = !clientIdMissing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The account card's place for the moment before the account is known. */
@Composable
private fun LoadingCard(modifier: Modifier = Modifier) {
    LoudCard(modifier.semantics { contentDescription = "Loading" }) {
        Spacer(Modifier.height(340.dp))
        AccountShapes()
    }
}

/** One more sign-in: loud when the login broke ([urgent]), calm when it would only add something. */
@Composable
private fun SignInAgainCard(
    title: String,
    text: String,
    button: String,
    icon: ImageVector,
    urgent: Boolean,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val titleColor = if (urgent) scheme.onErrorContainer else scheme.onSurface
    Column(
        modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(if (urgent) scheme.errorContainer else scheme.surfaceContainer)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ShapeBadge(
                icon = rememberVectorPainter(icon),
                shape = if (urgent) BadgeShape.SoftBurst else BadgeShape.Clover4,
                containerColor = if (urgent) scheme.onErrorContainer else scheme.tertiaryContainer,
                iconTint = if (urgent) scheme.errorContainer else scheme.onTertiaryContainer,
                size = if (urgent) 52.dp else 40.dp,
                iconSize = if (urgent) 26.dp else 20.dp,
            )
            Text(
                title,
                style = if (urgent) AlertTitle else RedesignType.SectionTitle,
                color = titleColor,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        Text(text, style = BodyText, color = if (urgent) scheme.onErrorContainer else scheme.onSurfaceVariant)
        if (urgent) {
            RedesignActionButton(
                label = button,
                onClick = onSignIn,
                containerColor = scheme.error,
                contentColor = scheme.onError,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            RedesignActionButton(label = button, onClick = onSignIn, tone = ActionTone.Tonal)
        }
    }
}

/** Asked first: the whole import goes with the login, and the way back is a new import. */
@Composable
private fun DisconnectDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Disconnect Spotify?") },
        text = { Text(stringResource(R.string.accounts_log_out_ask_body, "Spotify")) },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text("Disconnect")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

// ─── Where to go from here ───────────────────────────────────────────────────────────────────

@Composable
private fun PlaceTiles(sideBySide: Boolean, onBrowse: () -> Unit, onFriends: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val browse: @Composable (Modifier) -> Unit = { tileModifier ->
        PlaceTile(
            title = "Browse",
            line = "Artists and albums",
            icon = Icons.Rounded.Search,
            shape = MaterialShapes.Flower.toShape(),
            container = scheme.tertiaryContainer,
            content = scheme.onTertiaryContainer,
            accent = scheme.tertiary,
            onAccent = scheme.onTertiary,
            onClick = onBrowse,
            modifier = tileModifier,
        )
    }
    val friends: @Composable (Modifier) -> Unit = { tileModifier ->
        PlaceTile(
            title = "Friends",
            line = "What they play",
            icon = Icons.Rounded.Group,
            shape = MaterialShapes.SoftBurst.toShape(),
            container = scheme.secondaryContainer,
            content = scheme.onSecondaryContainer,
            accent = scheme.secondary,
            onAccent = scheme.onSecondary,
            onClick = onFriends,
            modifier = tileModifier,
        )
    }
    if (sideBySide) {
        Row(
            modifier.padding(horizontal = Redesign.Gutter).fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(TileGap),
        ) {
            browse(Modifier.weight(1.25f).fillMaxHeight())
            friends(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(
            modifier.padding(horizontal = Redesign.Gutter).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(TileGap),
        ) {
            browse(Modifier.fillMaxWidth())
            friends(Modifier.fillMaxWidth())
        }
    }
}

/** A way out of the page: its icon on a big shape in the corner, the words under it. */
@Composable
private fun PlaceTile(
    title: String,
    line: String,
    icon: ImageVector,
    shape: Shape,
    container: Color,
    content: Color,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .springyPress(interaction)
            .heightIn(min = 128.dp)
            .clip(CardShape)
            .background(container)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.matchParentSize()) {
            HangingShape(shape, accent, 132.dp, x = 30.dp, y = (-62).dp)
            Icon(
                icon,
                contentDescription = null,
                tint = onAccent,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 28.dp).size(26.dp),
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 12.dp, top = 74.dp, bottom = 14.dp)) {
            Text(title, style = flexStyle(TileTitleBase, WideSpec), color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = RedesignType.RowSubtitle, color = content.copy(alpha = 0.86f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ─── Playlists ───────────────────────────────────────────────────────────────────────────────

/** Playlists the import left out: how many, and on a tap which ones and the honest reason. The rest is unaffected. */
@Composable
private fun SkippedPlaylists(skipped: List<SkippedPlaylist>, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val turn by animateFloatAsState(targetValue = if (open) 180f else 0f, animationSpec = tween(200), label = "skippedArrow")
    Column(modifier.padding(horizontal = Redesign.Gutter).fillMaxWidth()) {
        RedesignGroupedRow(
            title = pluralStringResource(R.plurals.spotify_playlists_count, skipped.size, skipped.size) + " not imported",
            subtitle = "Which, and why",
            shape = groupedRowShape(0, if (open) 2 else 1),
            leading = { RowBadge(Icons.Rounded.PlaylistRemove, BadgeShape.Cookie6, badgeTones()[3]) },
            trailing = {
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn },
                )
            },
            onClick = onToggle,
            minHeight = 68.dp,
            modifier = Modifier.semantics {
                if (open) collapse { onToggle(); true } else expand { onToggle(); true }
            },
        )
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(200)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(150)),
        ) {
            SkippedReasons(skipped, Modifier.padding(top = Redesign.GroupGap))
        }
    }
}

@Composable
private fun SkippedReasons(skipped: List<SkippedPlaylist>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (notOwned, others) = remember(skipped) { skipped.partition { it.reason == SkipReason.NOT_OWNED } }
    Column(
        modifier
            .fillMaxWidth()
            .clip(groupedRowShape(1, 2))
            .background(scheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        others.forEach { item ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                SkippedName(item.name)
                Text(item.explanation, style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant)
            }
        }
        if (notOwned.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = (if (notOwned.size == 1) "1 belongs to someone else. " else "${notOwned.size} belong to other people. ") +
                        "Spotify only lets PixlAudio read playlists you own or collaborate on.",
                    style = RedesignType.RowSubtitle,
                    color = scheme.onSurfaceVariant,
                )
                notOwned.forEach { SkippedName(it.name) }
            }
        }
    }
}

@Composable
private fun SkippedName(name: String) {
    Text(name, style = RedesignType.Label, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PlaylistRow(playlist: SpotifyPlaylistEntity, shape: Shape, modifier: Modifier = Modifier) {
    RedesignGroupedRow(
        title = playlist.name,
        subtitle = songCount(playlist.songCount),
        shape = shape,
        leading = {
            RedesignCover(
                url = playlist.coverUrl,
                size = 52.dp,
                fallback = if (playlist.id == SpotifyPlaylistEntity.LIKED_SONGS_ID) Icons.Rounded.Favorite else Icons.Rounded.MusicNote,
            )
        },
        modifier = modifier.padding(horizontal = Redesign.Gutter),
        minHeight = 68.dp,
    )
}

// ─── Developer mode ──────────────────────────────────────────────────────────────────────────

/**
 * Testing tools. The playback tests need imported songs, so they are only there while signed in. Signing in to YouTube is what
 * gets past the "confirm you're not a bot" wall it puts up for requests without an account.
 */
@Composable
private fun DeveloperRows(uiState: SpotifyDashboardUiState, actions: SpotifyDashboardActions, modifier: Modifier = Modifier) {
    val tones = badgeTones()
    val spinner: @Composable () -> Unit = { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
    val rows = buildList<@Composable (Shape) -> Unit> {
        if (uiState.isLoggedIn) {
            add { shape ->
                RedesignGroupedRow(
                    title = "Test playback",
                    subtitle = "Tries one song end to end and shows which step fails.",
                    shape = shape,
                    leading = { RowBadge(Icons.Rounded.BugReport, BadgeShape.Cookie9, tones[0]) },
                    trailing = if (uiState.isDiagnosing) spinner else null,
                    onClick = actions.onTestPlayback,
                    enabled = !uiState.isDiagnosing,
                    minHeight = 68.dp,
                )
            }
            add { shape ->
                RedesignGroupedRow(
                    title = "Deep probe",
                    subtitle = "Sends YouTube every kind of request. Takes a while.",
                    shape = shape,
                    leading = { RowBadge(Icons.Rounded.Science, BadgeShape.Flower, tones[1]) },
                    trailing = if (uiState.isDeepProbing) spinner else null,
                    onClick = actions.onDeepProbe,
                    enabled = !uiState.isDeepProbing,
                    minHeight = 68.dp,
                )
            }
        }
        add { shape ->
            RedesignGroupedRow(
                title = if (uiState.isYouTubeSignedIn) "YouTube connected" else "Connect YouTube",
                subtitle = if (uiState.isYouTubeSignedIn) {
                    "Songs are requested as your account, which gets past YouTube's \"not a bot\" checks."
                } else {
                    "Sign in on Google's own page so songs play reliably. The app never sees your password."
                },
                shape = shape,
                leading = { RowBadge(Icons.Rounded.PlayCircle, BadgeShape.Sunny, tones[2]) },
                onClick = if (uiState.isYouTubeSignedIn) null else actions.onConnectYouTube,
                minHeight = 68.dp,
            )
        }
        if (uiState.isYouTubeSignedIn) {
            add { shape ->
                RedesignGroupedRow(
                    title = "Disconnect YouTube",
                    shape = shape,
                    leading = { RowBadge(Icons.Rounded.LinkOff, BadgeShape.Circle, tones[3]) },
                    onClick = actions.onDisconnectYouTube,
                )
            }
        }
    }
    Column(modifier.padding(horizontal = Redesign.Gutter)) {
        RedesignSectionLabel("Developer")
        Column(verticalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
            rows.forEachIndexed { index, row -> row(groupedRowShape(index, rows.size)) }
        }
    }
}

@Composable
private fun RowBadge(icon: ImageVector, shape: BadgeShape, tone: BadgeTone) {
    ShapeBadge(rememberVectorPainter(icon), shape, tone.container, tone.content)
}

/** What a developer tool found: a calm card under the rows. */
@Composable
private fun ResultCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(scheme.surfaceContainerHigh)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = RedesignType.SectionTitle, color = scheme.onSurface, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Composable
private fun RunningLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(text, style = BodyText, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Muestra en qué punto se rompe la cadena Spotify → YouTube. Sin esto, cualquier fallo se
 * ve igual desde fuera: la canción no suena y no hay forma de saber por qué.
 */
@Composable
private fun PlaybackTestCard(
    isRunning: Boolean,
    report: PlaybackDiagnosticsReport?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    ResultCard("Playback test", modifier) {
        if (isRunning) {
            RunningLine("Trying one song end to end")
            return@ResultCard
        }
        if (report == null) {
            Text("The test could not run.", style = BodyText, color = scheme.onSurface)
            return@ResultCard
        }

        report.steps.forEach { step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    imageVector = if (step.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                    contentDescription = if (step.ok) "Passed" else "Failed",
                    tint = if (step.ok) scheme.primary else scheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(step.title, style = RedesignType.Label, color = scheme.onSurface)
                    Text(step.detail, style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant)
                }
            }
        }
        Text(
            text = if (report.succeeded) "Everything works. This song is playable." else "It breaks at the first failed step above.",
            style = RedesignType.RowTitle,
            color = scheme.onSurface,
        )
        StreamStartTimingsSection(report.streamStarts)
        RedesignActionButton(label = stringResource(R.string.common_close), onClick = onDismiss, tone = ActionTone.Tonal)
    }
}

/**
 * Streaming speed (R12): the last streamed-song starts, newest first, so a slow start can be
 * read on the phone without logcat. Plain text on purpose: these lines are meant to be copied into a bug report.
 */
@Composable
private fun StreamStartTimingsSection(lines: List<String>) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.stream_start_timings_title), style = RedesignType.Label, color = scheme.onSurface)
        Text(
            text = stringResource(
                if (lines.isEmpty()) R.string.stream_start_timings_empty else R.string.stream_start_timings_explainer
            ),
            style = RedesignType.RowSubtitle,
            color = scheme.onSurfaceVariant,
        )
        // Selectable, so the lines can be long-pressed and copied on the phone itself.
        if (lines.isNotEmpty()) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lines.forEach { line -> Text(line, style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant) }
                }
            }
        }
    }
}

/**
 * Volcado de depuración: el resultado crudo de disparar todas las variantes de petición
 * contra googlevideo. Texto monoespaciado, con scroll y un botón para copiarlo entero.
 * Es temporal, para cazar el 403.
 */
@Composable
private fun DeepProbeCard(isRunning: Boolean, report: String?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    ResultCard("Deep probe", modifier) {
        if (isRunning) {
            RunningLine("Sending YouTube every kind of request. This takes a bit.")
            return@ResultCard
        }
        val text = report ?: "No output."
        SelectionContainer {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    Text(text, style = RawText, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
            RedesignActionButton(
                label = stringResource(R.string.common_copy),
                onClick = { clipboard.setText(AnnotatedString(text)) },
                position = GroupPosition.First,
                modifier = Modifier.weight(1.3f),
            )
            RedesignActionButton(
                label = stringResource(R.string.common_close),
                onClick = onDismiss,
                tone = ActionTone.Tonal,
                position = GroupPosition.Last,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * El último fallo real del reproductor, con la causa encadenada.
 *
 * El aviso que sale al reproducir dice solo "Source error", que es la categoría de
 * ExoPlayer y no la causa. Aquí se ve la excepción concreta y la dirección que intentó
 * abrir, que es lo que distingue un rechazo del servidor de un formato irreconocible o de
 * una dirección que se quedó sin traducir.
 */
@Composable
private fun PlaybackErrorCard(error: PlaybackErrorInfo, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    ResultCard("Last playback error", modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(error.trackTitle, style = RedesignType.RowTitle, color = scheme.onSurface)
            Text(error.errorCodeName, style = RawText, color = scheme.error)
        }
        error.failingUri?.let {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Tried to open", style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant)
                Text(it, style = RawText, color = scheme.onSurface)
            }
        }
        Text(error.causeChain, style = RawText, color = scheme.onSurface)
        RedesignActionButton(label = "Clear", onClick = onDismiss, tone = ActionTone.Tonal)
    }
}

/**
 * Diálogo del flujo de dispositivo: enseña el código y abre google.com/device. Mientras
 * está abierto, el ViewModel sondea en segundo plano; se cierra solo al terminar.
 */
@Composable
private fun YouTubeSignInDialog(
    prompt: YouTubeSignInPrompt,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    AdaptiveAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(prompt.verificationUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Open Google")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
        title = { Text("Connect YouTube") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "1. Tap \"Open Google\" below (or go to ${prompt.verificationUrl}).\n" +
                        "2. Sign in and enter this code:",
                    style = BodyText,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = prompt.userCode,
                    style = CodeText,
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(scheme.surfaceContainerHighest)
                        .padding(vertical = 14.dp)
                )
                FilledTonalButton(onClick = { clipboard.setText(AnnotatedString(prompt.userCode)) }) {
                    Text("Copy code")
                }
                Text(
                    text = "This window closes itself once you finish signing in.",
                    style = RedesignType.RowSubtitle,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    )
}

// ─── Words and measurements ──────────────────────────────────────────────────────────────────

/** 1204 as "1,204", the way the phone's language writes it. */
private fun grouped(value: Int): String = NumberFormat.getIntegerInstance().format(value)

/** "1,204 songs": the app's plural, with its number grouped. */
@Composable
private fun songCount(count: Int): String =
    pluralStringResource(R.plurals.mix_song_count, count, count).replace(count.toString(), grouped(count))

private val CardShape = RoundedCornerShape(28.dp)
private val BlockGap = 20.dp
private val SectionGap = 24.dp
private val GroupTopGap = 12.dp
private val TileGap = 10.dp

/** Page width divided by the font scale from which two buttons (or tiles) fit next to each other. */
private val SideBySideWidth = 340.dp

private val WideSpec = FlexSpec(weight = 750f, width = 110f)
private val NameBase = TextStyle(fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = (-0.4).sp)
private val ConnectBase = TextStyle(fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp)
private val TileTitleBase = TextStyle(fontSize = 19.sp, lineHeight = 22.sp, letterSpacing = (-0.2).sp)
private val AlertTitle = TextStyle(
    fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp
)
private val InitialText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp)
private val BodyText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
private val RawText = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp)
private val CodeText = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp)
