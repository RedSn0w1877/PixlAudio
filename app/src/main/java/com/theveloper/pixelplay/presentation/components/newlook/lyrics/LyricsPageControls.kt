package com.theveloper.pixelplay.presentation.components.newlook.lyrics

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberJolt
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerProgressBar
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerProgressState
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.playIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.components.player.newlook.switchState
import com.theveloper.pixelplay.presentation.viewmodel.SingPhase
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import kotlin.math.roundToInt

// Exactly as drawn: `mockups/lyrics2_page.py`.
private val ControlsSide = 24.dp
private val ControlsGap = 14.dp
private val PlayWidth = 84.dp
private val PlayHeight = 56.dp
private val SwitchHeight = 52.dp
private val SwitchGap = 2.dp
private val TimingHeight = 48.dp

/** Under the switches, over the system's own bar. */
internal val LyricsControlsBottom = 14.dp

/** On a wide screen they stay together in the middle. */
private val MostControlsWidth = 560.dp

/** The corners of play and pause: a pill while paused. */
private const val PAUSED_CORNER = 28f
private const val PLAYING_CORNER = 20f
private const val PRESSED_CORNER = 14f

/** What the Translate switch shows. */
@Immutable
internal data class LyricsTranslate(
    /** The translations are to be seen. */
    val on: Boolean = false,
    /** There are lines in time to translate. Without them it is faint, and a tap says why. */
    val available: Boolean = true,
    val busy: Boolean = false,
    val hasRomanization: Boolean = false,
    val showsRomanization: Boolean = true,
)

/** What the buttons under the lyrics do. */
@Immutable
internal class LyricsControlActions(
    val onPlayPause: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onTranslate: () -> Unit,
    val onTranslateWithAi: () -> Unit,
    val onRomanization: (Boolean) -> Unit,
    val onSing: () -> Unit,
    val onTiming: (Int) -> Unit,
)

/**
 * The buttons under the lyrics: play or pause beside the song's line, and the switches as icons only. The
 * timing of the lines stands over them while it is being set.
 *
 * @param translateMenu what the Translate switch becomes when it is held.
 * @param timing how much the lines are moved, in ms; null while that is not being set.
 */
@Composable
internal fun LyricsPageControls(
    colors: PageColors,
    isPlaying: Boolean,
    progress: PlayerProgressState,
    hasLyrics: Boolean,
    translate: LyricsTranslate,
    translateMenu: ButtonWindow,
    sing: SingUi,
    timing: Int?,
    actions: LyricsControlActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.widthIn(max = MostControlsWidth + ControlsSide * 2).fillMaxWidth().padding(horizontal = ControlsSide)) {
        // The last one stays readable while the row leaves.
        val shownTiming = remember { intArrayOf(0) }
        if (timing != null) shownTiming[0] = timing
        AnimatedVisibility(timing != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LyricsTiming(shownTiming[0], actions.onTiming, colors, Modifier.padding(bottom = ControlsGap))
        }
        Row(Modifier.fillMaxWidth().height(PlayHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PlayPause(isPlaying, actions.onPlayPause, colors)
            PlayerProgressBar(progress, colors.scheme, stringResource(R.string.player_cd_position), actions.onSeek, Modifier.weight(1f))
        }
        Spacer(Modifier.height(ControlsGap))
        Row(Modifier.fillMaxWidth().height(SwitchHeight), horizontalArrangement = Arrangement.spacedBy(SwitchGap)) {
            TranslateSwitch(translate, translateMenu, hasLyrics, actions, colors)
            SingSwitch(sing, hasLyrics, actions.onSing, colors)
        }
    }
}

