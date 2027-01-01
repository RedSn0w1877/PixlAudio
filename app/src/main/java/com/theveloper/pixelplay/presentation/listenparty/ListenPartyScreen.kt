package com.theveloper.pixelplay.presentation.listenparty

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.listenparty.ListenPartyUiState
import com.theveloper.pixelplay.data.listenparty.NearbyParty
import com.theveloper.pixelplay.data.listenparty.PartyMode
import com.theveloper.pixelplay.data.listenparty.PartyNotice
import com.theveloper.pixelplay.data.listenparty.PartySongUi
import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.JoinRequest
import com.theveloper.pixelplay.listenparty.PartyHost
import com.theveloper.pixelplay.listenparty.PartyMember
import com.theveloper.pixelplay.listenparty.PartyRules
import com.theveloper.pixelplay.listenparty.SyncDetails
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.player.newlook.playIcon
import com.theveloper.pixelplay.presentation.components.roomUnderMiniPlayer
import com.theveloper.pixelplay.presentation.songtap.QrScanner
import com.theveloper.pixelplay.presentation.songtap.rememberQrImage
import com.theveloper.pixelplay.presentation.viewmodel.ListenPartyViewModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the screen can ask for; the preview and the render tests pass nothing. */
class ListenPartyActions(
    val start: () -> Unit = {},
    val end: () -> Unit = {},
    val letIn: (Int) -> Unit = {},
    val notNow: (Int) -> Unit = {},
    val remove: (PartyMember) -> Unit = {},
    val join: (NearbyParty) -> Unit = {},
    val scanned: (String) -> Boolean = { true },
    val leave: () -> Unit = {},
    val hold: (Boolean) -> Unit = {},
    val nudge: (Int) -> Unit = {},
    val saveNudge: () -> Unit = {},
    val clearNotice: () -> Unit = {},
    val syncDetails: () -> SyncDetails? = { null },
)

/**
 * Listen Party's screen: start a party or join one; while hosting, what plays, who is in, who is asking and the code to scan; as a
 * guest, the host's song, whether this phone is in time, and the timing slider. Leaving the screen leaves the party on: the pill
 * over the app and the notification bring it back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenPartyScreen(navController: NavController, viewModel: ListenPartyViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Parties are looked for only while this screen is in front and this phone is in none.
    LifecycleResumeEffect(viewModel, ui.mode) {
        viewModel.look(ui.mode == PartyMode.IDLE)
        onPauseOrDispose { viewModel.look(false) }
    }
    // Someone at the door is told by a notification when another screen is up: asked for when a party starts, never before.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askForNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val actions = remember(viewModel) {
        ListenPartyActions(
            start = { viewModel.start(); askForNotifications() },
            end = viewModel::end,
            letIn = viewModel::letIn,
            notNow = viewModel::notNow,
            remove = viewModel::remove,
            join = viewModel::join,
            scanned = viewModel::joinScanned,
            leave = viewModel::leave,
            hold = viewModel::setHeld,
            nudge = viewModel::nudge,
            saveNudge = viewModel::saveNudge,
            clearNotice = viewModel::clearNotice,
            syncDetails = viewModel::syncDetails,
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.listenparty_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        ListenPartyContent(ui, actions, Modifier.padding(padding))
    }
}

/** Everything under the bar. */
@Composable
fun ListenPartyContent(ui: ListenPartyUiState, actions: ListenPartyActions, modifier: Modifier = Modifier) {
    // One scrolling column per mode, so that a new one starts at its top.
    AnimatedContent(targetState = ui.mode, label = "listen party", modifier = modifier.fillMaxSize()) { mode ->
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (mode) {
                PartyMode.IDLE -> Idle(ui, actions)
                PartyMode.HOSTING -> Hosting(ui, actions)
                PartyMode.GUEST -> Guest(ui, actions)
            }
            Spacer(Modifier.height(roomUnderMiniPlayer()))
        }
    }
}

