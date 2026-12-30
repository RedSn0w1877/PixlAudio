package com.theveloper.pixelplay.presentation.screens

import android.text.format.DateUtils
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap
import com.theveloper.pixelplay.data.lossless.TidalConnection
import com.theveloper.pixelplay.data.lossless.TidalCredentials
import com.theveloper.pixelplay.data.lossless.TidalLinkFailure
import com.theveloper.pixelplay.data.lossless.TidalLinkState
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.GroupPosition
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignActionButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge
import com.theveloper.pixelplay.presentation.components.redesign.calmOn
import com.theveloper.pixelplay.presentation.components.redesign.toComposeShape
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogEvent
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogUiState
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogViewModel

/*
 * Settings, Playback, Tidal, in the redesign's language (components/redesign/RedesignKit.kt). One settings group: the group's
 * 20 dp corners are drawn by SettingsSubsection, the tiles inside have 4 dp corners and sit 2 dp apart.
 *
 *   connection  The loud tile; its colour is the state: primaryContainer (not connected, signing in), tertiaryContainer
 *               (connected, own server), errorContainer (failed, sign in again). 20 dp padding. A 52 dp badge at the top, a
 *               160 dp Clover4 in the accent at right -40 / top -76 (it ends 84 dp down; the title never starts above 88 dp),
 *               then at the bottom the title 24/28 bold, one sentence 14/20 and the action. While something is on its way the
 *               tile keeps the height it had, so the title stays where it was.
 *   advanced    A grouped row that opens in place.
 *   storage     Badge and words, a 12 dp bar, the limits as one connected group of 48 dp buttons, and the quiet "Free up".
 */

private val TileShape = RoundedCornerShape(Redesign.RowInnerCorner)
private val FieldShape = RoundedCornerShape(16.dp)

private val TileTitle = RedesignType.CompactTitle.copy(fontSize = 24.sp, lineHeight = 28.sp)
private val TileSentence = RedesignType.Label.copy(fontWeight = FontWeight.Normal)

private const val COLOR_MS = 250
private const val SIZE_MS = 220

/** Everything the Tidal settings can ask for; the view model answers it in the app, nothing does in a render test. */
@Immutable
internal class TidalSettingsActions(
    val onConnect: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onUseServerChange: (Boolean) -> Unit = {},
    val onEndpointChange: (String) -> Unit = {},
    val onTokenChange: (String) -> Unit = {},
    val onSaveServer: () -> Unit = {},
    val onClearServer: () -> Unit = {},
    val onAccessTokenChange: (String) -> Unit = {},
    val onRefreshTokenChange: (String) -> Unit = {},
    val onClientIdChange: (String) -> Unit = {},
    val onClientSecretChange: (String) -> Unit = {},
    val onCountryChange: (String) -> Unit = {},
    val onOtherSourceChange: (String) -> Unit = {},
    val onSaveSignIn: () -> Unit = {},
    val onClearSignIn: () -> Unit = {},
    val onCapSelected: (LosslessStreamCacheCap) -> Unit = {},
    val onClearCache: () -> Unit = {},
)

/**
 * Settings › Playback › Tidal:
 * - "Connect Tidal": the listener signs in on Tidal's own page; [onSignIn] opens it.
 * - Advanced (folded): sign-in details by hand, another source address, or their own server.
 * - How much space streamed songs may use, and a button to free it.
 */