@Composable
private fun PlayPause(isPlaying: Boolean, onClick: () -> Unit, colors: PageColors) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val playing = animateFloatAsState(if (isPlaying) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "play corner")
    PressButton(
        press = press,
        onClick = onClick,
        container = { colors.accent() },
        contentColor = colors.onAccent,
        shape = { corners.get(PushRowMath.mix(PushRowMath.mix(PAUSED_CORNER, PLAYING_CORNER, playing.value), PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp) },
        name = stringResource(if (isPlaying) R.string.common_pause else R.string.common_play),
        jolt = rememberJolt(),
        modifier = Modifier.size(PlayWidth, PlayHeight),
    ) {
        Icon(movingIcon(playIcon(isPlaying)), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(32.dp))
    }
}

/** A tap shows or hides the translation, or makes one. Held, it becomes the menu with its other ways. */
@Composable
private fun RowScope.TranslateSwitch(translate: LyricsTranslate, menu: ButtonWindow, hasLyrics: Boolean, actions: LyricsControlActions, colors: PageColors) {
    val more = stringResource(R.string.lyrics_translate_more_options)
    LyricsSwitch(
        place = ConnectedPlace.FIRST,
        on = translate.on,
        icon = R.drawable.symbol_translate_24,
        name = stringResource(R.string.lyrics_translate),
        state = stringResource(
            when {
                translate.busy -> R.string.lyrics_translating
                translate.on -> R.string.lyrics_translate_state_shown
                else -> R.string.lyrics_translate_state_hidden
            }
        ),
        onClick = actions.onTranslate,
        colors = colors,
        words = if (translate.busy) stringResource(R.string.lyrics_translating) else null,
        enabled = hasLyrics,
        faint = !translate.available,
        opens = menu,
        onLongClick = menu::open,
        onLongClickLabel = more,
    )
    PageMenu(menu, more, colors) {
        Item(R.drawable.symbol_auto_awesome_24, stringResource(R.string.lyrics_translate_via_ai), actions.onTranslateWithAi)
        if (translate.hasRomanization) Item(
            R.drawable.symbol_abc_24,
            stringResource(R.string.lyrics_controls_show_romanization),
            { actions.onRomanization(!translate.showsRomanization) },
            second = stringResource(switchState(translate.showsRomanization)),
        )
    }
}

/** The voice off and on. The first time that takes a while: then it says so, and fills up. */
@Composable
private fun RowScope.SingSwitch(sing: SingUi, hasLyrics: Boolean, onClick: () -> Unit, colors: PageColors) {
    val share = sing.progress
    // It answers the tap at once: the two versions are brought together first, and that takes a second.
    val on = sing.active || sing.phase == SingPhase.SWITCHING
    val words = when {
        on -> null
        sing.phase == SingPhase.CLOUD_WIFI -> stringResource(R.string.lyrics_sing_waiting_wifi)
        sing.phase == SingPhase.CLOUD -> stringResource(R.string.lyrics_sing_preparing)
        sing.rendering && share != null -> stringResource(R.string.lyrics_sing_removing, (share * 100f).roundToInt())
        sing.rendering -> stringResource(R.string.lyrics_sing_removing_queued)
        else -> null
    }
    val done by rememberUpdatedState(share ?: 0f)
    LyricsSwitch(
        place = ConnectedPlace.LAST,
        on = on,
        icon = if (on) R.drawable.symbol_mic_off_24 else R.drawable.symbol_mic_24,
        name = stringResource(R.string.lyrics_sing),
        state = words ?: stringResource(if (on) R.string.lyrics_sing_vocals_off else R.string.lyrics_sing_vocals_on),
        onClick = onClick,
        colors = colors,
        words = words,
        done = if (sing.rendering) ({ done }) else null,
        enabled = hasLyrics && sing.enabled,
    )
}

/**
 * One switch of a connected row: an icon, which turns the button into a pill in the page's main colour when it
 * is on. [words] come beside it only while there is something to tell.
 *
 * @param done how far what it was tapped for is, 0 to 1: the button fills up. Read while drawing.
 * @param faint it does nothing now, but a tap says why.
 * @param off the fill of one that is off.
 */
