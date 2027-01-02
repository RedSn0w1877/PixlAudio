package com.theveloper.pixelplay.presentation.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsBlock
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsText
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.model.SettingsCategory.APPEARANCE
import com.theveloper.pixelplay.presentation.model.SettingsCategory.BACKUP_RESTORE
import com.theveloper.pixelplay.presentation.model.SettingsCategory.BEHAVIOR
import com.theveloper.pixelplay.presentation.model.SettingsCategory.AI_INTEGRATION
import com.theveloper.pixelplay.presentation.model.SettingsCategory.ENDLESS
import com.theveloper.pixelplay.presentation.model.SettingsCategory.LIBRARY
import com.theveloper.pixelplay.presentation.model.SettingsCategory.LYRICS
import com.theveloper.pixelplay.presentation.model.SettingsCategory.PLAYBACK
import com.theveloper.pixelplay.presentation.model.SettingsCategory.SING
import com.theveloper.pixelplay.presentation.model.SettingsCategory.SONG_TAP
import java.text.Normalizer

/** One setting and the page it is on. [lineRes] is searched too, so "battery" finds what saves it. */
@Immutable
internal class SettingsEntry(@StringRes val nameRes: Int, val page: SettingsCategory, @StringRes val lineRes: Int? = null, val developerOnly: Boolean = false)

/** What the search knows beside the pages themselves. SettingsSearchTest checks that every one of them is really on its page. */
internal val SettingsEntries = listOf(
    SettingsEntry(R.string.settings_between_songs_title, PLAYBACK, R.string.settings_between_songs_subtitle),
    SettingsEntry(R.string.settings_persistent_shuffle_title, PLAYBACK, R.string.settings_persistent_shuffle_subtitle),
    SettingsEntry(R.string.settings_show_queue_history_title, PLAYBACK, R.string.settings_show_queue_history_subtitle),
    SettingsEntry(R.string.settings_audio_quality_title, PLAYBACK, R.string.settings_audio_quality_subtitle),
    SettingsEntry(R.string.settings_headphones_resume_title, PLAYBACK, R.string.settings_headphones_resume_subtitle),
    SettingsEntry(R.string.settings_pause_on_volume_zero, PLAYBACK, R.string.settings_pause_on_volume_zero_desc),
    SettingsEntry(R.string.settings_cast_autoplay_title, PLAYBACK),
    SettingsEntry(R.string.settings_keep_playing_title, PLAYBACK),
    SettingsEntry(R.string.settings_battery_optimization_title, PLAYBACK, R.string.settings_battery_optimization_subtitle),
    SettingsEntry(R.string.settings_replaygain_enable_title, PLAYBACK, R.string.settings_replaygain_enable_subtitle, developerOnly = true),
    SettingsEntry(R.string.settings_hifi_mode_title, PLAYBACK, developerOnly = true),
    SettingsEntry(R.string.settings_immersive_lyrics_title, LYRICS, R.string.settings_immersive_lyrics_subtitle),
    SettingsEntry(R.string.settings_exp_lyrics_blur_title, LYRICS, R.string.settings_exp_lyrics_blur_subtitle),
    SettingsEntry(R.string.settings_sing_auto_title, SING, R.string.settings_sing_auto_subtitle),
    SettingsEntry(R.string.endless_settings_host_notes, ENDLESS, R.string.endless_settings_host_notes_summary),
    SettingsEntry(R.string.endless_settings_spoken, ENDLESS, R.string.endless_settings_spoken_summary),
    SettingsEntry(R.string.songtap_allow_title, SONG_TAP, R.string.songtap_allow_subtitle),
    SettingsEntry(R.string.songtap_name_title, SONG_TAP),
    SettingsEntry(R.string.settings_app_language_title, APPEARANCE),
    SettingsEntry(R.string.settings_app_theme_title, APPEARANCE),
    SettingsEntry(R.string.settings_player_theme_title, APPEARANCE),
    SettingsEntry(R.string.settings_player_ambient_effects_title, APPEARANCE),
    SettingsEntry(R.string.settings_animated_covers_title, APPEARANCE),
    SettingsEntry(R.string.settings_album_art_palette_title, APPEARANCE),
    SettingsEntry(R.string.settings_disable_blur_all_over_title, APPEARANCE, R.string.settings_disable_blur_all_over_subtitle),
    SettingsEntry(R.string.settings_show_scrollbar_title, APPEARANCE, R.string.settings_show_scrollbar_subtitle),
    SettingsEntry(R.string.settings_default_tab_title, APPEARANCE),
    SettingsEntry(R.string.settings_navbar_style_title, APPEARANCE),
    SettingsEntry(R.string.settings_haptic_feedback_title, BEHAVIOR, R.string.settings_haptic_feedback_subtitle),
    SettingsEntry(R.string.settings_music_haptics_title, BEHAVIOR),
    SettingsEntry(R.string.settings_blocked_artists_title, LIBRARY),
    SettingsEntry(R.string.settings_storage_title, LIBRARY),
    SettingsEntry(R.string.settings_system_prompt_title, AI_INTEGRATION, R.string.settings_system_prompt_subtitle),
    SettingsEntry(R.string.settings_cloud_ai_switch_title, AI_INTEGRATION),
    SettingsEntry(R.string.settings_export_backup_title, BACKUP_RESTORE),
    SettingsEntry(R.string.settings_import_backup_title, BACKUP_RESTORE, R.string.settings_import_backup_subtitle),
)

