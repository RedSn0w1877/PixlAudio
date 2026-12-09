package com.theveloper.pixelplay.presentation.social

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.social.FriendFeedState
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LiveGreen = Color(0xFF1DB954)

/**
 * Friends: this week's listening minutes, what friends play right now (Spotify's own friend
 * feed and PixlAudio friends), and the listener's sharing switches. Nothing here mentions how
 * any of it works; only things the listener can act on are shown.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onVisible()
                Lifecycle.Event.ON_PAUSE -> viewModel.onHidden()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.onVisible()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onHidden()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    fun openRow(row: FriendRow) {
        scope.launch {
            val song = viewModel.librarySongFor(row)
            if (song != null) onPlaySong(song)
            else onSearch(listOfNotNull(row.title, row.artist).joinToString(" "))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Friends") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAddFriend = true }) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = "Add friend")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!state.signedIn && state.loaded) {
                item {
                    CalmCard(
                        title = "Connect Spotify",
                        body = "Sign in to Spotify from the Spotify page to see friends and compare your week.",
                    )
                }
                return@LazyColumn
            }

            item(key = "week") {
                WeekCard(
                    entries = state.leaderboard,
                    hasFriends = state.hasPixlFriends,
                    onInvite = { viewModel.invite(context) }
                )
            }

            item(key = "now-header") { SectionTitle("Listening now") }

            when (state.feed) {
                FriendFeedState.NOT_CONNECTED -> item(key = "feed-connect") {
                    CalmCard(
                        title = "See your friends' Spotify activity",
                        body = "What your Spotify friends are playing, right here.",
                        action = "Connect",
                        onAction = onConnectFeed
                    )
                }
                FriendFeedState.EXPIRED -> item(key = "feed-expired") {
                    CalmCard(
                        title = "Sign in to Spotify again",
                        body = "To keep seeing what your friends play.",
                        action = "Sign in",
                        onAction = onConnectFeed
                    )
                }
                FriendFeedState.CONNECTED -> Unit
            }

            if (state.friends.isEmpty() && state.feed == FriendFeedState.CONNECTED) {
                item(key = "quiet") {
                    Text(
                        "Quiet right now. Friends show up here as they listen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            items(state.friends, key = { "f-" + it.key }) { row ->
                FriendListeningRow(
                    row = row,
                    nowMs = now,
                    onOpen = { openRow(row) },
                    onOpenInSpotify = {
                        val uri = row.trackId?.let { "https://open.spotify.com/track/$it" }
                        if (uri != null) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                    },
                    onRemove = if (row.onPixlAudio) ({ viewModel.removeFriend(row) }) else null,
                    modifier = Modifier.animateItem()
                )
            }

            item(key = "you-header") { SectionTitle("You") }
            item(key = "you") {
                YouCard(
                    state = state,
                    onSpotifySharing = viewModel::setSpotifySharing,
                    onMobileData = viewModel::setMirrorOnMobileData,
                    onShareStatus = viewModel::setShareStatus,
                    onReconnect = viewModel::reconnectSpotify,
                    onInvite = { viewModel.invite(context) },
                    onAddFriend = { showAddFriend = true },
                    onDisconnectFeed = if (state.feed != FriendFeedState.NOT_CONNECTED) viewModel::disconnectFeed else null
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

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun CalmCard(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null) {
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = onAction) { Text(action) }
            }
        }
    }
}

// ─── This week ────────────────────────────────────────────────────────────────────────────

@Composable
private fun WeekCard(entries: List<LeaderboardEntry>, hasFriends: Boolean, onInvite: () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("This week", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("Resets Monday", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            if (entries.isEmpty()) {
                Text(
                    "Your minutes show here as you listen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val top = entries.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
            entries.forEachIndexed { index, entry ->
                LeaderRow(rank = index + 1, entry = entry, fraction = entry.minutes.toFloat() / top)
                if (index < entries.lastIndex) Spacer(Modifier.height(10.dp))
            }
            if (!hasFriends) {
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onInvite) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Invite friends to compare")
                }
            }
        }
    }
}

@Composable
private fun LeaderRow(rank: Int, entry: LeaderboardEntry, fraction: Float) {
    val animated by animateFloatAsState(targetValue = fraction.coerceIn(0.02f, 1f), animationSpec = tween(700), label = "bar")
    val accent = if (entry.isMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$rank",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (rank == 1) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp)
        )
        Avatar(name = entry.name, imageUrl = entry.imageUrl, size = 32)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (entry.isMe) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(FriendsFormat.minutes(entry.minutes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(Modifier.fillMaxWidth(animated).height(6.dp).clip(CircleShape).background(accent))
            }
        }
    }
}

// ─── Listening now ────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FriendListeningRow(
    row: FriendRow,
    nowMs: Long,
    onOpen: () -> Unit,
    onOpenInSpotify: () -> Unit,
    onRemove: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Avatar(name = row.name, imageUrl = row.imageUrl, size = 44)
                if (row.isLive) LiveDot(Modifier.align(Alignment.BottomEnd))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(row.title, row.artist?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            if (row.artUrl != null) {
                AsyncImage(
                    model = row.artUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (row.isLive) "now" else FriendsFormat.ago(nowMs, row.activeAtMs),
                style = MaterialTheme.typography.labelMedium,
                color = if (row.isLive) LiveGreen else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (row.trackId != null) {
                DropdownMenuItem(text = { Text("Open in Spotify") }, onClick = { menu = false; onOpenInSpotify() })
            }
            if (onRemove != null) {
                DropdownMenuItem(text = { Text("Remove friend") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun LiveDot(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "liveAlpha"
    )
    Box(
        modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(2.dp)
            .clip(CircleShape)
            .background(LiveGreen.copy(alpha = alpha))
    )
}

@Composable
private fun Avatar(name: String, imageUrl: String?, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            FriendsFormat.initial(name),
            style = if (size >= 40) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ─── You ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun YouCard(
    state: FriendsUiState,
    onSpotifySharing: (Boolean) -> Unit,
    onMobileData: (Boolean) -> Unit,
    onShareStatus: (Boolean) -> Unit,
    onReconnect: () -> Unit,
    onInvite: () -> Unit,
    onAddFriend: () -> Unit,
    onDisconnectFeed: (() -> Unit)?,
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).animateContentSize()) {
            val sharingOn = state.sharing != SpotifySharing.OFF && state.sharing != SpotifySharing.UNAVAILABLE
            SwitchRow(
                title = "Show what I play on Spotify",
                body = "Friends see it on Spotify and it counts in your Spotify stats. You still hear PixlAudio.",
                checked = sharingOn,
                busy = state.sharing == SpotifySharing.GETTING_READY,
                onChange = onSpotifySharing
            )
            AnimatedVisibility(visible = state.sharing != SpotifySharing.OFF, enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    when (state.sharing) {
                        SpotifySharing.SHARING -> StatusLine("Shared to Spotify", good = true)
                        SpotifySharing.ON -> StatusLine("On. Shares as soon as you play something.")
                        SpotifySharing.GETTING_READY -> StatusLine("Getting ready…")
                        SpotifySharing.UNAVAILABLE -> StatusLine("Not available on this phone right now.")
                        SpotifySharing.NEEDS_RECONNECT -> Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusLine("Spotify needs one more sign-in.", modifier = Modifier.weight(1f))
                            TextButton(onClick = onReconnect) { Text("Reconnect") }
                        }
                        SpotifySharing.OFF -> Unit
                    }
                }
            }
            if (sharingOn) {
                SwitchRow(
                    title = "Also on mobile data",
                    body = "Uses about twice the data while you listen.",
                    checked = state.mirrorOnMobileData,
                    onChange = onMobileData
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
            SwitchRow(
                title = "Share with PixlAudio friends",
                body = "Your current song and minutes this week, for friends you invite.",
                checked = state.shareStatus,
                onChange = onShareStatus
            )
            if (state.shareStatus && state.statusNeedsReconnect) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusLine("Spotify needs one more sign-in.", modifier = Modifier.weight(1f))
                    TextButton(onClick = onReconnect) { Text("Reconnect") }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onInvite) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Invite")
                }
                OutlinedButton(onClick = onAddFriend) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add friend")
                }
            }
            if (onDisconnectFeed != null) {
                TextButton(onClick = onDisconnectFeed, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Stop showing Spotify friends")
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit, busy: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun StatusLine(text: String, good: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (good) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = LiveGreen, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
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