@Composable
fun RemoteLosslessCatalogSettingsSection(
    onSignIn: () -> Unit,
    viewModel: RemoteLosslessCatalogViewModel = hiltViewModel(),
) {
    val signIn by rememberUpdatedState(onSignIn)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var askingToDisconnect by rememberSaveable { mutableStateOf(false) }

    val savedToast = stringResource(R.string.settings_remote_lossless_saved_toast)
    val clearedToast = stringResource(R.string.settings_remote_lossless_cleared_toast)
    val onDeviceSavedToast = stringResource(R.string.settings_on_device_saved_toast)
    val onDeviceClearedToast = stringResource(R.string.settings_on_device_cleared_toast)
    val failedToast = stringResource(R.string.settings_remote_lossless_save_failed_toast)

    LaunchedEffect(Unit) {
        viewModel.refreshStreamCacheUsage()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val msg = when (event) {
                RemoteLosslessCatalogEvent.Saved -> savedToast
                RemoteLosslessCatalogEvent.Cleared -> clearedToast
                RemoteLosslessCatalogEvent.OnDeviceSaved -> onDeviceSavedToast
                RemoteLosslessCatalogEvent.OnDeviceCleared -> onDeviceClearedToast
                RemoteLosslessCatalogEvent.SaveFailed -> failedToast
                is RemoteLosslessCatalogEvent.StreamCacheCleared -> context.getString(
                    R.string.settings_lossless_stream_cache_cleared_toast,
                    Formatter.formatShortFileSize(context, event.freedBytes),
                )
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val actions = remember(viewModel, context) {
        TidalSettingsActions(
            onConnect = { signIn() },
            onDisconnect = { askingToDisconnect = true },
            onUseServerChange = viewModel::onUseRemoteBrokerChange,
            onEndpointChange = viewModel::onEndpointChange,
            onTokenChange = viewModel::onTokenChange,
            onSaveServer = viewModel::save,
            onClearServer = viewModel::clear,
            onAccessTokenChange = viewModel::onTidalAccessTokenChange,
            onRefreshTokenChange = viewModel::onTidalRefreshTokenChange,
            onClientIdChange = viewModel::onTidalClientIdChange,
            onClientSecretChange = viewModel::onTidalClientSecretChange,
            onCountryChange = viewModel::onTidalCountryCodeChange,
            onOtherSourceChange = viewModel::onCustomHiFiEndpointChange,
            onSaveSignIn = viewModel::saveOnDeviceCredentials,
            onClearSignIn = viewModel::clearOnDeviceCredentials,
            onCapSelected = viewModel::onStreamCacheCapSelected,
            onClearCache = viewModel::clearStreamCache,
        )
    }

    TidalSettingsContent(
        state = state,
        actions = actions,
        advancedExpanded = advancedExpanded,
        onToggleAdvanced = { advancedExpanded = !advancedExpanded },
    )

    if (askingToDisconnect) {
        DisconnectDialog(
            onConfirm = { askingToDisconnect = false; viewModel.disconnectTidal() },
            onDismiss = { askingToDisconnect = false },
        )
    }
}

/** Asked first, as for Spotify: the way back is a new sign-in. */
@Composable
private fun DisconnectDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_tidal_disconnect_title)) },
        text = { Text(stringResource(R.string.settings_tidal_disconnect_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.settings_tidal_disconnect))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_tidal_cancel)) } },
    )
}

/**
 * The storage tile on its own, for
 * Settings › Library › Offline storage, synchronized with the same [LosslessStreamCache].
 */
@Composable
fun LosslessStreamCacheSettingsCard(
    viewModel: RemoteLosslessCatalogViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.refreshStreamCacheUsage()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is RemoteLosslessCatalogEvent.StreamCacheCleared) {
                val msg = context.getString(
                    R.string.settings_lossless_stream_cache_cleared_toast,
                    Formatter.formatShortFileSize(context, event.freedBytes),
                )
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    StreamStorageTile(
        usedBytes = state.streamCacheUsedBytes,
        cap = state.streamCacheCap,
        isClearing = state.isClearingStreamCache,
        onCapSelected = viewModel::onStreamCacheCapSelected,
        onClear = viewModel::clearStreamCache,
    )
}

// ─── The group ───────────────────────────────────────────────────────────────────────────────

/** The whole Tidal group, drawn from [state] alone. Emits siblings, so it belongs in a column. */
@Composable
internal fun TidalSettingsContent(
    state: RemoteLosslessCatalogUiState,
    actions: TidalSettingsActions,
    advancedExpanded: Boolean,
    onToggleAdvanced: () -> Unit,
) {
    SettingsSubsection(title = stringResource(R.string.settings_tidal_section)) {
        TidalConnectionTile(state, actions)
        if (state.secureStorageUnavailable) {
            StorageWarningTile(stringResource(R.string.settings_remote_lossless_storage_unavailable))
        }
        TidalAdvancedTile(state, actions, advancedExpanded, onToggleAdvanced)
        StreamStorageTile(
            usedBytes = state.streamCacheUsedBytes,
            cap = state.streamCacheCap,
            isClearing = state.isClearingStreamCache,
            onCapSelected = actions.onCapSelected,
            onClear = actions.onClearCache,
        )
    }
}

// ─── Connection ──────────────────────────────────────────────────────────────────────────────

/** Where things stand with Tidal, as the tile shows it. */
private sealed interface TidalStep {
    /** The saved sign-in is still being read. */
    data object Checking : TidalStep
    data object NotConnected : TidalStep
    data object Connected : TidalStep
    data object NeedsSignIn : TidalStep

