package io.github.gladtbam.koi.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.canMarkPlayedUpTo
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.seasonName
import io.github.gladtbam.koi.core.ui.spokenToggle

@Composable
internal fun FavoriteButton(
    favorite: Boolean,
    onToggle: () -> Unit,
    focusMemory: FocusMemory,
    isDefault: Boolean = false,
) {
    val state = stringResource(if (favorite) R.string.detail_favorited else R.string.detail_unfavorited)
    Button(
        onClick = onToggle,
        modifier = Modifier.restorableFocus(focusMemory, "favorite", isDefault = isDefault).spokenToggle(state),
    ) {
        Text(stringResource(if (favorite) R.string.detail_unfavorite else R.string.detail_favorite))
    }
}

/**
 * 标记看过或没看过。单集还可以连之前的一起标记，按下从右侧弹出面板；电影和视频按一下就改。
 */
@Composable
internal fun PlayedButton(
    item: MediaItem,
    onTogglePlayed: () -> Unit,
    onMarkPlayedUpTo: () -> Unit,
    focusMemory: FocusMemory,
) {
    val markText = stringResource(if (item.played) R.string.detail_mark_unplayed else R.string.detail_mark_played)
    val upToText = stringResource(R.string.detail_mark_played_up_to)
    var open by remember { mutableStateOf(false) }
    Button(
        onClick = { if (item.canMarkPlayedUpTo) open = true else onTogglePlayed() },
        modifier = Modifier.restorableFocus(focusMemory, "played")
            .spokenToggle(stringResource(if (item.played) UiR.string.ui_played else UiR.string.ui_not_played)),
    ) {
        Text(if (item.canMarkPlayedUpTo) stringResource(R.string.detail_watched_status) else markText)
    }
    if (!open) return
    ChoicePanel(
        title = stringResource(R.string.detail_watched_status),
        options = listOf(false, true),
        isSelected = { false },
        label = { upTo -> if (upTo) upToText else markText },
        onSelect = { upTo -> if (upTo) onMarkPlayedUpTo() else onTogglePlayed() },
        onDismiss = { open = false },
        showSelection = false,
    )
}

/** 剧集页标记看过：按下从右侧弹出面板，整部剧或选中的那一季标记为看过或没看过。 */
@Composable
internal fun MarkPlayedButton(
    series: MediaItem,
    season: MediaItem?,
    onSetPlayed: (itemId: String, played: Boolean) -> Unit,
    focusMemory: FocusMemory,
) {
    var open by remember { mutableStateOf(false) }
    Button(onClick = { open = true }, modifier = Modifier.restorableFocus(focusMemory, "played")) {
        Text(stringResource(R.string.detail_watched_status))
    }
    if (!open) return
    val options = buildList {
        add(MarkPlayed(series.id, played = true, seasonName = null))
        add(MarkPlayed(series.id, played = false, seasonName = null))
        if (season != null) {
            add(MarkPlayed(season.id, played = true, seasonName = seasonName(season)))
            add(MarkPlayed(season.id, played = false, seasonName = seasonName(season)))
        }
    }
    ChoicePanel(
        title = stringResource(R.string.detail_watched_status),
        options = options,
        isSelected = { false },
        label = { option ->
            when {
                option.seasonName == null && option.played -> stringResource(R.string.detail_mark_series_played)
                option.seasonName == null -> stringResource(R.string.detail_mark_series_unplayed)
                option.played -> stringResource(R.string.detail_mark_season_played, option.seasonName)
                else -> stringResource(R.string.detail_mark_season_unplayed, option.seasonName)
            }
        },
        onSelect = { onSetPlayed(it.itemId, it.played) },
        onDismiss = { open = false },
        showSelection = false,
    )
}

/** 面板里的一项：把整部剧（[seasonName] 为 null）或一季标记为看过或没看过。 */
private data class MarkPlayed(val itemId: String, val played: Boolean, val seasonName: String?)