// Nothing open

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Idle(ui: ListenPartyUiState, actions: ListenPartyActions) {
    val scheme = MaterialTheme.colorScheme
    ui.notice?.let { notice ->
        PartyCard(scheme.tertiaryContainer, 24) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(noticeText(notice), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = actions.clearNotice) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close)) }
            }
        }
    }
    PartyCard(scheme.surfaceContainerHigh, 28) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Badge(Icons.Rounded.SpeakerGroup, 56)
            Text(stringResource(R.string.listenparty_headline), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.listenparty_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(20.dp), tint = scheme.primary)
                Text(stringResource(R.string.listenparty_same_wifi), style = MaterialTheme.typography.labelLarge)
            }
            Button(onClick = actions.start, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.listenparty_start)) }
        }
    }
    SectionTitle(stringResource(R.string.listenparty_nearby))
    if (ui.nearby.isEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LoadingIndicator(Modifier.size(32.dp))
            Text(stringResource(R.string.listenparty_looking), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    } else {
        for (open in ui.nearby) {
            PartyCard(scheme.surfaceContainerHigh, 24) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Badge(Icons.Rounded.SpeakerGroup, 40)
                    Text(
                        open.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val description = stringResource(R.string.listenparty_join_name, open.name)
                    Button(onClick = { actions.join(open) }, modifier = Modifier.semantics { contentDescription = description }) {
                        Text(stringResource(R.string.listenparty_join))
                    }
                }
            }
        }
    }
    Scanner(actions.scanned)
}

@Composable
private fun Scanner(onScanned: (String) -> Boolean) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (open && granted) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            QrScanner(onText = { text -> wrong = !onScanned(text) })
        }
        Text(
            stringResource(if (wrong) R.string.listenparty_not_a_code else R.string.listenparty_scan_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else if (open) {
        Text(
            stringResource(R.string.listenparty_camera_needed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { camera.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.listenparty_allow_camera))
        }
    }
    FilledTonalButton(onClick = { wrong = false; open = !open }, modifier = Modifier.fillMaxWidth()) {
        Icon(if (open) Icons.Rounded.Close else Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (open) R.string.listenparty_stop_scan else R.string.listenparty_scan))
    }
}

// Hosting

@Composable
private fun Hosting(ui: ListenPartyUiState, actions: ListenPartyActions) {
    val scheme = MaterialTheme.colorScheme
    // At the top: a phone that asks is somebody waiting.
    for (request in ui.requests) Asking(request, actions)
    SongCard(ui.song, stringResource(R.string.listenparty_hosting), stringResource(R.string.listenparty_nothing_playing))
    SectionTitle(stringResource(R.string.listenparty_phones, maxOf(1, ui.members.size), PartyRules.MAX_DEVICES))
    Members(ui.members, isHost = true, onRemove = actions.remove)
    if (ui.members.size < PartyRules.MAX_DEVICES) {
        val invite = ui.invite
        if (invite != null) {
            val image = rememberQrImage(invite)
            // White in every theme: that is what cameras read.
            Surface(color = Color.White, shape = RoundedCornerShape(28.dp)) {
                Box(Modifier.size(224.dp).padding(16.dp)) {
                    if (image != null) {
                        Image(
                            image, contentDescription = stringResource(R.string.listenparty_code_description), filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.listenparty_code_hint),
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = scheme.onSurfaceVariant)
                Text(stringResource(R.string.listenparty_no_address), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
    OutlinedButton(onClick = actions.end, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.listenparty_end)) }
    Text(stringResource(R.string.listenparty_fade_note), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
}

@Composable
private fun Asking(request: JoinRequest, actions: ListenPartyActions) {
    PartyCard(MaterialTheme.colorScheme.primaryContainer, 28) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.listenparty_wants_to_join, request.name), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { actions.letIn(request.conn) }) { Text(stringResource(R.string.listenparty_let_in)) }
                FilledTonalButton(onClick = { actions.notNow(request.conn) }) { Text(stringResource(R.string.listenparty_not_now)) }
            }
        }
    }
}