    /** [signedIn]: a login that needs renewing is still saved, so it can be removed as well. */
    data class Failed(val reason: TidalLinkFailure, val signedIn: Boolean) : TidalStep
    data object Finishing : TidalStep
    data object Server : TidalStep
    data object ServerMissing : TidalStep
}

private fun RemoteLosslessCatalogUiState.tidalStep(): TidalStep {
    if (useRemoteBroker) {
        return when {
            isConfigured -> TidalStep.Server
            loaded -> TidalStep.ServerMissing
            else -> TidalStep.Checking
        }
    }
    return when (val link = tidalLink) {
        TidalLinkState.Finishing -> TidalStep.Finishing
        TidalLinkState.Idle, TidalLinkState.Connected, is TidalLinkState.Failed -> when {
            !loaded -> TidalStep.Checking
            // A failure from before the account was there has nothing left to say, unless a lasting sign-in was wanted.
            tidalConnection == TidalConnection.CONNECTED && (link !is TidalLinkState.Failed || tidalEndsAtMs == null) -> TidalStep.Connected
            link is TidalLinkState.Failed ->
                TidalStep.Failed(link.reason, signedIn = tidalConnection != TidalConnection.NOT_CONNECTED)
            tidalConnection == TidalConnection.NEEDS_SIGN_IN -> TidalStep.NeedsSignIn
            else -> TidalStep.NotConnected
        }
    }
}

/** On its way somewhere: nothing to decide, and the tile holds its height. */
private val TidalStep.isBusy: Boolean
    get() = this == TidalStep.Finishing

@StringRes
private fun TidalStep.titleRes(): Int = when (this) {
    TidalStep.Checking -> R.string.settings_tidal_section
    TidalStep.NotConnected -> R.string.settings_tidal_not_connected_title
    TidalStep.Connected -> R.string.settings_tidal_connected_title
    TidalStep.NeedsSignIn -> R.string.settings_tidal_needs_sign_in_title
    TidalStep.Finishing -> R.string.settings_tidal_finishing_title
    TidalStep.Server -> R.string.settings_tidal_server_title
    TidalStep.ServerMissing -> R.string.settings_tidal_server_missing_title
    is TidalStep.Failed -> when (reason) {
        TidalLinkFailure.UNREACHABLE -> R.string.settings_tidal_failed_unreachable_title
        TidalLinkFailure.DENIED -> R.string.settings_tidal_failed_denied_title
        TidalLinkFailure.NOT_ACCEPTED -> R.string.settings_tidal_failed_not_accepted_title
        TidalLinkFailure.NOT_FINISHED -> R.string.settings_tidal_failed_not_finished_title
        TidalLinkFailure.NOT_SAVED -> R.string.settings_tidal_failed_not_saved_title
    }
}

@StringRes
private fun TidalStep.sentenceRes(): Int = when (this) {
    TidalStep.Checking -> R.string.settings_tidal_checking
    TidalStep.NotConnected -> R.string.settings_tidal_not_connected_body
    TidalStep.Connected -> R.string.settings_tidal_connected_body
    TidalStep.NeedsSignIn -> R.string.settings_tidal_needs_sign_in_body
    TidalStep.Finishing -> R.string.settings_tidal_finishing_body
    TidalStep.Server -> R.string.settings_tidal_server_body
    TidalStep.ServerMissing -> R.string.settings_tidal_server_missing_body
    is TidalStep.Failed -> when (reason) {
        TidalLinkFailure.UNREACHABLE -> R.string.settings_tidal_failed_unreachable
        TidalLinkFailure.DENIED -> R.string.settings_tidal_failed_denied
        TidalLinkFailure.NOT_ACCEPTED -> R.string.settings_tidal_failed_not_accepted
        TidalLinkFailure.NOT_FINISHED -> R.string.settings_tidal_failed_not_finished
        TidalLinkFailure.NOT_SAVED -> R.string.settings_tidal_failed_not_saved
    }
}

