package com.theveloper.pixelplay.presentation.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.icons.MovedBy
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsBlock
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsLabel
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsRow
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsSwitch
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsText
import com.theveloper.pixelplay.presentation.components.newlook.settings.settingsStrongFill
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.toComposeShape
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.model.SettingsCategory.ABOUT
import com.theveloper.pixelplay.presentation.model.SettingsCategory.AI_INTEGRATION
import com.theveloper.pixelplay.presentation.model.SettingsCategory.APPEARANCE
import com.theveloper.pixelplay.presentation.model.SettingsCategory.BACKUP_RESTORE
import com.theveloper.pixelplay.presentation.model.SettingsCategory.BEHAVIOR
import com.theveloper.pixelplay.presentation.model.SettingsCategory.DEVELOPER
import com.theveloper.pixelplay.presentation.model.SettingsCategory.DEVICE_CAPABILITIES
import com.theveloper.pixelplay.presentation.model.SettingsCategory.ENDLESS
import com.theveloper.pixelplay.presentation.model.SettingsCategory.EQUALIZER
import com.theveloper.pixelplay.presentation.model.SettingsCategory.LIBRARY
import com.theveloper.pixelplay.presentation.model.SettingsCategory.LISTEN_PARTY
import com.theveloper.pixelplay.presentation.model.SettingsCategory.LYRICS
import com.theveloper.pixelplay.presentation.model.SettingsCategory.PLAYBACK
import com.theveloper.pixelplay.presentation.model.SettingsCategory.SING
import com.theveloper.pixelplay.presentation.model.SettingsCategory.SONG_TAP

/** The rows that belong together, in the order of the approved picture. Every category stands in exactly one of them. */
internal enum class SettingsGroup(@StringRes val nameRes: Int, val rows: List<SettingsCategory>) {
    SOUND(R.string.settings_home_sound, listOf(PLAYBACK, EQUALIZER, SING)),
    LISTENING(R.string.settings_home_listening, listOf(LYRICS, ENDLESS)),
    TOGETHER(R.string.settings_home_together, listOf(LISTEN_PARTY, SONG_TAP)),
    APP(R.string.settings_home_app, listOf(APPEARANCE, BEHAVIOR, LIBRARY, AI_INTEGRATION, ABOUT)),
}

/** They come with the switch under everything else. */
internal val DeveloperRows = listOf(DEVELOPER, DEVICE_CAPABILITIES)

/**
 * What the first page of the settings shows.
 *
 * @param name the listener's, null while no account is connected.
 * @param lines how the categories are set right now. One that is missing says what it is for.
 * @param offersPlus the page about Plus can be opened.
 */
@Immutable
internal data class SettingsHomeContent(
    val name: String? = null,
    val lines: Map<SettingsCategory, String> = emptyMap(),
    val developerMode: Boolean = false,
    val offersPlus: Boolean = false,
)

internal fun LazyListScope.settingsHome(
    content: SettingsHomeContent,
    dark: Boolean,
    onAccount: () -> Unit,
    onPlus: () -> Unit,
    onOpen: (SettingsCategory) -> Unit,
    onDeveloperMode: (Boolean) -> Unit,
) {
    item(key = "you", contentType = "you") { You(content.name, dark, onAccount, onBackup = { onOpen(BACKUP_RESTORE) }) }
    if (content.offersPlus) item(key = "plus", contentType = "row") {
        SettingsRow(
            title = "PixlAudio Plus",
            line = stringResource(R.string.settings_home_plus),
            modifier = Modifier.padding(top = 12.dp),
            shape = SettingsBlock.Shape,
            leading = { RowIcon(rememberVectorPainter(Icons.Rounded.Favorite)) },
            onClick = onPlus,
        )
    }
    for (group in SettingsGroup.entries) {
        item(key = group.name, contentType = "label") { SettingsLabel(stringResource(group.nameRes), Modifier.padding(top = 10.dp)) }
        rows(group.rows, content.lines, onOpen)
    }
    // Not "developer": that is the row it brings along.
    item(key = "developer_mode", contentType = "switch") {
        val count = if (content.developerMode) DeveloperRows.size + 1 else 1
        val shape = SettingsBlock.shape(0, count)
        SettingsRow(
            title = stringResource(R.string.settings_developer_mode_title),
            modifier = Modifier
                .padding(top = 12.dp)
                .clip(shape)
                .toggleable(value = content.developerMode, role = Role.Switch, onValueChange = onDeveloperMode),
            shape = shape,
            leading = { RowIcon(rememberVectorPainter(Icons.Rounded.Code)) },
            trailing = { SettingsSwitch(content.developerMode, onCheckedChange = null) },
        )
    }
    if (content.developerMode) rows(DeveloperRows, content.lines, onOpen, before = 1)
}