// Guest

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Guest(ui: ListenPartyUiState, actions: ListenPartyActions) {
    if (ui.stage != GuestStage.IN && ui.stage != GuestStage.RECONNECTING) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LoadingIndicator(Modifier.size(64.dp))
            Text(
                when {
                    ui.stage == GuestStage.WAITING -> stringResource(R.string.listenparty_waiting, ui.hostName)
                    ui.hostName.isEmpty() -> stringResource(R.string.listenparty_connecting)
                    else -> stringResource(R.string.listenparty_connecting_to, ui.hostName)
                },
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            )
        }
    } else {
        SongCard(ui.song, stringResource(R.string.listenparty_host, ui.hostName), stringResource(R.string.listenparty_host_choosing))
        StatusRow(ui, actions)
        Timing(ui.nudgeMs, actions)
        SectionTitle(stringResource(R.string.listenparty_phones, ui.members.size, PartyRules.MAX_DEVICES))
        Members(ui.members, isHost = false, onRemove = {})
        Details(actions.syncDetails)
    }
    OutlinedButton(onClick = actions.leave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.listenparty_leave)) }
}

@Composable
private fun StatusRow(ui: ListenPartyUiState, actions: ListenPartyActions) {
    val scheme = MaterialTheme.colorScheme
    val text = when {
        ui.stage == GuestStage.RECONNECTING -> stringResource(R.string.listenparty_reconnecting, ui.hostName)
        ui.held -> stringResource(R.string.listenparty_held)
        else -> statusText(ui.status)
    }
    val good = ui.status == GuestStatus.IN_SYNC && !ui.held && ui.stage == GuestStage.IN
    PartyCard(if (good) scheme.primaryContainer else scheme.surfaceContainerHigh, 24) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Dot(ui.status, good)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            val play = rememberIconMotion()
            IconButton(onClick = {
                play.play()
                actions.hold(!ui.held)
            }) {
                Icon(
                    movingIcon(playIcon(!ui.held), play),
                    contentDescription = stringResource(if (ui.held) R.string.listenparty_resume_here else R.string.listenparty_pause_here),
                )
            }
        }
    }
}

@Composable
private fun Timing(nudgeMs: Int, actions: ListenPartyActions) {
    val scheme = MaterialTheme.colorScheme
    val title = stringResource(R.string.listenparty_timing_title)
    val value = timingText(nudgeMs)
    PartyCard(scheme.surfaceContainerHigh, 28) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(value, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
            Text(stringResource(R.string.listenparty_timing_hint), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Slider(
                value = nudgeMs.toFloat(),
                onValueChange = { actions.nudge((it / NUDGE_STEP).roundToInt() * NUDGE_STEP) },
                onValueChangeFinished = actions.saveNudge,
                valueRange = -PartyRules.MAX_NUDGE_MS.toFloat()..PartyRules.MAX_NUDGE_MS.toFloat(),
                modifier = Modifier.semantics {
                    contentDescription = title
                    stateDescription = value
                },
            )
            Row {
                Text(stringResource(R.string.listenparty_later), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.listenparty_earlier), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private const val NUDGE_STEP = 5

/** Closed until asked for: how this phone keeps time, twice a second, and a button that copies all of it. */
@Composable
private fun Details(read: () -> SyncDetails?) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    if (open) {
        LaunchedEffect(read) {
            while (true) {
                lines = read()?.lines().orEmpty()
                delay(500)
            }
        }
    }
    DetailsCard(
        open, lines, copied,
        onToggle = {
            open = !open
            copied = false
        },
        onCopy = {
            read()?.let { details ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Listen Party", details.report()))
                copied = true
            }
        },
    )
}

@Composable
internal fun DetailsCard(open: Boolean, lines: List<String>, copied: Boolean, onToggle: () -> Unit, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    PartyCard(scheme.surfaceContainerHigh, 24) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.listenparty_details), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = scheme.onSurfaceVariant)
            }
            if (open) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (line in lines) Text(line, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.listenparty_details_hint), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    FilledTonalButton(onClick = onCopy) {
                        Text(stringResource(if (copied) R.string.listenparty_details_copied else R.string.listenparty_details_copy))
                    }
                }
            }
        }
    }
}

// Shared pieces