/** The badge's icon; null draws the progress ring instead. */
private fun TidalStep.icon(): ImageVector? = when (this) {
    TidalStep.Checking, TidalStep.NotConnected -> Icons.Rounded.Waves
    TidalStep.Connected -> Icons.Rounded.Check
    TidalStep.NeedsSignIn -> Icons.AutoMirrored.Rounded.Login
    TidalStep.Finishing -> null
    TidalStep.Server, TidalStep.ServerMissing -> Icons.Rounded.Dns
    is TidalStep.Failed -> when (reason) {
        TidalLinkFailure.UNREACHABLE -> Icons.Rounded.CloudOff
        TidalLinkFailure.NOT_FINISHED -> Icons.Rounded.ErrorOutline
        TidalLinkFailure.DENIED, TidalLinkFailure.NOT_ACCEPTED -> Icons.Rounded.Block
        TidalLinkFailure.NOT_SAVED -> Icons.Rounded.KeyOff
    }
}

private fun TidalStep.badgeShape(): BadgeShape = when (this) {
    TidalStep.Checking, TidalStep.NotConnected -> BadgeShape.Cookie9
    TidalStep.Connected -> BadgeShape.Flower
    TidalStep.NeedsSignIn, is TidalStep.Failed -> BadgeShape.SoftBurst
    TidalStep.Finishing -> BadgeShape.Sunny
    TidalStep.Server, TidalStep.ServerMissing -> BadgeShape.Cookie6
}

/** The tile's roles in one state. [accent] and [onAccent] are the main action's pair, and the decoration's colour. */
@Immutable
private data class TidalLook(val container: Color, val content: Color, val accent: Color, val onAccent: Color)

@Composable
private fun TidalStep.look(): TidalLook {
    val s = MaterialTheme.colorScheme
    return when (this) {
        TidalStep.Checking -> TidalLook(s.surfaceContainer, s.onSurfaceVariant, s.surfaceContainerHighest, s.onSurface)
        TidalStep.Connected, TidalStep.Server ->
            TidalLook(s.tertiaryContainer, s.onTertiaryContainer, s.tertiary, s.onTertiary)
        TidalStep.NeedsSignIn, is TidalStep.Failed -> TidalLook(s.errorContainer, s.onErrorContainer, s.error, s.onError)
        else -> TidalLook(s.primaryContainer, s.onPrimaryContainer, s.primary, s.onPrimary)
    }
}

/** The loud tile: how things stand with Tidal, in its colour, its title and one sentence, and what to do about it. */
@Composable
private fun TidalConnectionTile(state: RemoteLosslessCatalogUiState, actions: TidalSettingsActions) {
    val step = state.tidalStep()
    val look = step.look()
    // Read where they are drawn: a change of state fades the tile without recomposing it.
    val container = animateColorAsState(look.container, tween(COLOR_MS), label = "tidalContainer")
    val accent = animateColorAsState(look.accent, tween(COLOR_MS), label = "tidalAccent")
    val decoration = BadgeShape.Clover4.toComposeShape()
    var settledHeight by remember { mutableIntStateOf(0) }

    Box(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .drawBehind { drawRect(container.value) },
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 40.dp, y = (-76).dp)
                .size(160.dp)
                .clip(decoration)
                .drawBehind { drawRect(accent.value) },
        )
        AnimatedContent(
            targetState = step,
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = {
                (fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(120))) using
                    SizeTransform(clip = false) { _, _ -> tween(SIZE_MS) }
            },
            label = "tidalStep",
            contentKey = { it.javaClass },
        ) { shown ->
            val hold = if (shown.isBusy) {
                Modifier.heightIn(min = with(LocalDensity.current) { settledHeight.toDp() })
            } else {
                Modifier.onSizeChanged { settledHeight = it.height }
            }
            TidalStepContent(
                step = shown,
                look = shown.look(),
                endsAtMs = state.tidalEndsAtMs,
                canAct = state.loaded && !state.isSaving,
                isDisconnecting = state.isDisconnectingTidal,
                actions = actions,
                modifier = hold,
            )
        }
    }
}

