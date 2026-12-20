package io.github.gladtbam.koi.feature.library

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val FilterPanelWidth = 400.dp

/**
 * 右侧的筛选面板：看没看过、收藏和类型。选了马上生效，面板不收起，几项可以接着选；返回键收起。
 * 焦点留在面板里，不会移到后面的网格上。
 */
@Composable
internal fun FilterPanel(
    kind: BrowseKind,
    filter: BrowseFilter,
    genres: List<Genre>?,
    onSelectPlayed: (PlayedFilter) -> Unit,
    onSelectFavoritesOnly: (Boolean) -> Unit,
    onSelectGenre: (String?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(FilterPanelWidth)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onPreviewKeyEvent { event ->
                // 焦点在一组控件里时，Compose 把返回键当作“焦点移出这一组”，外面的 BackHandler 收不到，在这里接住
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onClose()
                true
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "played-title") { PanelTitle(stringResource(R.string.library_filter_played)) }
        items(PlayedFilter.entries, key = { "played/${it.name}" }) { played ->
            TrackListItem(
                headline = stringResource(played.label(kind)),
                supporting = null,
                selected = played == filter.played,
                onClick = { onSelectPlayed(played) },
                modifier = if (played == filter.played) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        item(key = "favorites-title") { PanelTitle(stringResource(R.string.library_filter_favorites)) }
        items(listOf(false, true), key = { "favorites/$it" }) { favoritesOnly ->
            TrackListItem(
                headline = stringResource(if (favoritesOnly) R.string.library_filter_favorites_only else R.string.library_filter_all),
                supporting = null,
                selected = favoritesOnly == filter.favoritesOnly,
                onClick = { onSelectFavoritesOnly(favoritesOnly) },
            )
        }
        if (kind.hasGenreFilter) {
            item(key = "genre-title") { PanelTitle(stringResource(R.string.library_filter_genre)) }
            when {
                genres == null -> item(key = "genre-loading") { PanelNote(stringResource(R.string.library_filter_genres_loading)) }
                genres.isEmpty() -> item(key = "genre-empty") { PanelNote(stringResource(R.string.library_filter_genres_empty)) }
                else -> {
                    item(key = "genre-all") {
                        TrackListItem(
                            headline = stringResource(R.string.library_filter_genre_all),
                            supporting = null,
                            selected = filter.genreId == null,
                            onClick = { onSelectGenre(null) },
                        )
                    }
                    items(genres, key = { "genre/${it.id}" }) { genre ->
                        TrackListItem(
                            headline = genre.name,
                            supporting = null,
                            selected = genre.id == filter.genreId,
                            onClick = { onSelectGenre(genre.id) },
                        )
                    }
                }
            }
        }
    }
}

/** 看没看过的选项名。剧集看完所有集才算看过，所以剧集库里说“看完”。 */
@StringRes
internal fun PlayedFilter.label(kind: BrowseKind): Int {
    val series = kind == BrowseKind.TV_SHOWS
    return when (this) {
        PlayedFilter.ALL -> R.string.library_filter_all
        PlayedFilter.UNPLAYED -> if (series) R.string.library_filter_unfinished else R.string.library_filter_unplayed
        PlayedFilter.PLAYED -> if (series) R.string.library_filter_finished else R.string.library_filter_played_only
    }
}

@Composable
private fun PanelTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun PanelNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