@Composable
internal fun RowScope.LyricsSwitch(
    place: ConnectedPlace,
    on: Boolean,
    @DrawableRes icon: Int,
    name: String,
    state: String,
    onClick: () -> Unit,
    colors: PageColors,
    words: String? = null,
    done: (() -> Float)? = null,
    enabled: Boolean = true,
    faint: Boolean = false,
    off: ColorProducer = colors.box,
    opens: ButtonWindow? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val press = rememberButtonPress()
    // Read while drawing: switching repaints the button and lays nothing out again.
    val opened = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "switch")
    val strength = if (enabled && !faint) 1f else 0.42f
    val container = remember(colors, off) { { lerp(off(), colors.accent(), opened.value.coerceIn(0f, 1f)) } }
    val ink = remember(colors, strength) {
        ColorProducer { lerp(colors.onBox(), colors.onAccent(), opened.value.coerceIn(0f, 1f)).let { if (strength < 1f) it.copy(alpha = it.alpha * strength) else it } }
    }
    val shapes = remember(place) { ConnectedShapes(place, SwitchHeight.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = container,
        contentColor = ink,
        shape = { shapes.at(opened.value, press.amount) },
        name = name,
        state = state,
        enabled = enabled,
        opens = opens,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        modifier = Modifier.weight(1f).fillMaxHeight(),
    ) {
        if (done != null) Spacer(
            Modifier.matchParentSize().drawBehind {
                val wide = size.width * done().coerceIn(0f, 1f)
                val from = if (layoutDirection == LayoutDirection.Rtl) size.width - wide else 0f
                drawRect(colors.accent(), Offset(from, 0f), Size(wide, size.height), alpha = 0.36f)
            }
        )
        Row(
            // The button itself says its name and state.
            modifier = Modifier.padding(horizontal = 12.dp).clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(movingIcon(icon), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp))
            if (words != null) BasicText(
                text = words,
                style = PageText.SmallTitle,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** Moves all lines earlier or later. The middle one says by how much, and sets it back. */
@Composable
private fun LyricsTiming(offsetMs: Int, onChange: (Int) -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(TimingHeight), horizontalArrangement = Arrangement.spacedBy(SwitchGap)) {
        TimingStep(ConnectedPlace.FIRST, stringResource(R.string.lyrics_offset_minus_half), colors) { onChange(offsetMs - 500) }
        TimingStep(ConnectedPlace.MIDDLE, stringResource(R.string.lyrics_offset_minus_point_one), colors) { onChange(offsetMs - 100) }
        TimingStep(
            place = ConnectedPlace.MIDDLE,
            words = if (offsetMs == 0) stringResource(R.string.lyrics_offset_zero) else stringResource(R.string.lyrics_offset_seconds_fmt, offsetMs / 1000f),
            colors = colors,
            weight = 1.3f,
            on = offsetMs != 0,
            enabled = offsetMs != 0,
        ) { onChange(0) }
        TimingStep(ConnectedPlace.MIDDLE, stringResource(R.string.lyrics_offset_plus_point_one), colors) { onChange(offsetMs + 100) }
        TimingStep(ConnectedPlace.LAST, stringResource(R.string.lyrics_offset_plus_half), colors) { onChange(offsetMs + 500) }
    }
}

@Composable
private fun RowScope.TimingStep(
    place: ConnectedPlace,
    words: String,
    colors: PageColors,
    weight: Float = 1f,
    on: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val press = rememberButtonPress()
    val opened = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "timing")
    val container = remember(colors) { { lerp(colors.box(), colors.accent(), opened.value.coerceIn(0f, 1f)) } }
    val ink = remember(colors) { ColorProducer { lerp(colors.onBox(), colors.onAccent(), opened.value.coerceIn(0f, 1f)) } }
    val shapes = remember(place) { ConnectedShapes(place, TimingHeight.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = container,
        contentColor = ink,
        shape = { shapes.at(opened.value, press.amount) },
        enabled = enabled,
        modifier = Modifier.weight(weight).fillMaxHeight(),
    ) {
        BasicText(
            text = words,
            style = TimingWords,
            color = ink,
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

private val TimingWords = PageText.RowNumber.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