/** "21:18", or "Thu 09:05" when it isn't today, the way the phone writes times. */
@Composable
private fun timeOf(atMs: Long): String {
    val context = LocalContext.current
    val day = if (DateUtils.isToday(atMs)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
    return DateUtils.formatDateTime(context, atMs, DateUtils.FORMAT_SHOW_TIME or day)
}

@Composable
private fun TidalStepContent(
    step: TidalStep,
    look: TidalLook,
    endsAtMs: Long?,
    canAct: Boolean,
    isDisconnecting: Boolean,
    actions: TidalSettingsActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            // The quiet Disconnect brings its own room under its label.
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = if (step == TidalStep.Connected && endsAtMs == null) 8.dp else 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        TidalBadge(step.icon(), step.badgeShape(), look)
        Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Text(
                text = stringResource(step.titleRes()),
                style = TileTitle,
                color = look.content,
                // The sign-in ends while the listener looks elsewhere on the page: the new title is read out.
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            Text(
                text = if (step == TidalStep.Connected && endsAtMs != null) {
                    stringResource(R.string.settings_tidal_connected_until_body, timeOf(endsAtMs))
                } else {
                    stringResource(step.sentenceRes())
                },
                style = TileSentence,
                color = look.content,
                modifier = Modifier.padding(top = 6.dp),
            )
            when (step) {
                // The room the action will take, so the tile barely moves once the sign-in was read.
                TidalStep.Checking -> Spacer(Modifier.height(64.dp))

                TidalStep.NotConnected -> RedesignActionButton(
                    label = stringResource(R.string.settings_tidal_connect),
                    onClick = actions.onConnect,
                    enabled = canAct && !isDisconnecting,
                    containerColor = look.accent,
                    contentColor = look.onAccent,
                    modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
                )

                TidalStep.NeedsSignIn -> SignInOrDisconnect(
                    signIn = stringResource(R.string.settings_tidal_sign_in_again),
                    look = look,
                    canAct = canAct,
                    isDisconnecting = isDisconnecting,
                    actions = actions,
                )

                is TidalStep.Failed -> if (step.signedIn) {
                    SignInOrDisconnect(
                        signIn = stringResource(R.string.settings_tidal_try_again),
                        look = look,
                        canAct = canAct,
                        isDisconnecting = isDisconnecting,
                        actions = actions,
                    )
                } else {
                    RedesignActionButton(
                        label = stringResource(R.string.settings_tidal_try_again),
                        onClick = actions.onConnect,
                        enabled = canAct && !isDisconnecting,
                        containerColor = look.accent,
                        contentColor = look.onAccent,
                        modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
                    )
                }

                TidalStep.Connected -> if (endsAtMs != null) {
                    SignInOrDisconnect(
                        signIn = stringResource(R.string.settings_tidal_sign_in_again),
                        look = look,
                        canAct = canAct,
                        isDisconnecting = isDisconnecting,
                        actions = actions,
                    )
                } else {
                    // Its label lines up with the text above; the press reaches past it on both sides.
                    RedesignActionButton(
                        label = stringResource(R.string.settings_tidal_disconnect),
                        onClick = actions.onDisconnect,
                        enabled = canAct,
                        busy = isDisconnecting,
                        containerColor = Color.Transparent,
                        contentColor = look.content,
                        modifier = Modifier.padding(top = 4.dp).offset(x = (-18).dp),
                    )
                }

                TidalStep.Finishing, TidalStep.Server, TidalStep.ServerMissing -> Unit
            }
        }
    }
}

/** The state's 52 dp badge: an icon, or a ring that turns while something is on its way. */
@Composable
private fun TidalBadge(icon: ImageVector?, shape: BadgeShape, look: TidalLook) {
    if (icon != null) {
        ShapeBadge(
            icon = rememberVectorPainter(icon),
            shape = shape,
            containerColor = look.content,
            iconTint = look.container,
            size = 52.dp,
            iconSize = 26.dp,
        )
    } else {
        Box(
            Modifier.size(52.dp).clip(shape.toComposeShape()).background(look.content),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = look.container,
                strokeWidth = 3.dp,
                trackColor = look.container.copy(alpha = 0.24f),
            )
        }
    }
}

@Composable
private fun SignInOrDisconnect(
    signIn: String,
    look: TidalLook,
    canAct: Boolean,
    isDisconnecting: Boolean,
    actions: TidalSettingsActions,
) {
    ActionPair(
        modifier = Modifier.padding(top = 16.dp),
        first = { place, position ->
            RedesignActionButton(
                label = signIn,
                onClick = actions.onConnect,
                position = position,
                enabled = canAct && !isDisconnecting,
                containerColor = look.accent,
                contentColor = look.onAccent,
                modifier = place,
            )
        },
        second = { place, position ->
            NeutralAction(
                look = look,
                label = stringResource(R.string.settings_tidal_disconnect),
                onClick = actions.onDisconnect,
                position = position,
                enabled = canAct,
                busy = isDisconnecting,
                modifier = place,
            )
        },
    )
}