/** @param before rows that stand over these in the same block. */
private fun LazyListScope.rows(rows: List<SettingsCategory>, lines: Map<SettingsCategory, String>, onOpen: (SettingsCategory) -> Unit, before: Int = 0) {
    rows.forEachIndexed { i, category ->
        item(key = category.id, contentType = "row") {
            val at = before + i
            SettingsCategoryRow(
                category = category,
                line = lines[category] ?: stringResource(category.subtitleRes),
                shape = SettingsBlock.shape(at, before + rows.size),
                modifier = if (at == 0) Modifier else Modifier.padding(top = SettingsBlock.Gap),
                onOpen = onOpen,
            )
        }
    }
}

@Composable
internal fun SettingsCategoryRow(category: SettingsCategory, line: String, shape: Shape, modifier: Modifier = Modifier, title: String? = null, onOpen: (SettingsCategory) -> Unit) {
    val motion = rememberIconMotion()
    SettingsRow(
        title = title ?: stringResource(category.titleRes),
        line = line,
        modifier = modifier,
        shape = shape,
        leading = { MovedBy(motion) { RowIcon(category.sign()) } },
        onClick = {
            motion.play()
            onOpen(category)
        },
    )
}

@Composable
private fun RowIcon(painter: Painter) = Icon(painter, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(24.dp))

@Composable
private fun SettingsCategory.sign(): Painter {
    val vector: ImageVector? = when (this) {
        PLAYBACK -> Icons.Outlined.PlayCircle
        EQUALIZER -> Icons.Rounded.GraphicEq
        APPEARANCE -> Icons.Outlined.Palette
        DEVELOPER -> Icons.Rounded.DeveloperMode
        DEVICE_CAPABILITIES -> Icons.Rounded.DeveloperBoard
        else -> null
    }
    if (vector != null) return rememberVectorPainter(vector)
    return painterResource(
        when (this) {
            LYRICS -> R.drawable.player_lyrics_24
            SING -> R.drawable.symbol_mic_24
            ENDLESS -> R.drawable.symbol_all_inclusive_24
            SONG_TAP -> R.drawable.symbol_mobile_tap_24
            LISTEN_PARTY -> R.drawable.symbol_speaker_group_24
            BEHAVIOR -> R.drawable.symbol_touch_app_24
            LIBRARY -> R.drawable.symbol_library_music_24
            AI_INTEGRATION -> R.drawable.symbol_auto_awesome_24
            BACKUP_RESTORE -> R.drawable.symbol_cloud_upload_24
            else -> R.drawable.symbol_info_24
        }
    )
}

/** The listener and what is theirs: one block that stands out. Above it leads to the accounts, below to the backup. */
@Composable
private fun You(name: String?, dark: Boolean, onAccount: () -> Unit, onBackup: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fill = scheme.settingsStrongFill(dark)
    val badge = BadgeShape.Cookie9.toComposeShape()
    Column(verticalArrangement = Arrangement.spacedBy(SettingsBlock.Gap)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(UpperHalf)
                .background(fill)
                .clickable(role = Role.Button, onClick = onAccount)
                .heightIn(min = 104.dp)
                .padding(start = 18.dp, top = 16.dp, end = 20.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(68.dp).clip(badge).background(scheme.primary), contentAlignment = Alignment.Center) {
                val letter = name?.trim()?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
                if (letter == null) {
                    Icon(painterResource(R.drawable.symbol_person_filled_24), contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(32.dp))
                } else {
                    Text(letter.toString(), style = Letter, color = scheme.onPrimary, modifier = Modifier.clearAndSetSemantics {})
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = name ?: stringResource(R.string.settings_category_accounts_title),
                    style = PageText.section().copy(fontSize = 24.sp, lineHeight = 30.sp),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(if (name == null) R.string.settings_category_accounts_subtitle else R.string.settings_home_connected),
                    style = SettingsText.Line.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = scheme.onSurfaceVariant,
                )
            }
            Icon(painterResource(R.drawable.symbol_arrow_forward_24), contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(22.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(LowerHalf)
                .background(fill)
                .clickable(role = Role.Button, onClick = onBackup)
                .heightIn(min = 60.dp)
                .padding(start = 20.dp, top = 9.dp, end = 20.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_cloud_upload_24), contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_category_backup_title), style = SettingsText.Title, color = scheme.onSurface)
                Text(stringResource(R.string.settings_category_backup_subtitle), style = SettingsText.Line, color = scheme.onSurfaceVariant)
            }
        }
    }
}

private val UpperHalf = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = SettingsBlock.Inner, bottomEnd = SettingsBlock.Inner)
private val LowerHalf = RoundedCornerShape(topStart = SettingsBlock.Inner, topEnd = SettingsBlock.Inner, bottomStart = 32.dp, bottomEnd = 32.dp)
private val Letter = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
