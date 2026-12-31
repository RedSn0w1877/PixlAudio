package com.theveloper.pixelplay.presentation.screens.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.FolderSource
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.presentation.components.LibrarySheetToggleCard
import com.theveloper.pixelplay.presentation.components.LibrarySortBottomSheet
import com.theveloper.pixelplay.presentation.components.ToggleSegmentButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme

/** How the albums are shown. */
internal enum class AlbumView { GRID, LIST, COVER_FLOW }

/** Everything a tab can be set to, and the few things that are used too seldom to have a button on the page. */
@Immutable
internal class LibraryOptions(
    val orders: List<SortOption>,
    val order: SortOption,
    val onOrder: (SortOption) -> Unit,
    val albumView: AlbumView = AlbumView.GRID,
    val onAlbumView: (AlbumView) -> Unit = {},
    /** Only songs that have an instrumental version. */
    val instrumentalOnly: Boolean = false,
    val onInstrumentalOnly: () -> Unit = {},
    val foldersAsPlaylists: Boolean = false,
    val onFoldersAsPlaylists: (Boolean) -> Unit = {},
    val folderSource: FolderSource = FolderSource.INTERNAL,
    val hasSdCard: Boolean = false,
    val onFolderSource: (FolderSource) -> Unit = {},
    /** Scrolls to the song that plays. Null when none plays, or this tab does not have it. */
    val onGoToPlaying: (() -> Unit)? = null,
    /** A surprise from this tab: an album, an artist. */
    val onRandom: () -> Unit = {},
)

/** The sheet behind the line under the slider: order, view, filters, and a few things to do. */
@Composable
internal fun LibraryOptionsSheet(tab: LibraryTabId, options: LibraryOptions, onDismiss: () -> Unit, colors: PageColors) {
    fun andClose(action: () -> Unit): () -> Unit = {
        action()
        onDismiss()
    }
    PageTheme(colors) {
        LibrarySortBottomSheet(
            title = stringResource(R.string.library_sort_by_title),
            options = options.orders,
            selectedOption = options.order,
            onDismiss = onDismiss,
            onOptionSelected = { andClose { options.onOrder(it) }() },
            onDirectionToggle = options.onOrder,
            showViewToggle = tab == LibraryTabId.FOLDERS,
            viewSectionTitle = stringResource(R.string.library_sort_section_view),
            viewToggleLabel = stringResource(R.string.library_sort_toggle_playlist_view),
            viewToggleChecked = options.foldersAsPlaylists,
            onViewToggleChange = options.onFoldersAsPlaylists,
            viewToggleContent = if (tab != LibraryTabId.ALBUMS) null else {
                {
                    Choices(
                        AlbumView.entries.map { view ->
                            val words = when (view) {
                                AlbumView.GRID -> R.string.library_view_mode_grid
                                AlbumView.LIST -> R.string.library_view_mode_list
                                AlbumView.COVER_FLOW -> R.string.library_view_mode_cover_flow
                            }
                            OneChoice(stringResource(words), options.albumView == view) { options.onAlbumView(view) }
                        }
                    )
                }
            },
            sourceToggleContent = if (tab != LibraryTabId.FOLDERS) null else {
                {
                    Choices(
                        listOf(
                            OneChoice(stringResource(R.string.library_storage_internal), options.folderSource == FolderSource.INTERNAL) {
                                options.onFolderSource(FolderSource.INTERNAL)
                            },
                            OneChoice(stringResource(R.string.library_storage_sd_card), options.folderSource == FolderSource.SD_CARD, options.hasSdCard) {
                                options.onFolderSource(FolderSource.SD_CARD)
                            },
                        )
                    )
                    if (!options.hasSdCard) {
                        Text(
                            text = stringResource(R.string.library_storage_sd_card_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
                        )
                    }
                }
            },
            extraContent = {
                if (tab == LibraryTabId.SONGS) {
                    LibrarySheetToggleCard(
                        label = stringResource(R.string.library_instrumentalized_filter_off),
                        checked = options.instrumentalOnly,
                        boxBackgroundColor = if (options.instrumentalOnly) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerLow,
                        boxCornerRadius = 20.dp,
                        onCheckedChange = { options.onInstrumentalOnly() },
                    )
                }
                if (options.onGoToPlaying != null) {
                    OptionRow(R.drawable.symbol_my_location_24, stringResource(R.string.library_cd_locate_current_song), andClose(options.onGoToPlaying))
                }
                if (tab == LibraryTabId.ALBUMS || tab == LibraryTabId.ARTISTS) {
                    val words = if (tab == LibraryTabId.ALBUMS) R.string.library_action_random_album else R.string.library_action_random_artist
                    OptionRow(R.drawable.symbol_shuffle_24, stringResource(words), andClose(options.onRandom))
                }
            },
        )
    }
}

private class OneChoice(val words: String, val on: Boolean, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable
private fun Choices(choices: List<OneChoice>) {
    Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(8.dp)) {
        for (choice in choices) {
            ToggleSegmentButton(
                modifier = Modifier.weight(1f).alpha(if (choice.enabled) 1f else 0.5f),
                active = choice.on,
                enabled = choice.enabled,
                activeColor = MaterialTheme.colorScheme.primary,
                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                activeCornerRadius = 32.dp,
                onClick = choice.onClick,
                text = choice.words,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OptionRow(@DrawableRes icon: Int, words: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(words, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