/** The calm half of a pair on a coloured tile, in the tile's own colours. */
@Composable
private fun NeutralAction(
    look: TidalLook,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    position: GroupPosition = GroupPosition.Single,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    RedesignActionButton(
        label = label,
        onClick = onClick,
        modifier = modifier,
        position = position,
        enabled = enabled,
        busy = busy,
        containerColor = calmOn(look.content),
        contentColor = look.content,
    )
}

/**
 * Two related actions as one connected pair of the same height. With large text on a narrow phone a word would break in
 * half, so there they stand under each other instead.
 */
@Composable
private fun ActionPair(
    first: @Composable (Modifier, GroupPosition) -> Unit,
    second: @Composable (Modifier, GroupPosition) -> Unit,
    modifier: Modifier = Modifier,
    firstWeight: Float = 1f,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth / LocalDensity.current.fontScale < 218.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth(), GroupPosition.Single)
                second(Modifier.fillMaxWidth(), GroupPosition.Single)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(Redesign.GroupGap),
            ) {
                first(Modifier.weight(firstWeight).fillMaxHeight(), GroupPosition.First)
                second(Modifier.weight(1f).fillMaxHeight(), GroupPosition.Last)
            }
        }
    }
}

/** This phone can't keep a sign-in: one calm row, said once, right under what it is about. */
@Composable
private fun StorageWarningTile(text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .background(scheme.surfaceContainer)
            .padding(start = 12.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ShapeBadge(rememberVectorPainter(Icons.Rounded.KeyOff), BadgeShape.SoftBurst, scheme.errorContainer, scheme.onErrorContainer)
        Text(text, style = TileSentence, color = scheme.onSurface, modifier = Modifier.weight(1f))
    }
}

// ─── Advanced ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun TidalAdvancedTile(
    state: RemoteLosslessCatalogUiState,
    actions: TidalSettingsActions,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // Someone on their own server must always see the switch that turns it off.
    val pinnedOpen = state.useRemoteBroker
    val open = expanded || pinnedOpen
    val turn = animateFloatAsState(if (open) 180f else 0f, tween(SIZE_MS), label = "tidalAdvancedArrow")
    val openState = stringResource(if (open) R.string.settings_tidal_advanced_open else R.string.settings_tidal_advanced_closed)
    val arrow: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value },
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .background(scheme.surfaceContainer),
    ) {
        RedesignGroupedRow(
            title = stringResource(R.string.settings_tidal_advanced),
            subtitle = stringResource(R.string.settings_tidal_advanced_body),
            shape = RectangleShape,
            leading = {
                ShapeBadge(rememberVectorPainter(Icons.Rounded.Tune), BadgeShape.Cookie6, scheme.secondaryContainer, scheme.onSecondaryContainer)
            },
            trailing = if (pinnedOpen) null else arrow,
            onClick = if (pinnedOpen) null else onToggle,
            minHeight = 72.dp,
            modifier = if (pinnedOpen) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().semantics {
                    role = Role.Button
                    stateDescription = openState
                }
            },
        )
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(SIZE_MS)) + fadeIn(tween(SIZE_MS)),
            exit = shrinkVertically(tween(SIZE_MS)) + fadeOut(tween(SIZE_MS)),
        ) {
            TidalAdvancedFields(state, actions)
        }
    }
}

