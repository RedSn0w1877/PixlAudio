package com.theveloper.pixelplay.presentation.components.newlook.lyrics

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.lyrics.sync.LyricsTapSync
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.presentation.components.AdaptiveAlertDialog
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonCard
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.CardRow
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerMenuModes
import com.theveloper.pixelplay.presentation.components.player.newlook.cardOff
import com.theveloper.pixelplay.presentation.components.player.newlook.switchState

/** What the menu of the lyrics page shows. Null or false = this song has no such thing. */
@Immutable
internal class LyricsMenu(
    val shuffle: Boolean,
    val shuffleLocked: Boolean,
    val repeatMode: Int,
    val isFavorite: () -> Boolean,
    val hasLyrics: Boolean,
    /** The lines were put in time by the listener. */
    val isOwnTiming: Boolean,
    val hasWordTiming: Boolean,
    /** Whether the row that moves the lines is there; null without lines in time. */
    val timing: Boolean?,
    val translation: Boolean?,
    val romanization: Boolean?,
    /** The buttons stay this once; null where they never go. */
    val buttonsStay: Boolean?,
    /** "left", "center" or "right". */
    val alignment: String,
    val isDeveloper: Boolean,
)

@Immutable
internal class LyricsMenuActions(
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    val onLike: () -> Unit,
    /** Null without a song, or while it plays somewhere else. */
    val onSyncYourself: (() -> Unit)?,
    val onTiming: () -> Unit,
    val onTranslation: (Boolean) -> Unit,
    val onRomanization: (Boolean) -> Unit,
    val onButtonsStay: (Boolean) -> Unit,
    val onAlign: (String) -> Unit,
    val onTranslateWithAi: () -> Unit,
    val onSave: () -> Unit,
    val onReset: () -> Unit,
    val onDetails: () -> Unit,
)

/**
 * The menu of the lyrics page, as the card its three dots become. What is done once closes it, switches leave it
 * open. Shuffle and repeat stand at its top, as in the player's menu.
 */
@Composable
internal fun LyricsMenuCard(window: ButtonWindow, menu: LyricsMenu, actions: LyricsMenuActions, colors: PageColors) {
    if (!window.isMade) return
    PageTheme(colors) {
        ButtonCard(window, stringResource(R.string.lyrics_options)) {
            @Composable
            fun Once(@DrawableRes icon: Int, words: String, second: String? = null, onClick: () -> Unit) = CardRow(icon, words, {
                window.close()
                onClick()
            }, second)

            @Composable
            fun Switch(@DrawableRes icon: Int, words: String, on: Boolean, onChange: (Boolean) -> Unit) =
                CardRow(icon, words, { onChange(!on) }, stringResource(switchState(on)))

            val off = cardOff(MaterialTheme.colorScheme.secondaryContainer, dark = true)
            Box(Modifier.padding(bottom = 10.dp)) {
                PlayerMenuModes(menu.shuffle, menu.shuffleLocked, menu.repeatMode, actions.onShuffle, actions.onRepeat, off = off)
            }
            val liked = menu.isFavorite()
            CardRow(
                icon = if (liked) R.drawable.player_favorite_filled_24 else R.drawable.player_favorite_24,
                words = stringResource(if (liked) R.string.song_info_cd_remove_from_favorites else R.string.song_info_cd_add_to_favorites),
                onClick = actions.onLike,
            )
            if (menu.translation != null) Switch(R.drawable.symbol_translate_24, stringResource(R.string.lyrics_controls_show_translations), menu.translation, actions.onTranslation)
            if (menu.romanization != null) Switch(R.drawable.symbol_abc_24, stringResource(R.string.lyrics_controls_show_romanization), menu.romanization, actions.onRomanization)
            if (menu.buttonsStay != null) Switch(R.drawable.symbol_visibility_off_24, stringResource(R.string.lyrics_controls_disable_immersive_once), menu.buttonsStay, actions.onButtonsStay)
            if (menu.timing != null) Once(R.drawable.player_tune_24, stringResource(if (menu.timing) R.string.lyrics_controls_hide_sync else R.string.lyrics_controls_adjust_sync), onClick = actions.onTiming)
            if (actions.onSyncYourself != null) Once(
                R.drawable.symbol_touch_app_24,
                stringResource(if (menu.isOwnTiming) R.string.lyrics_sync_fix_title else R.string.lyrics_sync_yourself_title),
                if (menu.isOwnTiming || menu.hasWordTiming) null else stringResource(R.string.lyrics_sync_yourself_sub),
                actions.onSyncYourself,
            )
            AlignRow(menu.alignment, actions.onAlign, ColorProducer { off }, colors)
            if (menu.hasLyrics) {
                Once(R.drawable.symbol_auto_awesome_24, stringResource(R.string.lyrics_translate_via_ai), onClick = actions.onTranslateWithAi)
                Once(R.drawable.symbol_save_24, stringResource(R.string.lyrics_save_title), onClick = actions.onSave)
            }
            Once(R.drawable.symbol_restart_alt_24, stringResource(R.string.lyrics_reset_imported), onClick = actions.onReset)
            if (menu.isDeveloper) Once(R.drawable.symbol_bug_report_24, stringResource(R.string.lyrics_debug_info), onClick = actions.onDetails)
        }
    }
}

