package com.theveloper.pixelplay.presentation.social

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.social.FriendFeedState
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.HomeSectionHeader
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.RedesignHeaderButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignSectionLabel
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge
import com.theveloper.pixelplay.presentation.components.redesign.TwoToneTitle
import com.theveloper.pixelplay.presentation.components.redesign.badgeTones
import com.theveloper.pixelplay.presentation.components.redesign.groupedRowShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Friends, all of it ("See all" from Home): the whole week's race, everyone's last song as a grid of the Home cards, and the
 * listener's own sharing as grouped rows. Same language as Home (FriendsHome.kt). Nothing here says how any of it works; only
 * things the listener can act on are shown.
 */
@Composable
fun FriendsScreen(
    onBackClick: () -> Unit,
    onConnectFeed: () -> Unit,
    onSearch: (String) -> Unit,
    onPlaySong: (Song) -> Unit,
    viewModel: FriendsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.messages.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAddFriend by remember { mutableStateOf(false) }
    val now = rememberFriendsClock()

    FriendsPolling(viewModel, markOpened = true)
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
            contentPadding = PaddingValues(bottom = 160.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "header") {
                FriendsHeader(
                    live = state.friends.any { it.isLive },
                    onBack = onBackClick,
                    onAddFriend = { showAddFriend = true },
                )
            }

            if (!state.signedIn && state.loaded) {
                item(key = "signed-out") {
                    Text(
                        "Sign in to Spotify on the Spotify page to see friends and race your week.",
                        style = RedesignType.Label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Redesign.Gutter),
                    )
                }
                return@LazyColumn
            }

            item(key = "week") {
                WeekRaceCard(
                    entries = state.leaderboard,
                    hasFriends = state.hasPixlFriends,
                    maxRows = null,
                    onInvite = { viewModel.invite(context) },
                    onSeeAll = null,
                    modifier = Modifier.padding(horizontal = Redesign.Gutter),
                )
            }

            item(key = "now") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeSectionHeader(wide = "Listening ", accent = "now")
                    when (state.feed) {
                        FriendFeedState.NOT_CONNECTED -> ConnectFeedPill(
                            title = "See friends' Spotify",
                            line = "What your Spotify friends play, right here",
                            onClick = onConnectFeed,
                        )
                        FriendFeedState.EXPIRED -> ConnectFeedPill(
                            title = "Sign in to Spotify again",
                            line = "To keep seeing what friends play",
                            onClick = onConnectFeed,
                        )
                        FriendFeedState.CONNECTED -> if (state.friends.isEmpty()) {
                            Text(
                                "All quiet. Friends show up here as they listen.",
                                style = RedesignType.Label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Redesign.Gutter),
                            )
                        }
                    }
                    FriendsGrid(
                        friends = state.friends,
                        nowMs = now,
                        onOpen = { row -> openFriendRow(scope, viewModel, row, onPlaySong, onSearch) },
                        onOpenInSpotify = { row -> openInSpotify(context, row) },
                        onRemove = { row -> if (row.onPixlAudio) ({ viewModel.removeFriend(row) }) else null },
                    )
                }
            }

            item(key = "sharing") {
                SharingSettings(
                    state = state,
                    onSpotifySharing = viewModel::setSpotifySharing,
                    onMobileData = viewModel::setMirrorOnMobileData,
                    onShareStatus = viewModel::setShareStatus,
                    onReconnect = viewModel::reconnectSpotify,
                )
            }

            item(key = "people") {
                PeopleSettings(
                    onInvite = { viewModel.invite(context) },
                    onAddFriend = { showAddFriend = true },
                    onDisconnectFeed = if (state.feed != FriendFeedState.NOT_CONNECTED) viewModel::disconnectFeed else null,
                )
            }
        }
    }

    if (showAddFriend) {
        AddFriendDialog(
            onDismiss = { showAddFriend = false },
            onAdd = { link -> showAddFriend = false; viewModel.addFriend(link) }
        )
    }
}

// ─── Shared with Home ────────────────────────────────────────────────────────────────────────