@Composable
private fun TidalAdvancedFields(state: RemoteLosslessCatalogUiState, actions: TidalSettingsActions) {
    val canType = state.loaded && !state.isSaving
    val canTypeSecrets = canType && !state.secureStorageUnavailable
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OwnServerSwitch(checked = state.useRemoteBroker, onCheckedChange = actions.onUseServerChange)

        if (state.useRemoteBroker) {
            if (state.tokenMissing && !state.secureStorageUnavailable) {
                ProblemLine(stringResource(R.string.settings_remote_lossless_token_missing))
            }
            PlainField(
                value = state.endpointDraft,
                onValueChange = actions.onEndpointChange,
                label = R.string.settings_remote_lossless_endpoint_label,
                placeholder = R.string.settings_remote_lossless_endpoint_placeholder,
                enabled = canType,
                keyboardType = KeyboardType.Uri,
            )
            SecretField(
                value = state.tokenDraft,
                onValueChange = actions.onTokenChange,
                label = R.string.settings_remote_lossless_token_label,
                placeholder = R.string.settings_remote_lossless_token_placeholder,
                enabled = canTypeSecrets,
                imeAction = ImeAction.Done,
            )
            SaveAndClear(
                problems = state.problems,
                canSave = canType && state.problems.isEmpty() && state.hasUnsavedChanges,
                canClear = canType &&
                    (state.hasStoredValues || state.endpointDraft.isNotBlank() || state.tokenDraft.isNotBlank()),
                onSave = actions.onSaveServer,
                onClear = actions.onClearServer,
            )
        } else {
            SecretField(
                value = state.tidalAccessTokenDraft,
                onValueChange = actions.onAccessTokenChange,
                label = R.string.settings_on_device_tidal_access_token_label,
                placeholder = R.string.settings_on_device_tidal_access_token_placeholder,
                enabled = canTypeSecrets,
            )
            SecretField(
                value = state.tidalRefreshTokenDraft,
                onValueChange = actions.onRefreshTokenChange,
                label = R.string.settings_on_device_tidal_refresh_token_label,
                placeholder = R.string.settings_on_device_tidal_refresh_token_placeholder,
                enabled = canTypeSecrets,
            )
            val appIdField: @Composable (Modifier) -> Unit = { place ->
                PlainField(
                    value = state.tidalClientIdDraft,
                    onValueChange = actions.onClientIdChange,
                    label = R.string.settings_on_device_tidal_client_id_label,
                    placeholder = R.string.settings_on_device_tidal_client_id_placeholder,
                    enabled = canTypeSecrets,
                    keyboardType = KeyboardType.Ascii,
                    modifier = place,
                )
            }
            val countryField: @Composable (Modifier) -> Unit = { place ->
                PlainField(
                    value = state.tidalCountryCodeDraft,
                    onValueChange = actions.onCountryChange,
                    label = R.string.settings_on_device_tidal_country_label,
                    placeholder = R.string.settings_on_device_tidal_country_placeholder,
                    enabled = canType,
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.Characters,
                    modifier = place,
                )
            }
            // Side by side their labels need the room that large text takes away.
            if (LocalDensity.current.fontScale <= 1.2f) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    appIdField(Modifier.weight(1.7f))
                    countryField(Modifier.weight(1f))
                }
            } else {
                appIdField(Modifier)
                countryField(Modifier)
            }
            SecretField(
                value = state.tidalClientSecretDraft,
                onValueChange = actions.onClientSecretChange,
                label = R.string.settings_on_device_tidal_client_secret_label,
                placeholder = R.string.settings_on_device_tidal_client_secret_placeholder,
                enabled = canTypeSecrets,
            )
            PlainField(
                value = state.customHiFiEndpointDraft,
                onValueChange = actions.onOtherSourceChange,
                label = R.string.settings_on_device_custom_hifi_label,
                placeholder = R.string.settings_on_device_custom_hifi_placeholder,
                enabled = canType,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            )
            SaveAndClear(
                problems = state.onDeviceProblems,
                canSave = canType && state.onDeviceProblems.isEmpty() && state.hasUnsavedOnDeviceChanges,
                canClear = canType && (
                    state.hasStoredOnDeviceValues ||
                        state.tidalAccessTokenDraft.isNotBlank() ||
                        state.tidalRefreshTokenDraft.isNotBlank() ||
                        state.tidalClientIdDraft.isNotBlank() ||
                        state.tidalClientSecretDraft.isNotBlank() ||
                        state.customHiFiEndpointDraft.isNotBlank() ||
                        state.tidalCountryCodeDraft != TidalCredentials.DEFAULT_COUNTRY_CODE
                    ),
                onSave = actions.onSaveSignIn,
                onClear = actions.onClearSignIn,
            )
        }
    }
}

@Composable
private fun OwnServerSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_remote_lossless_mode_toggle_title), style = RedesignType.RowTitle, color = scheme.onSurface)
            Text(stringResource(R.string.settings_remote_lossless_mode_toggle_subtitle), style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SaveAndClear(
    problems: List<String>,
    canSave: Boolean,
    canClear: Boolean,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    if (problems.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            problems.forEach { ProblemLine(it) }
        }
    }
    ActionPair(
        firstWeight = 1.3f,
        first = { place, position ->
            RedesignActionButton(
                label = stringResource(R.string.settings_remote_lossless_save),
                onClick = onSave,
                enabled = canSave,
                position = position,
                modifier = place,
            )
        },
        second = { place, position ->
            RedesignActionButton(
                label = stringResource(R.string.settings_remote_lossless_clear),
                onClick = onClear,
                enabled = canClear,
                position = position,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = place,
            )
        },
    )
}