/** Where the lines stand: three switches, of which one is on. */
@Composable
private fun AlignRow(alignment: String, onAlign: (String) -> Unit, off: ColorProducer, colors: PageColors) {
    Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(stringResource(R.string.lyrics_appearance_alignment), Modifier.padding(start = 10.dp), style = PageText.SmallTitle, color = colors.onBox)
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val ways = remember {
                listOf(
                    Triple("left", R.drawable.symbol_format_align_left_24, R.string.lyrics_appearance_align_left),
                    Triple("center", R.drawable.symbol_format_align_center_24, R.string.lyrics_appearance_align_center),
                    Triple("right", R.drawable.symbol_format_align_right_24, R.string.lyrics_appearance_align_right),
                )
            }
            ways.forEachIndexed { i, (way, icon, name) ->
                LyricsSwitch(
                    place = ConnectedPlace.of(i, ways.size),
                    on = alignment == way,
                    icon = icon,
                    name = stringResource(name),
                    state = stringResource(switchState(alignment == way)),
                    onClick = { onAlign(way) },
                    colors = colors,
                    off = off,
                )
            }
        }
    }
}

/** Asks before the lyrics somebody has chosen or put in time are gone. */
@Composable
internal fun LyricsResetDialog(isOwnTiming: Boolean, colors: PageColors, onDismiss: () -> Unit, onReset: () -> Unit) = PageTheme(colors) {
    val message = stringResource(R.string.lyrics_reset_dialog_message)
    AdaptiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lyrics_reset_dialog_title)) },
        text = { Text(if (isOwnTiming) message + "\n\n" + stringResource(R.string.lyrics_reset_also_user) else message) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onReset()
            }) { Text(stringResource(R.string.common_reset), color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    )
}

/** For developers: where the lyrics come from, and how exactly they are in time. */
@Composable
internal fun LyricsDetailsDialog(lyrics: Lyrics?, colors: PageColors, onDismiss: () -> Unit) = PageTheme(colors) {
    AdaptiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lyrics_debug_dialog_title)) },
        text = { Text(remember(lyrics) { lyricsDetails(lyrics) }) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok), maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    )
}

internal fun Lyrics.isTimedByListener(): Boolean = document?.metadata?.source == LyricsTapSync.SOURCE_USER

internal fun lyricsDetails(lyrics: Lyrics?): String {
    if (lyrics == null) return "No lyrics loaded for this song."
    val source = "Source: " + (lyrics.document?.metadata?.source ?: if (lyrics.areFromRemote) "Remote catalog" else "Local file / embedded / cache")
    val synced = lyrics.synced
    if (synced.isNullOrEmpty()) return source + "\n" +
        if (lyrics.plain.isNullOrEmpty()) "No lyrics content at all." else "Plain text only — no timestamps, so no highlighting is possible."
    val withWords = synced.count { !it.words.isNullOrEmpty() }
    return buildString {
        append(source).append("\nSynced lines: ").append(synced.size)
        append("\nWord-synced lines: ").append(withWords).append(" of ").append(synced.size)
        if (withWords == 0) {
            append("\n\nNo word-level timing in this file.")
            append(
                if (lyrics.areFromRemote) " This catalog record has line timing only. Other recordings may include real word timing; resync checks available catalogs again."
                else " This file doesn't include per-word tags."
            )
        }
    }
}