/** Polls while the screen it sits in is resumed. [markOpened]: the full Friends screen (turns status sharing on once). */
@Composable
fun FriendsPolling(viewModel: FriendsViewModel, markOpened: Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onVisible(markOpened)
                Lifecycle.Event.ON_PAUSE -> viewModel.onHidden()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.onVisible(markOpened)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }
}

/** "Now", refreshed every 30 s so "5 min ago" keeps counting. */
@Composable
fun rememberFriendsClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** Tap on a friend: the song plays at once when it is in the library, else Browse searches for it. */
fun openFriendRow(scope: CoroutineScope, viewModel: FriendsViewModel, row: FriendRow, onPlaySong: (Song) -> Unit, onSearch: (String) -> Unit) {
    scope.launch {
        val song = viewModel.librarySongFor(row)
        if (song != null) onPlaySong(song)
        else onSearch(listOfNotNull(row.title, row.artist).joinToString(" "))
    }
}

fun openInSpotify(context: Context, row: FriendRow) {
    val id = row.trackId ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/track/$id"))) }
}

// ─── Pieces ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun FriendsHeader(live: Boolean, onBack: () -> Unit, onAddFriend: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = Redesign.Gutter, end = Redesign.Gutter, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RedesignHeaderButton(
                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack),
                contentDescription = "Back",
                onClick = onBack,
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            RedesignHeaderButton(
                icon = rememberVectorPainter(Icons.Rounded.PersonAdd),
                contentDescription = "Add friend",
                onClick = onAddFriend,
            )
        }
        TwoToneTitle(
            wide = "Friends ",
            accent = if (live) "on air" else "this week",
            fontSize = 38f,
            lineHeight = 40f,
            letterSpacing = -1f,
            weight = 750f,
        )
    }
}

/** Connect / sign in again: Home's Endless pill, in tertiary. */
@Composable
private fun ConnectFeedPill(title: String, line: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(scheme.tertiaryContainer)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)).background(scheme.onTertiaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GroupAdd, contentDescription = null, tint = scheme.tertiaryContainer, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = RedesignType.RowTitle, color = scheme.onTertiaryContainer, maxLines = 1)
            Text(line, style = RedesignType.RowSubtitle, color = scheme.onTertiaryContainer, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onTertiaryContainer)
    }
}

