package com.theveloper.pixelplay.presentation.model

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhonelinkRing
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.ui.graphics.vector.ImageVector
import com.theveloper.pixelplay.R

/**
 * Declaration order here IS display order in [com.theveloper.pixelplay.presentation.screens.SettingsScreen]
 * (`SettingsCategory.entries` is iterated as-is), with the places the screen sets by hand:
 * Accounts (not a category) goes first, ABOUT closes the everyday list, and DEVELOPER /
 * DEVICE_CAPABILITIES only show once Developer mode is on, under its switch at the very end.
 * EQUALIZER sits right after PLAYBACK since it's really a Playback sub-feature, not an
 * unrelated sibling.
 *
 * BEHAVIOR (now "Gestures & haptics") and LIBRARY (now "Library & storage") keep their ids and
 * string keys, so old routes and every translation still resolve; only the English text changed.
 */
enum class SettingsCategory(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
    val icon: ImageVector? = null,
    val iconRes: Int? = null
) {
    APPEARANCE(
        id = "appearance",
        titleRes = R.string.settings_category_appearance_title,
        subtitleRes = R.string.settings_category_appearance_subtitle,
        icon = Icons.Rounded.Palette
    ),
    PLAYBACK(
        id = "playback",
        titleRes = R.string.settings_category_playback_title,
        subtitleRes = R.string.settings_category_playback_subtitle,
        icon = Icons.Rounded.MusicNote // Using MusicNote again or maybe PlayCircle if available
    ),
    EQUALIZER(
        id = "equalizer",
        titleRes = R.string.settings_category_equalizer_title,
        subtitleRes = R.string.settings_category_equalizer_subtitle,
        icon = Icons.Rounded.GraphicEq
    ),
    LYRICS(
        id = "lyrics",
        titleRes = R.string.settings_category_lyrics_title,
        subtitleRes = R.string.settings_category_lyrics_subtitle,
        iconRes = R.drawable.rounded_lyrics_24
    ),
    SING(
        id = "sing",
        titleRes = R.string.settings_category_sing_title,
        subtitleRes = R.string.settings_category_sing_subtitle,
        icon = Icons.Rounded.Mic
    ),
    ENDLESS(
        id = "endless",
        titleRes = R.string.endless_settings_title,
        subtitleRes = R.string.endless_settings_subtitle,
        icon = Icons.Rounded.AllInclusive
    ),
    SONG_TAP(
        id = "song_tap",
        titleRes = R.string.settings_category_song_tap_title,
        subtitleRes = R.string.settings_category_song_tap_subtitle,
        icon = Icons.Rounded.PhonelinkRing
    ),
    LISTEN_PARTY(
        id = "listen_party",
        titleRes = R.string.settings_category_listen_party_title,
        subtitleRes = R.string.settings_category_listen_party_subtitle,
        icon = Icons.Rounded.SpeakerGroup
    ),
    BEHAVIOR(
        id = "behavior",
        titleRes = R.string.settings_category_behavior_title,
        subtitleRes = R.string.settings_category_behavior_subtitle,
        iconRes = R.drawable.rounded_touch_app_24
    ),
    LIBRARY(
        id = "library",
        titleRes = R.string.settings_category_music_management_title,
        subtitleRes = R.string.settings_category_music_management_subtitle,
        icon = Icons.Rounded.LibraryMusic
    ),
    AI_INTEGRATION(
        id = "ai",
        titleRes = R.string.settings_category_ai_title,
        subtitleRes = R.string.settings_category_ai_subtitle,
        iconRes = R.drawable.gemini_ai
    ),
    BACKUP_RESTORE(
        id = "backup_restore",
        titleRes = R.string.settings_category_backup_title,
        subtitleRes = R.string.settings_category_backup_subtitle,
        iconRes = R.drawable.rounded_upload_file_24
    ),
    DEVELOPER(
        id = "developer",
        titleRes = R.string.settings_category_developer_title,
        subtitleRes = R.string.settings_category_developer_subtitle,
        icon = Icons.Rounded.DeveloperMode
    ),
    DEVICE_CAPABILITIES(
        id = "device_capabilities",
        titleRes = R.string.settings_category_device_capabilities_title,
        subtitleRes = R.string.settings_category_device_capabilities_subtitle,
        icon = Icons.Rounded.DeveloperBoard // Placeholder, maybe Memory or SettingsInputComponent
    ),
    ABOUT(
        id = "about",
        titleRes = R.string.settings_category_about_title,
        subtitleRes = R.string.settings_category_about_subtitle,
        icon = Icons.Rounded.Info
    );

    companion object {
        fun fromId(id: String): SettingsCategory? = entries.find { it.id == id }
    }
}
