package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.ui.joinWithDot

/** 筛选按钮上最多写出几个条件。 */
private const val MAX_SUMMARY_PARTS = 2

/** 筛选按钮上的字：没筛选时是“筛选”，筛选了就写出条件，比如“未看完 · 喜剧”；条件多了写不下，只写有几项。 */
@Composable
internal fun filterSummary(kind: BrowseKind, filter: BrowseFilter, options: FilterOptions?): String {
    if (!filter.isActive) return stringResource(R.string.library_filter)
    val parts = filterParts(kind, filter, options)
    return if (parts.size > MAX_SUMMARY_PARTS) {
        stringResource(R.string.library_filter_count, parts.size)
    } else {
        joinWithDot(parts)
    }
}

/** 选了的条件，每个写成一段，比如“未看完”“2026 年 1 月”。 */
@Composable
internal fun filterParts(kind: BrowseKind, filter: BrowseFilter, options: FilterOptions?): List<String> = buildList {
    if (filter.played != PlayedFilter.ALL) add(stringResource(filter.played.label(kind)))
    if (filter.favoritesOnly) add(stringResource(R.string.library_filter_favorites))
    filter.status?.let { add(stringResource(it.label)) }
    if (filter.genreIds.isNotEmpty()) {
        add(anyOfLabel(R.string.library_filter_genre, filter.genreIds) { options?.genreName(it) })
    }
    yearsText(filter)?.let(::add)
    if (filter.tags.isNotEmpty()) add(anyOfLabel(R.string.library_filter_tag, filter.tags) { it })
    if (filter.studioIds.isNotEmpty()) {
        add(anyOfLabel(R.string.library_filter_studio, filter.studioIds) { options?.studioName(it) })
    }
    filter.officialRating?.let(::add)
    filter.hasSubtitles?.let { add(stringResource(subtitlesLabel(it))) }
    audioLanguageText(filter)?.let(::add)
    if (filter.only4k) add(stringResource(R.string.library_filter_4k))
}