@Composable
private fun PartyCard(color: Color, corner: Int, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(corner.dp),
        colors = CardDefaults.cardColors(containerColor = color),
    ) { content() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Badge(icon: ImageVector, size: Int) {
    Box(
        Modifier.size(size.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp),
    )
}

@Composable
private fun SongCard(song: PartySongUi?, caption: String, whenEmpty: String) {
    val scheme = MaterialTheme.colorScheme
    PartyCard(scheme.surfaceContainerHigh, 28) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(96.dp).clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                if (song?.artUrl != null) {
                    AsyncImage(model = song.artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.weight(1f)) {
                Text(caption, style = MaterialTheme.typography.labelLarge, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(song?.title ?: whenEmpty, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!song?.artist.isNullOrEmpty()) {
                    Text(
                        song.artist, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Members(members: List<PartyMember>, isHost: Boolean, onRemove: (PartyMember) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((i, member) in members.withIndex()) {
            val top = if (i == 0) 24.dp else 6.dp
            val bottom = if (i == members.lastIndex) 24.dp else 6.dp
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(top, top, bottom, bottom))
                    .background(scheme.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = scheme.primary)
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(member.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            member.id != PartyHost.HOST_ID -> statusText(member.status)
                            isHost -> stringResource(R.string.listenparty_this_phone)
                            else -> stringResource(R.string.listenparty_host_label)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                }
                if (isHost && member.id != PartyHost.HOST_ID) {
                    IconButton(onClick = { onRemove(member) }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.listenparty_remove, member.name))
                    }
                }
            }
        }
    }
}

@Composable
private fun Dot(status: GuestStatus, good: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        good -> scheme.primary
        status == GuestStatus.CANNOT_PLAY -> scheme.error
        else -> scheme.outline
    }
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

/** Over the app for as long as a party is on: the way back to its screen. */
@Composable
fun ListenPartyPill(mode: PartyMode, phones: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.listenparty_pill_description)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 3.dp,
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 6.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SpeakerGroup, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (mode == PartyMode.HOSTING) stringResource(R.string.listenparty_pill_hosting, maxOf(1, phones), PartyRules.MAX_DEVICES)
                else stringResource(R.string.listenparty_in_party),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

// Words

@Composable
private fun statusText(status: GuestStatus): String = stringResource(
    when (status) {
        GuestStatus.LOADING -> R.string.listenparty_status_loading
        GuestStatus.CATCHING_UP -> R.string.listenparty_status_catching
        GuestStatus.IN_SYNC -> R.string.listenparty_status_synced
        GuestStatus.PAUSED -> R.string.listenparty_status_paused
        GuestStatus.CANNOT_PLAY -> R.string.listenparty_status_failed
    },
)

@Composable
internal fun timingText(ms: Int): String = when {
    ms == 0 -> stringResource(R.string.listenparty_timing_none)
    ms > 0 -> stringResource(R.string.listenparty_timing_earlier, ms)
    else -> stringResource(R.string.listenparty_timing_later, abs(ms))
}

@Composable
private fun noticeText(notice: PartyNotice): String {
    val name = notice.name.ifEmpty { stringResource(R.string.listenparty_the_host) }
    return when (notice.kind) {
        PartyNotice.Kind.REMOTE_FIRST -> stringResource(R.string.listenparty_note_remote_first)
        PartyNotice.Kind.COULD_NOT_START -> stringResource(R.string.listenparty_note_could_not_start)
        PartyNotice.Kind.CLOSED_EMPTY -> stringResource(R.string.listenparty_note_closed_empty)
        PartyNotice.Kind.LEFT_FOR_OWN_MUSIC -> stringResource(R.string.listenparty_note_own_music)
        PartyNotice.Kind.OVER -> stringResource(R.string.listenparty_note_over, name)
        PartyNotice.Kind.REMOVED -> stringResource(R.string.listenparty_note_removed, name)
        PartyNotice.Kind.FULL -> stringResource(R.string.listenparty_note_full, PartyRules.MAX_DEVICES)
        PartyNotice.Kind.DENIED -> stringResource(R.string.listenparty_note_denied, name)
        PartyNotice.Kind.TIMEOUT -> stringResource(R.string.listenparty_note_timeout, name)
        PartyNotice.Kind.BUSY -> stringResource(R.string.listenparty_note_busy)
        PartyNotice.Kind.VERSION -> stringResource(R.string.listenparty_note_version)
        PartyNotice.Kind.UNREACHABLE -> stringResource(R.string.listenparty_note_unreachable)
        PartyNotice.Kind.LOST -> stringResource(R.string.listenparty_note_lost, name)
        PartyNotice.Kind.BAD -> stringResource(R.string.listenparty_note_bad)
    }
}
