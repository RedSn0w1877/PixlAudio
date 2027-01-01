package com.theveloper.pixelplay.presentation.components.newlook.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The settings in the new look (pictures/settings-round-1.jpg): rows that belong together are one block, 3 apart, round
// at its ends. All settings pages are made of these parts, so they look alike without knowing it.

/** The sizes of a block of rows. */
internal object SettingsBlock {
    val Outer = 28.dp
    val Inner = 8.dp
    val Gap = 3.dp
    val RowHeight = 64.dp

    /** Rows clip themselves to this; the block around them rounds its ends. */
    val RowShape: Shape = RoundedCornerShape(Inner)
    val Shape: Shape = RoundedCornerShape(Outer)

    private val First: Shape = RoundedCornerShape(topStart = Outer, topEnd = Outer, bottomStart = Inner, bottomEnd = Inner)
    private val Last: Shape = RoundedCornerShape(topStart = Inner, topEnd = Inner, bottomStart = Outer, bottomEnd = Outer)

    /** The corners of row [index] of [count], for a list whose rows are items of their own. */
    fun shape(index: Int, count: Int): Shape = when {
        count <= 1 -> Shape
        index == 0 -> First
        index == count - 1 -> Last
        else -> RowShape
    }
}

internal object SettingsText {
    val Title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val Line = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Label = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
}

/**
 * The page's colours for everything in the settings. Their rows and Material's own parts take their fill from
 * `surfaceContainer`: here that is a veil over the ground, which shows through. Dark pages get more of their own
 * colour, light ones get paler; a page that is nearly white already needs the colour again.
 */
internal fun ColorScheme.forSettings(dark: Boolean): ColorScheme {
    val veil = when {
        // No cover: the app's own quiet fills were made for this.
        isAppsOwn(dark) -> surfaceContainer
        dark -> secondaryContainer.copy(alpha = 0.5f)
        surface.luminance() < PALE -> Color.White.copy(alpha = 0.5f)
        else -> secondaryContainer.copy(alpha = 0.45f)
    }
    return copy(
        surfaceContainer = veil,
        // What the icons of the rows are drawn in.
        secondary = primary,
        // Behind everything that is chosen inside a row.
        surfaceContainerLowest = primary.copy(alpha = 0.14f),
    )
}

/** Made for the app and not from a cover: its second fill is a strong one, which no row of words could lie on. */
private fun ColorScheme.isAppsOwn(dark: Boolean): Boolean {
    val fill = secondaryContainer.luminance()
    return if (dark) fill > 0.16f else surface.luminance() >= PALE && fill < 0.5f
}

private const val PALE = 0.82f

/** The fill of the block about the listener: it stands out from the others. */
internal fun ColorScheme.settingsStrongFill(dark: Boolean): Color = when {
    isAppsOwn(dark) -> surfaceContainerHighest
    dark -> secondaryContainer
    surface.luminance() < PALE -> Color.White.copy(alpha = 0.74f)
    else -> secondaryContainer.copy(alpha = 0.8f)
}

/** What a block is about, above it. */
@Composable
internal fun SettingsLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = SettingsText.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
    )
}

/**
 * One row of a block.
 *
 * @param line how it is set, or what it does, in a few words.
 * @param leading the icon, 24 big.
 * @param onClick null for a row that only holds something to touch ([trailing]).
 */
@Composable
internal fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    line: String? = null,
    shape: Shape = SettingsBlock.RowShape,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer)
            .then(if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick))
            .heightIn(min = SettingsBlock.RowHeight)
            .padding(start = 20.dp, end = 16.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { leading() }
            Spacer(Modifier.width(18.dp))
        }
        SettingsWords(title, line, Modifier.weight(1f).alpha(if (enabled) 1f else 0.5f))
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** The two lines of a row. */
@Composable
internal fun SettingsWords(title: String, line: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = SettingsText.Title, color = MaterialTheme.colorScheme.onSurface)
        if (!line.isNullOrBlank()) Text(line, style = SettingsText.Line, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** On it is the page's strongest colour with a tick in its knob, off a quiet shade without an edge. */
@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        thumbContent = if (checked) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else {
            null
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = scheme.onPrimary,
            checkedTrackColor = scheme.primary,
            checkedIconColor = scheme.primary,
            uncheckedThumbColor = scheme.onSurfaceVariant,
            uncheckedTrackColor = scheme.onSurfaceVariant.copy(alpha = 0.22f),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/** Something in a block that is no plain row: it has the block's fill and corners and lays itself out. */
@Composable
internal fun SettingsTile(modifier: Modifier = Modifier, shape: Shape = SettingsBlock.RowShape, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Top,
    ) { content() }
}