/** Everyone's last song, two cards to a row. */
@Composable
private fun FriendsGrid(
    friends: List<FriendRow>,
    nowMs: Long,
    onOpen: (FriendRow) -> Unit,
    onOpenInSpotify: (FriendRow) -> Unit,
    onRemove: (FriendRow) -> (() -> Unit)?,
) {
    if (friends.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = Redesign.Gutter), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        for (start in friends.indices step 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (i in start until minOf(start + 2, friends.size)) {
                    val row = friends[i]
                    Box(Modifier.weight(1f)) {
                        androidx.compose.foundation.layout.BoxWithConstraints {
                            FriendNowCard(
                                row = row,
                                nowMs = nowMs,
                                onOpen = { onOpen(row) },
                                onOpenInSpotify = { onOpenInSpotify(row) },
                                onRemove = onRemove(row),
                                width = maxWidth,
                            )
                        }
                    }
                }
                if (start + 1 >= friends.size) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SharingSettings(
    state: FriendsUiState,
    onSpotifySharing: (Boolean) -> Unit,
    onMobileData: (Boolean) -> Unit,
    onShareStatus: (Boolean) -> Unit,
    onReconnect: () -> Unit,
) {
    val tones = badgeTones()
    val sharingOn = state.sharing != SpotifySharing.OFF && state.sharing != SpotifySharing.UNAVAILABLE
    val needsReconnect = state.sharing == SpotifySharing.NEEDS_RECONNECT || (state.shareStatus && state.statusNeedsReconnect)
    val rows = buildList<@Composable (androidx.compose.ui.graphics.Shape) -> Unit> {
        add { shape ->
            RedesignGroupedRow(
                title = "Show what I play on Spotify",
                subtitle = when (state.sharing) {
                    SpotifySharing.SHARING -> "Shared to Spotify. You still hear PixlAudio."
                    SpotifySharing.ON -> "On. Shares as soon as you play something."
                    SpotifySharing.GETTING_READY -> "Getting ready…"
                    SpotifySharing.UNAVAILABLE -> "Not available on this phone right now."
                    SpotifySharing.NEEDS_RECONNECT -> "Spotify needs one more sign-in."
                    SpotifySharing.OFF -> "Friends see it on Spotify, and it counts in your Spotify stats."
                },
                shape = shape,
                leading = { Badge(Icons.Rounded.GraphicEq, BadgeShape.Cookie9, tones[0]) },
                trailing = {
                    if (state.sharing == SpotifySharing.GETTING_READY) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else Switch(
                        checked = sharingOn,
                        onCheckedChange = onSpotifySharing,
                        enabled = state.sharing != SpotifySharing.UNAVAILABLE,
                    )
                },
                minHeight = 72.dp,
            )
        }
        if (sharingOn) add { shape ->
            RedesignGroupedRow(
                title = "Also on mobile data",
                subtitle = "Uses about twice the data while you listen.",
                shape = shape,
                leading = { Badge(Icons.Rounded.SignalCellularAlt, BadgeShape.Sunny, tones[3]) },
                trailing = { Switch(checked = state.mirrorOnMobileData, onCheckedChange = onMobileData) },
                minHeight = 72.dp,
            )
        }
        add { shape ->
            RedesignGroupedRow(
                title = "Share with PixlAudio friends",
                subtitle = "Your song and this week's minutes, for friends you invite.",
                shape = shape,
                leading = { Badge(Icons.Rounded.Group, BadgeShape.Flower, tones[1]) },
                trailing = { Switch(checked = state.shareStatus, onCheckedChange = onShareStatus) },
                minHeight = 72.dp,
            )
        }
        if (needsReconnect) add { shape ->
            RedesignGroupedRow(
                title = "Reconnect Spotify",
                subtitle = "One more sign-in and sharing carries on.",
                shape = shape,
                leading = { Badge(Icons.Rounded.Sync, BadgeShape.Clover4, tones[2]) },
                onClick = onReconnect,
            )
        }
    }
    Column(Modifier.padding(horizontal = Redesign.Gutter)) {
        RedesignSectionLabel("Your sharing")
        Column(verticalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
            rows.forEachIndexed { i, row -> row(groupedRowShape(i, rows.size)) }
        }
    }
}

@Composable
private fun PeopleSettings(onInvite: () -> Unit, onAddFriend: () -> Unit, onDisconnectFeed: (() -> Unit)?) {
    val tones = badgeTones()
    val count = if (onDisconnectFeed != null) 3 else 2
    Column(Modifier.padding(horizontal = Redesign.Gutter)) {
        RedesignSectionLabel("Friends")
        Column(verticalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
            RedesignGroupedRow(
                title = "Invite a friend",
                subtitle = "Send your link. Once they add it, you race each week.",
                shape = groupedRowShape(0, count),
                leading = { Badge(Icons.Rounded.Share, BadgeShape.SoftBurst, tones[0]) },
                onClick = onInvite,
            )
            RedesignGroupedRow(
                title = "Add a friend",
                subtitle = "Paste the link a friend sent you.",
                shape = groupedRowShape(1, count),
                leading = { Badge(Icons.Rounded.PersonAdd, BadgeShape.Cookie6, tones[2]) },
                onClick = onAddFriend,
            )
            if (onDisconnectFeed != null) {
                RedesignGroupedRow(
                    title = "Stop showing Spotify friends",
                    shape = groupedRowShape(2, count),
                    leading = { Badge(Icons.Rounded.LinkOff, BadgeShape.Circle, tones[3]) },
                    onClick = onDisconnectFeed,
                )
            }
        }
    }
}

@Composable
private fun Badge(icon: ImageVector, shape: BadgeShape, tone: com.theveloper.pixelplay.presentation.components.redesign.BadgeTone) {
    ShapeBadge(rememberVectorPainter(icon), shape, tone.container, tone.content)
}

@Composable
private fun AddFriendDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a friend") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste the invite link your friend shared from PixlAudio.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value = link, onValueChange = { link = it }, singleLine = true, placeholder = { Text("open.spotify.com/playlist/…") })
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(link) }, enabled = link.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