/** Something that was found: a page, or a setting on it. */
@Immutable
internal data class SettingsFound(val name: String, val page: SettingsCategory, val isPage: Boolean)

internal object SettingsSearch {
    private val Marks = Regex("\\p{Mn}+")

    /** Small letters without accents, so "lautstarke" finds "Lautstärke". */
    fun plain(text: String): String = Marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")

    /**
     * All of the typed words have to be there, each at the beginning of a word. What has them in its name comes before
     * what only has them in the line under it, and a page before its settings.
     */
    fun find(words: String, pages: List<SettingsCategory>, entries: List<SettingsEntry>, text: (Int) -> String): List<SettingsFound> {
        val wanted = plain(words).split(' ').filter { it.isNotBlank() }
        if (wanted.isEmpty()) return emptyList()
        fun has(text: String): Boolean {
            val parts = plain(text).split(' ', '-', '/', '(', '"')
            return wanted.all { word -> parts.any { it.startsWith(word) } }
        }
        val byName = ArrayList<SettingsFound>()
        val byLine = ArrayList<SettingsFound>()
        for (page in pages) {
            val name = text(page.titleRes)
            val found = SettingsFound(name, page, isPage = true)
            if (has(name)) byName += found else if (has(text(page.subtitleRes))) byLine += found
        }
        for (entry in entries) {
            val name = text(entry.nameRes)
            val found = SettingsFound(name, entry.page, isPage = false)
            if (has(name)) byName += found else if (entry.lineRes?.let { has(text(it)) } == true) byLine += found
        }
        return byName + byLine
    }
}

/** What the typed words find. */
@Composable
internal fun rememberSettingsFound(words: String, developerMode: Boolean): List<SettingsFound> {
    val resources = LocalResources.current
    return remember(words, developerMode, resources) {
        val pages = SettingsCategory.entries.filter { developerMode || it !in DeveloperRows }
        SettingsSearch.find(words, pages, SettingsEntries.filter { developerMode || !it.developerOnly }) { resources.getString(it) }
    }
}

internal fun LazyListScope.settingsFound(words: String, found: List<SettingsFound>, onOpen: (SettingsCategory) -> Unit) {
    if (words.isBlank()) return
    if (found.isEmpty()) {
        item(key = "nothing", contentType = "nothing") {
            Text(
                text = stringResource(R.string.settings_search_nothing, words.trim()),
                style = SettingsText.Title,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
            )
        }
        return
    }
    found.forEachIndexed { i, one ->
        item(key = "${one.page.id}/${one.name}", contentType = "row") {
            SettingsCategoryRow(
                category = one.page,
                title = one.name,
                line = stringResource(if (one.isPage) one.page.subtitleRes else one.page.titleRes),
                shape = SettingsBlock.shape(i, found.size),
                modifier = if (i == 0) Modifier else Modifier.padding(top = SettingsBlock.Gap),
                onOpen = onOpen,
            )
        }
    }
}

/** Stands where the page's name was, and asks for the keyboard as soon as it is there. */
@Composable
internal fun SettingsSearchField(words: String, onWords: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    val name = stringResource(R.string.settings_search)
    BasicTextField(
        value = words,
        onValueChange = onWords,
        singleLine = true,
        textStyle = PageText.Field.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = modifier.focusRequester(focus).semantics { contentDescription = name },
    ) { field ->
        Row(
            modifier = Modifier.height(48.dp).clip(CircleShape).background(scheme.surfaceContainer).padding(start = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (words.isEmpty()) Text(name, style = PageText.FieldHint, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (words.isNotEmpty()) IconButton(onClick = { onWords("") }) {
                Icon(painterResource(R.drawable.symbol_close_24), stringResource(R.string.search_cd_clear_search_query), tint = scheme.onSurface, modifier = Modifier.size(22.dp))
            } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_search_24), contentDescription = null, tint = scheme.onSurfaceVariant)
            }
        }
    }
}
