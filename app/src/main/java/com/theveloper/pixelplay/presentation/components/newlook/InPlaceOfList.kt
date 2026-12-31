package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress

/**
 * In place of a list: nothing there yet, or something went wrong. An icon on the page's second colour, a
 * line, an explanation, and what can be done about it.
 *
 * @param top and [bottom] what the page has over and under it.
 */
@Composable
internal fun InPlaceOfList(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    colors: PageColors,
    bottom: Dp,
    top: Dp = 0.dp,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().padding(top = top, bottom = bottom), contentAlignment = Alignment.Center) {
        Notice(icon, title, text, colors, Modifier.verticalScroll(rememberScrollState()).padding(vertical = 18.dp), action, onAction)
    }
}

/** What [InPlaceOfList] says. A list with a head over it has no room for the [icon]. */
@Composable
internal fun Notice(
    @DrawableRes icon: Int?,
    title: String,
    text: String,
    colors: PageColors,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier = modifier.padding(horizontal = 40.dp).widthIn(max = 360.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Box(Modifier.padding(bottom = 16.dp).size(72.dp).drawBehind { drawCircle(colors.box()) }, contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(32.dp))
        }
        BasicText(title, style = PageText.PlayingTitle.copy(textAlign = TextAlign.Center), color = colors.title)
        if (text.isNotEmpty()) BasicText(text, Modifier.padding(top = 4.dp), style = PageText.Subtitle.copy(textAlign = TextAlign.Center), color = colors.quiet)
        if (action != null) WordButton(action, onAction, colors, Modifier.padding(top = 20.dp))
    }
}

/** A word on the page's main colour. */
@Composable
internal fun WordButton(text: String, onClick: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    val press = rememberButtonPress()
    val shapes = remember { ConnectedShapes(ConnectedPlace.ALONE, 24f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { colors.accent() },
        contentColor = colors.onAccent,
        shape = { shapes.at(0f, press.amount) },
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        BasicText(text, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = PageText.RowTitle, color = colors.onAccent)
    }
}
