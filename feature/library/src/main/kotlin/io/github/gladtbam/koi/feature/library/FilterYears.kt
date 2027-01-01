package io.github.gladtbam.koi.feature.library

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.key
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.PremiereQuarter

/** 筛选面板里和年份有关的几行：哪一年，到哪一年，剧集库里只看一年时还能选季度。 */
internal fun LazyListScope.yearItems(
    kind: BrowseKind,
    filter: BrowseFilter,
    years: List<Int>,
    onChange: ((BrowseFilter) -> BrowseFilter) -> Unit,
) {
    if (years.isEmpty()) return
    item(key = "year") {
        val all = stringResource(R.string.library_filter_all)
        FilterRow(
            title = stringResource(R.string.library_filter_year),
            options = listOf(null) + years,
            selected = filter.year,
            label = { it?.toString() ?: all },
            onSelect = { year -> onChange { it.withYear(year) } },
        )
    }
    val first = filter.year ?: return
    item(key = "lastYear") {
        FilterRow(
            title = stringResource(R.string.library_filter_last_year),
            options = listOf(null, BrowseFilter.ONWARDS) + years.filter { it > first },
            selected = filter.lastYear,
            label = { last ->
                when (last) {
                    null -> stringResource(R.string.library_filter_year_only, first)
                    BrowseFilter.ONWARDS -> stringResource(R.string.library_filter_year_onwards, first)
                    else -> last.toString()
                }
            },
            onSelect = { last -> onChange { it.withLastYear(last) } },
        )
    }
    if (kind != BrowseKind.TV_SHOWS || filter.lastYear != null) return
    item(key = "quarter") {
        val all = stringResource(R.string.library_filter_all)
        FilterRow(
            title = stringResource(R.string.library_filter_quarter),
            options = listOf(null) + PremiereQuarter.entries,
            selected = filter.quarter,
            label = { quarter -> quarter?.let { stringResource(it.label) } ?: all },
            onSelect = { chosen -> onChange { it.copy(quarter = chosen) } },
        )
    }
}

/** 选好的年份写成一段：“2026 年 1 月”“2010–2019”“2020 年起”；没按年份筛选时为 null。 */
@Composable
internal fun yearsText(filter: BrowseFilter): String? {
    val year = filter.year ?: return null
    val last = filter.lastYear
    val quarter = filter.quarter
    return when {
        last == BrowseFilter.ONWARDS -> stringResource(R.string.library_filter_year_onwards, year)
        last != null -> stringResource(R.string.library_filter_year_span, year, last)
        quarter != null ->
            stringResource(R.string.library_filter_year_quarter, year, stringResource(quarter.label))
        else -> year.toString()
    }
}

@get:StringRes
internal val PremiereQuarter.label: Int
    get() = when (this) {
        PremiereQuarter.WINTER -> R.string.library_filter_quarter_winter
        PremiereQuarter.SPRING -> R.string.library_filter_quarter_spring
        PremiereQuarter.SUMMER -> R.string.library_filter_quarter_summer
        PremiereQuarter.AUTUMN -> R.string.library_filter_quarter_autumn
    }
