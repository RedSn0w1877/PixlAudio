@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.theveloper.pixelplay.presentation.components.player

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhonelinkRing
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.spatial.SpatialButtonUi
import com.theveloper.pixelplay.data.listenparty.PartyMode
import com.theveloper.pixelplay.presentation.viewmodel.ListenPartyViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SingPhase
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.presentation.viewmodel.SongTapSettingsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SpatialAudioViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val ListenRowOuter = 24.dp
private val ListenRowInner = 6.dp
private val ListenRowBottomShape = RoundedCornerShape(
    topStart = ListenRowInner, topEnd = ListenRowInner,
    bottomStart = ListenRowOuter, bottomEnd = ListenRowOuter
)

/** One of the things the player's menu leads to, as [PlayerMenuListenRows] and the player's own menu show it. */
@Immutable
internal class ListenEntry(
    /** Behind the icon in the sheet. */
    val badge: RoundedPolygon,
    val icon: Painter,
    /** The same in the player's own menu. */
    @DrawableRes val symbol: Int,
    val title: String,
    val supporting: String,
    /** What it is set to. */
    val state: String? = null,
    val isOn: Boolean = false,
    /** [supporting] says what it is doing right now, and not what it is. */
    val isBusy: Boolean = false,
    /** It leads to a screen of its own, and the player goes down first. */
    val leaves: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Spatial audio, Sing, Song Tap, Listen Party and Ask Taizo: what the player offers for the song that is
 * playing. Spatial audio shows the stored profile (or Off), Sing says what it is doing, with the lyrics
 * toolbar's own words.
 *
 * While Endless Listening is the queue's station, [onAskHostClick] is set and "Ask the host" closes the
 * group: the station plays in this normal player (it has no screen of its own), so the host's chat
 * (chips and mic) opens from here. "Less like this" is the song sheet's own "Not for me" row.
 */
@Composable
internal fun listenEntries(
    singUiFlow: StateFlow<SingUi>,
    onSpatialClick: () -> Unit,
    onSingClick: () -> Unit,
    onSongTapClick: () -> Unit,
    onListenPartyClick: () -> Unit,
    onAskHostClick: (() -> Unit)?,
    onAskTaizoClick: () -> Unit,
    spatialViewModel: SpatialAudioViewModel = hiltViewModel(),
    songTapSettings: SongTapSettingsViewModel = hiltViewModel(),
    listenParty: ListenPartyViewModel = hiltViewModel(),
): List<ListenEntry> {
    val partyOn by remember(listenParty) { listenParty.ui.map { it.mode != PartyMode.IDLE }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = listenParty.ui.value.mode != PartyMode.IDLE)
    val songTapOn by songTapSettings.allowed.collectAsStateWithLifecycle()
    val holder = spatialViewModel.spatial
    val spatialUi by remember(holder) {
        combine(holder.storedSettings, holder.audible) { stored, heard ->
            stored?.let { SpatialButtonUi.of(it.profileFor(heard.spotifyId), heard.blockedBy) }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val sing by singUiFlow.collectAsStateWithLifecycle()

    val singLine = when {
        sing.active -> stringResource(R.string.lyrics_sing_vocals_off)
        sing.phase == SingPhase.CLOUD_WIFI -> stringResource(R.string.lyrics_sing_waiting_wifi)
        sing.phase == SingPhase.CLOUD -> stringResource(R.string.lyrics_sing_preparing)
        sing.rendering && sing.progress != null ->
            stringResource(R.string.lyrics_sing_removing, ((sing.progress ?: 0f) * 100f).roundToInt())
        sing.rendering -> stringResource(R.string.lyrics_sing_removing_queued)
        else -> null
    }

    return listOfNotNull(
        ListenEntry(
            badge = MaterialShapes.Cookie9Sided,
            icon = painterResource(R.drawable.rounded_spatial_audio_24),
            symbol = R.drawable.symbol_spatial_audio_24,
            title = stringResource(R.string.spatial_ui_audio),
            supporting = stringResource(R.string.player_menu_spatial_line),
            state = stringResource(spatialUi?.labelRes ?: R.string.spatial_ui_off),
            isOn = spatialUi?.isOn == true && spatialUi?.heldBack != true,
            onClick = onSpatialClick
        ),
        ListenEntry(
            badge = MaterialShapes.Sunny,
            icon = rememberVectorPainter(if (sing.active) Icons.Rounded.MicOff else Icons.Rounded.Mic),
            symbol = if (sing.active) R.drawable.symbol_mic_off_24 else R.drawable.symbol_mic_24,
            title = stringResource(R.string.lyrics_sing),
            supporting = singLine ?: stringResource(R.string.player_menu_sing_line),
            isBusy = singLine != null,
            onClick = onSingClick
        ),
        ListenEntry(
            badge = MaterialShapes.Cookie6Sided,
            icon = rememberVectorPainter(Icons.Rounded.PhonelinkRing),
            symbol = R.drawable.symbol_mobile_tap_24,
            title = stringResource(R.string.songtap_title),
            supporting = stringResource(R.string.songtap_menu_supporting),
            state = stringResource(if (songTapOn) R.string.songtap_menu_on else R.string.songtap_menu_off),
            isOn = songTapOn,
            leaves = true,
            onClick = onSongTapClick
        ),
        ListenEntry(
            badge = MaterialShapes.Clover4Leaf,
            icon = rememberVectorPainter(Icons.Rounded.SpeakerGroup),
            symbol = R.drawable.symbol_speaker_group_24,
            title = stringResource(R.string.listenparty_title),
            supporting = stringResource(R.string.listenparty_menu_supporting),
            state = stringResource(if (partyOn) R.string.listenparty_menu_on else R.string.listenparty_menu_off),
            isOn = partyOn,
            leaves = true,
            onClick = onListenPartyClick
        ),
        ListenEntry(
            badge = MaterialShapes.Cookie7Sided,
            icon = rememberVectorPainter(Icons.Rounded.AutoAwesome),
            symbol = R.drawable.symbol_auto_awesome_24,
            title = stringResource(R.string.player_cd_ask_taizo),
            supporting = stringResource(R.string.player_menu_taizo_line),
            onClick = onAskTaizoClick
        ),
        if (onAskHostClick == null) null else ListenEntry(
            badge = MaterialShapes.Flower,
            icon = rememberVectorPainter(Icons.Rounded.RecordVoiceOver),
            symbol = R.drawable.symbol_record_voice_over_24,
            title = stringResource(R.string.endless_ask_host),
            supporting = stringResource(R.string.host_player_menu_line),
            onClick = onAskHostClick
        ),
    )
}

/**
 * The "Listen" group at the top of the song options sheet when it is opened for the song that is
 * playing. Featured rows on the tonal container, joined like a Material 3 Expressive segmented list
 * (24 dp outer corners, 6 dp between them), each with an expressive shape behind its icon.
 */
@Composable
internal fun PlayerMenuListenRows(entries: List<ListenEntry>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        entries.forEachIndexed { index, entry ->
            ListenRow(
                shape = when (index) {
                    0 -> RoundedCornerShape(
                        topStart = ListenRowOuter, topEnd = ListenRowOuter,
                        bottomStart = ListenRowInner, bottomEnd = ListenRowInner
                    )
                    entries.lastIndex -> ListenRowBottomShape
                    else -> RoundedCornerShape(ListenRowInner)
                },
                badgeShape = entry.badge.toShape(),
                icon = entry.icon,
                title = entry.title,
                supporting = entry.supporting,
                trailingLabel = entry.state,
                trailingEmphasized = entry.isOn,
                onClick = entry.onClick
            )
        }
    }
}

@Composable
private fun ListenRow(
    shape: Shape,
    badgeShape: Shape,
    icon: Painter,
    title: String,
    supporting: String,
    trailingLabel: String?,
    trailingEmphasized: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(scheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(badgeShape)
                .background(scheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = scheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onPrimaryContainer.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingLabel != null) {
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (trailingEmphasized) scheme.primary else scheme.onPrimaryContainer.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = trailingLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (trailingEmphasized) scheme.onPrimary else scheme.onPrimaryContainer,
                    maxLines = 1
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onPrimaryContainer
        )
    }
}
