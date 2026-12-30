package com.theveloper.pixelplay.presentation.screens

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignActionButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.RedesignScreenHeader
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge
import com.theveloper.pixelplay.presentation.components.redesign.groupedRowShape
import com.theveloper.pixelplay.presentation.spotify.auth.SpotifyLoginActivity
import com.theveloper.pixelplay.presentation.viewmodel.AccountsUiState
import com.theveloper.pixelplay.presentation.viewmodel.AccountsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.ExternalAccountUiModel
import com.theveloper.pixelplay.presentation.viewmodel.ExternalServiceAccount
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.flexStyle

/*
 * Accounts, in the language of Home and Friends (components/redesign). One loud card and nothing that competes with it:
 *
 *   card       28 dp corners, primaryContainer. The top 148 dp belong to the shapes: a 176 dp one in primary with the note,
 *              28 dp past the top and the end edge, and a 72 dp one in tertiary overlapping its lower corner. The words start
 *              at 164 dp, below both, so no text ever sits on a shape, at any width or font size.
 *   connected  "Spotify is connected" 26/30, the account 18/24, what it brought 14/20, and the way to its page. The whole card
 *              is that way in; Log out is a grouped row 12 dp under it and asks first.
 *   connect    What connecting gives, in three lines, and the button.
 */

private val CardShape = RoundedCornerShape(28.dp)
private val ArtHeight = 164.dp

private val CardTitleBase = TextStyle(fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = (-0.4).sp)
private val CardTitleSpec = FlexSpec(weight = 750f, width = 112f)
private val AccountNameStyle = RedesignType.RowTitle.copy(fontSize = 18.sp, lineHeight = 24.sp)

@Composable
fun AccountsScreen(
    onBackClick: () -> Unit,
    onManageSpotify: () -> Unit = {},
    viewModel: AccountsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    AccountsContent(
        uiState = uiState,
        onBackClick = onBackClick,
        onOpenService = { service ->
            when (service) {
                ExternalServiceAccount.SPOTIFY -> onManageSpotify()
            }
        },
        onConnect = { service ->
            when (service) {
                ExternalServiceAccount.SPOTIFY -> SpotifyLoginActivity.start(context)
            }
        },
        onLogout = viewModel::logout,
    )
}

/** The page itself. A state with no account and nothing to connect is the moment before the first answer. */
@Composable
internal fun AccountsContent(
    uiState: AccountsUiState,
    onBackClick: () -> Unit,
    onOpenService: (ExternalServiceAccount) -> Unit,
    onConnect: (ExternalServiceAccount) -> Unit,
    onLogout: (ExternalServiceAccount) -> Unit,
) {
    var askingToLogOut by rememberSaveable { mutableStateOf<ExternalServiceAccount?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(bottom = 160.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") {
            RedesignScreenHeader(
                wide = stringResource(R.string.accounts_title_wide) + " ",
                accent = stringResource(R.string.accounts_title_accent),
                onBack = onBackClick,
            )
        }

        if (uiState.connectedAccounts.isEmpty() && uiState.disconnectedServices.isEmpty()) {
            item(key = "loading") { LoadingCard(fadeOnChange()) }
        }

        items(uiState.connectedAccounts, key = { "connected-" + it.service.name }) { account ->
            Column(
                modifier = fadeOnChange().padding(horizontal = Redesign.Gutter),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConnectedCard(account, onOpen = { onOpenService(account.service) })
                LogOutRow(account, onClick = { askingToLogOut = account.service })
            }
        }

        items(uiState.disconnectedServices, key = { "connect-" + it.name }) { service ->
            ConnectCard(
                serviceName = serviceDisplayName(service),
                onConnect = { onConnect(service) },
                modifier = fadeOnChange().padding(horizontal = Redesign.Gutter),
            )
        }
    }

    // Looked up again on every state: an account that is gone by now has nothing left to ask about.
    uiState.connectedAccounts.firstOrNull { it.service == askingToLogOut }?.let { account ->
        LogOutDialog(
            serviceName = account.title,
            onConfirm = {
                askingToLogOut = null
                onLogout(account.service)
            },
            onDismiss = { askingToLogOut = null },
        )
    }
}

/** Loading, connected and connect trade places with a short fade. */
private fun LazyItemScope.fadeOnChange(): Modifier =
    Modifier.animateItem(fadeInSpec = tween(200), placementSpec = null, fadeOutSpec = tween(150))

