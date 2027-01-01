package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.worker.SyncProgress
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme

/*
 * The library is being read again. The progress is a State that is only read down here: it changes with
 * every file, and the page must not be composed for that.
 */

/** Over the lists, when they are there already: what is being done, and a thin line. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SyncNews(visible: Boolean, progress: @Composable () -> State<SyncProgress>, colors: PageColors) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(200), shrinkTowards = Alignment.Top) + fadeOut(tween(160)),
    ) {
        val now by progress()
        Column(Modifier.fillMaxWidth().padding(start = LibraryTileSide, top = 8.dp, end = LibraryTileSide), Arrangement.spacedBy(6.dp)) {
            BasicText(phaseText(now), style = PageText.RowSmall, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PageTheme(colors) { LinearWavyProgressIndicator(Modifier.fillMaxWidth().height(4.dp), trackColor = MaterialTheme.colorScheme.secondaryContainer) }
        }
    }
}

/** In place of the lists while the library is read for the very first time. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FirstReading(progress: @Composable () -> State<SyncProgress>, colors: PageColors, bars: Dp) {
    val now by progress()
    Box(Modifier.fillMaxSize().padding(bottom = bars), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 320.dp).padding(horizontal = 32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            PageTheme(colors) { LoadingIndicator(Modifier.size(64.dp)) }
            val counts = now.isRunning && now.hasProgress
            BasicText(if (counts) phaseText(now) else stringResource(R.string.library_syncing), style = PageText.RowTitle, color = colors.title)
            if (counts) {
                PageTheme(colors) {
                    LinearWavyProgressIndicator(
                        progress = { now.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        trackColor = MaterialTheme.colorScheme.secondaryContainer,
                    )
                }
                if (now.totalCount > 0) {
                    BasicText(stringResource(R.string.library_sync_files_progress, now.currentCount, now.totalCount), style = PageText.RowSecond, color = colors.quiet)
                }
            }
        }
    }
}

@Composable
private fun phaseText(progress: SyncProgress): String = stringResource(
    when (progress.phase) {
        SyncProgress.SyncPhase.FETCHING_MEDIASTORE -> R.string.library_sync_scanning
        SyncProgress.SyncPhase.PROCESSING_FILES, SyncProgress.SyncPhase.SAVING_TO_DATABASE -> R.string.library_sync_processing
        SyncProgress.SyncPhase.SCANNING_LRC -> R.string.library_sync_lyrics
        SyncProgress.SyncPhase.CLEANING_CACHE -> R.string.library_sync_cache
        SyncProgress.SyncPhase.SYNCING_CLOUD -> R.string.library_sync_cloud
        else -> R.string.library_sync_in_progress
    }
)
