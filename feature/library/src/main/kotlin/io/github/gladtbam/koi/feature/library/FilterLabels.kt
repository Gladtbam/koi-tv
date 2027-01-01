package io.github.gladtbam.koi.feature.library

import androidx.annotation.StringRes
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.SeriesStatus

internal fun FilterOptions.genreName(id: String): String? = genres.firstOrNull { it.id == id }?.name

internal fun FilterOptions.studioName(id: String): String? = studios.firstOrNull { it.id == id }?.name

@get:StringRes
internal val SeriesStatus.label: Int
    get() = when (this) {
        SeriesStatus.CONTINUING -> R.string.library_filter_continuing
        SeriesStatus.ENDED -> R.string.library_filter_ended
    }

@StringRes
internal fun subtitlesLabel(hasSubtitles: Boolean): Int =
    if (hasSubtitles) R.string.library_filter_with_subtitles else R.string.library_filter_without_subtitles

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