@Composable
private fun ConnectedCard(account: ExternalAccountUiModel, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val openPage = stringResource(R.string.accounts_action_open_page, account.title)
    AccountCard(
        shape = BadgeShape.Cookie9,
        smallShape = BadgeShape.Flower,
        smallIcon = Icons.Rounded.Check,
        onClick = onOpen,
        onClickLabel = openPage,
        enabled = !account.isLoggingOut,
    ) {
        Text(
            text = stringResource(R.string.accounts_service_is_connected, account.title),
            style = flexStyle(CardTitleBase, CardTitleSpec),
            color = scheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = account.accountLabel,
            style = AccountNameStyle,
            color = scheme.onPrimaryContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(text = account.syncedContentLabel, style = RedesignType.Label, color = scheme.onPrimaryContainer)
        Spacer(Modifier.height(20.dp))
        // Says where the card leads. A screen reader already hears it from the card, so it isn't a second stop there.
        RedesignActionButton(
            label = openPage,
            onClick = onOpen,
            enabled = !account.isLoggingOut,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

@Composable
private fun LogOutRow(account: ExternalAccountUiModel, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    RedesignGroupedRow(
        title = if (account.isLoggingOut) {
            stringResource(R.string.accounts_logging_out_status)
        } else {
            stringResource(R.string.accounts_log_out_of_service, account.title)
        },
        shape = groupedRowShape(0, 1),
        modifier = Modifier.fillMaxWidth(),
        leading = {
            ShapeBadge(
                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.Logout),
                shape = BadgeShape.Cookie6,
                containerColor = scheme.surfaceContainerHighest,
                iconTint = scheme.onSurfaceVariant,
            )
        },
        trailing = {
            if (account.isLoggingOut) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        },
        onClick = onClick,
        enabled = !account.isLoggingOut,
        minHeight = 60.dp,
    )
}

@Composable
private fun ConnectCard(serviceName: String, onConnect: () -> Unit, modifier: Modifier = Modifier) {
    AccountCard(
        shape = BadgeShape.Sunny,
        smallShape = BadgeShape.Clover4,
        smallIcon = Icons.Rounded.Add,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.accounts_connect_title, serviceName),
            style = flexStyle(CardTitleBase, CardTitleSpec),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GainLine(Icons.Rounded.Favorite, stringResource(R.string.accounts_connect_gain_library))
            GainLine(Icons.Rounded.AutoAwesome, stringResource(R.string.accounts_connect_gain_mixes))
            GainLine(Icons.Rounded.Group, stringResource(R.string.accounts_connect_gain_friends))
        }
        Spacer(Modifier.height(20.dp))
        RedesignActionButton(
            label = stringResource(R.string.accounts_connect_service, serviceName),
            onClick = onConnect,
            icon = Icons.Rounded.Link,
        )
    }
}

/** One thing connecting gives. */
@Composable
private fun GainLine(icon: ImageVector, text: String) {
    val content = MaterialTheme.colorScheme.onPrimaryContainer
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        Text(text, style = RedesignType.RowTitle, color = content, modifier = Modifier.weight(1f))
    }
}

/** The loud card (see the file comment): the shapes on top, [content] below them. With [onClick] all of it is one target. */
@Composable
private fun AccountCard(
    shape: BadgeShape,
    smallShape: BadgeShape,
    smallIcon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(scheme.primaryContainer)
            .then(
                if (onClick != null) {
                    Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
    ) {
        ShapeBadge(
            icon = rememberVectorPainter(Icons.Rounded.MusicNote),
            shape = shape,
            containerColor = scheme.primary,
            iconTint = scheme.onPrimary,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 28.dp, y = (-28).dp),
            size = 176.dp,
            iconSize = 60.dp,
        )
        ShapeBadge(
            icon = rememberVectorPainter(smallIcon),
            shape = smallShape,
            containerColor = scheme.tertiary,
            iconTint = scheme.onTertiary,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = (-106).dp, y = 76.dp),
            size = 72.dp,
            iconSize = 28.dp,
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, top = ArtHeight, end = 20.dp, bottom = 20.dp),
            content = content,
        )
    }
}

/** Holds the card's place while the first state is on its way. */
@Composable
private fun LoadingCard(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.accounts_loading)
    Box(
        modifier = modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .heightIn(min = 320.dp)
            .clip(CardShape)
            .background(scheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(Modifier.size(32.dp).semantics { contentDescription = label }, strokeWidth = 3.dp)
    }
}

/** Says what SpotifyRepository.logout does: it drops the imported library with its likes and lyrics, and touches nothing on Spotify. */
@Composable
private fun LogOutDialog(serviceName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accounts_log_out_ask_title, serviceName)) },
        text = { Text(stringResource(R.string.accounts_log_out_ask_body, serviceName)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.cloud_cd_logout))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun serviceDisplayName(service: ExternalServiceAccount): String = when (service) {
    ExternalServiceAccount.SPOTIFY -> "Spotify"
}