@Composable
private fun ProblemLine(text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = scheme.error, modifier = Modifier.size(18.dp))
        Text(text, style = RedesignType.RowSubtitle, color = scheme.error, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes placeholder: Int,
    enabled: Boolean,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(placeholder)) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            autoCorrectEnabled = false,
            keyboardType = keyboardType,
            imeAction = imeAction,
        ),
        shape = FieldShape,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes placeholder: Int,
    enabled: Boolean,
    imeAction: ImeAction = ImeAction.Next,
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(placeholder)) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(
                    imageVector = if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = stringResource(
                        if (shown) R.string.settings_tidal_hide_field else R.string.settings_tidal_show_field
                    ),
                )
            }
        },
        shape = FieldShape,
        modifier = Modifier.fillMaxWidth(),
    )
}

// ─── Storage ─────────────────────────────────────────────────────────────────────────────────

/** How much of the limit streamed songs take, the limit itself, and a way to free the space. */
@Composable
internal fun StreamStorageTile(
    usedBytes: Long,
    cap: LosslessStreamCacheCap,
    isClearing: Boolean,
    onCapSelected: (LosslessStreamCacheCap) -> Unit,
    onClear: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val used = remember(usedBytes, context) { Formatter.formatShortFileSize(context, usedBytes) }
    val share = animateFloatAsState(
        targetValue = (usedBytes.toFloat() / cap.bytes).coerceIn(0f, 1f),
        animationSpec = tween(COLOR_MS),
        label = "storageShare",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(TileShape)
            .background(scheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ShapeBadge(rememberVectorPainter(Icons.Rounded.Storage), BadgeShape.Sunny, scheme.primaryContainer, scheme.onPrimaryContainer)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_lossless_stream_cache_title),
                    style = RedesignType.RowTitle,
                    color = scheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_lossless_stream_cache_body),
                    style = RedesignType.RowSubtitle,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(
                Modifier
                    .weight(1f)
                    .height(12.dp)
                    .storageBar(share = { share.value }, track = scheme.surfaceContainerHighest, fill = scheme.primary),
            )
            Text(
                text = stringResource(R.string.settings_lossless_stream_cache_usage, used, cap.label),
                style = RedesignType.Label,
                color = scheme.onSurface,
                maxLines = 1,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_lossless_stream_cache_cap_label),
                style = RedesignType.RowSubtitle,
                color = scheme.onSurfaceVariant,
            )
            // Only the number on each: "10 GB" does not fit a fifth of a narrow phone in large text.
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Redesign.GroupGap),
            ) {
                val limits = LosslessStreamCacheCap.entries
                limits.forEachIndexed { index, limit ->
                    val chosen = limit == cap
                    RedesignGroupButton(
                        position = when (index) {
                            0 -> GroupPosition.First
                            limits.lastIndex -> GroupPosition.Last
                            else -> GroupPosition.Middle
                        },
                        selected = chosen,
                        onClick = { onCapSelected(limit) },
                        height = 48.dp,
                        inner = 8.dp,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        container = scheme.surfaceContainerHighest,
                        role = Role.RadioButton,
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                selected = chosen
                                contentDescription = limit.label
                            },
                    ) { color ->
                        Text(limit.gigabytes.toString(), style = RedesignType.Label, color = color, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        RedesignActionButton(
            label = when {
                isClearing -> stringResource(R.string.settings_lossless_stream_cache_clearing)
                usedBytes > 0L -> stringResource(R.string.settings_lossless_stream_cache_clear_action, used)
                else -> stringResource(R.string.settings_lossless_stream_cache_empty)
            },
            onClick = onClear,
            icon = Icons.Rounded.DeleteOutline,
            enabled = usedBytes > 0L || isClearing,
            busy = isClearing,
            containerColor = scheme.surfaceContainerHighest,
            contentColor = scheme.onSurface,
        )
    }
}

/** A round-ended bar, filled from the start; anything stored at all shows as at least a dot. */
private fun Modifier.storageBar(share: () -> Float, track: Color, fill: Color): Modifier = drawBehind {
    val radius = CornerRadius(size.height / 2f)
    drawRoundRect(track, cornerRadius = radius)
    val filled = share()
    if (filled > 0f) {
        val width = (size.width * filled).coerceAtLeast(size.height).coerceAtMost(size.width)
        drawRoundRect(
            color = fill,
            topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f),
            size = Size(width, size.height),
            cornerRadius = radius,
        )
    }
}
