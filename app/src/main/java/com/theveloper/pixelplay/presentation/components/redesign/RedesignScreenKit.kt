package com.theveloper.pixelplay.presentation.components.redesign

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.motion.springyPress
import androidx.compose.ui.res.stringResource

/*
 * The pieces the account and catalogue screens share (Spotify, Browse Spotify, Accounts, the Tidal card), taken from
 * Friends and Ask Taizo so that all of them read as one app: a header that scrolls with the page, a connected pair of
 * 48 dp actions, and artwork tiles.
 */

/** Back (and whatever [trailing] adds) over the two-tone title; the first item of the page's list. */
@Composable
fun RedesignScreenHeader(
    wide: String,
    accent: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: Float = 38f,
    lineHeight: Float = 40f,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = Redesign.Gutter, end = Redesign.Gutter, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RedesignHeaderButton(
                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack),
                contentDescription = stringResource(R.string.common_back),
                onClick = onBack,
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            trailing()
        }
        TwoToneTitle(
            wide = wide,
            accent = accent,
            fontSize = fontSize,
            lineHeight = lineHeight,
            letterSpacing = -1f,
            weight = 750f,
        )
    }
}

/**
 * The calm half of a pair on a coloured card: a breath of the card's own text colour. The page's surface there would be
 * a black (or white) hole in the card, louder than the action it stands next to.
 */
fun calmOn(content: Color): Color = content.copy(alpha = 0.14f)

/** How loud an action is. On a coloured card the caller passes its own pair of colours instead. */
enum class ActionTone { Primary, Tonal }

/**
 * A 48 dp action. Two next to each other, 2 dp apart, are one connected pair ([GroupPosition.First] and
 * [GroupPosition.Last]: 24 dp corners outside, 8 dp between them), as on Taizo's playlist card.
 */
@Composable
fun RedesignActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: ActionTone = ActionTone.Primary,
    position: GroupPosition = GroupPosition.Single,
    enabled: Boolean = true,
    busy: Boolean = false,
    containerColor: Color = when (tone) {
        ActionTone.Primary -> MaterialTheme.colorScheme.primary
        ActionTone.Tonal -> MaterialTheme.colorScheme.secondaryContainer
    },
    contentColor: Color = when (tone) {
        ActionTone.Primary -> MaterialTheme.colorScheme.onPrimary
        ActionTone.Tonal -> MaterialTheme.colorScheme.onSecondaryContainer
    },
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = remember(position) { groupShape(position, ActionHeight, inner = 8.dp) }
    val on = enabled && !busy
    // One pair for every tone: a faint version of a coloured button still reads as something to press.
    val container = if (enabled) containerColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val content = if (enabled) contentColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier = modifier
            .springyPress(interaction)
            .heightIn(min = ActionHeight)
            .clip(shape)
            .background(container)
            .clickable(interactionSource = interaction, indication = ripple(), enabled = on, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = content, strokeWidth = 2.dp)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        }
        Text(label, style = RedesignType.Label, color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val ActionHeight = 48.dp

/** Square artwork with a quiet tile behind it: a cover that is missing or still loading keeps its place and its shape. */
@Composable
fun RedesignCover(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    fallback: ImageVector = Icons.Rounded.MusicNote,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(fallback, contentDescription = null, tint = contentColor, modifier = Modifier.size(size * 0.42f))
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
