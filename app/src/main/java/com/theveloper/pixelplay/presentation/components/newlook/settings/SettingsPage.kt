package com.theveloper.pixelplay.presentation.components.newlook.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.PlayerSchemeMaterialTheme
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel

/** The settings wear the song that plays, or the newest album like the library. Without either they have the app's own colours. */
@Composable
internal fun rememberSettingsCover(playerViewModel: PlayerViewModel): CoverPage {
    val player by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val newest by playerViewModel.newestAlbumCover.collectAsStateWithLifecycle(initialValue = null)
    val themes = playerViewModel.themeStateHolder
    return rememberCoverPage(player.currentSong?.albumArtUriString?.takeIf { it.isNotBlank() } ?: newest, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
}

/** Material's own parts and all rows in the colours of a settings page. */
@Composable
internal fun SettingsTheme(colors: PageColors, content: @Composable () -> Unit) {
    val target = colors.target
    val scheme = remember(target, colors.dark) { target.forSettings(colors.dark) }
    PlayerSchemeMaterialTheme(scheme = { scheme }, content = content)
}

/**
 * A page of the settings: back, its name, and blocks of rows that scroll away under both. The head stands still.
 *
 * @param beside stands at the end of the head.
 * @param name stands in place of the name (the search field).
 */
@Composable
internal fun SettingsPage(
    title: String,
    cover: CoverPage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    beside: (@Composable () -> Unit)? = null,
    name: (@Composable (Modifier) -> Unit)? = null,
    rows: LazyListScope.() -> Unit,
) {
    val colors = cover.colors
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    val top = insets.calculateTopPadding() + PageTopGap + HeadHeight
    val topPx = with(LocalDensity.current) { top.roundToPx() }
    val bars = MiniPlayerHeight + insets.calculateBottomPadding() + BarGap
    SettingsTheme(colors) {
        Box(modifier.fillMaxSize()) {
            PageGroundFill(cover.ground, Modifier.fillMaxSize())
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().padding(top = top),
                contentPadding = PaddingValues(start = PageSide + start, top = TopFade, end = PageSide + end, bottom = listBottom(bars)),
                content = rows,
            )
            PageEdgesOverBars(cover.ground, { topPx }, TopFade, bars, Modifier.fillMaxSize())
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = PageSide + start, top = insets.calculateTopPadding() + PageTopGap, end = PageSide + end)
                    .height(HeadHeight),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PageButton(R.drawable.symbol_arrow_back_24, stringResource(R.string.common_back), onBack, colors)
                if (name != null) {
                    name(Modifier.weight(1f))
                } else {
                    BasicText(
                        text = title,
                        style = PageText.name(),
                        color = colors.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // The names are longer in other languages.
                        autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 32.sp, stepSize = 1.sp),
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                }
                beside?.invoke()
            }
        }
    }
}

private val HeadHeight = 48.dp
private val TopFade = 18.dp

/** Between the mini player and the system bar. */
private val BarGap = 16.dp
