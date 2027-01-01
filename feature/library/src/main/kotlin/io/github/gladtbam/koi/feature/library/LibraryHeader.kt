package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.AssistChip
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.HeaderClock
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenToggle
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.staysInView

/** 筛选按钮上最多写出几个条件。 */
private const val MAX_SUMMARY_PARTS = 2

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LibraryHeader(
    title: String,
    acceptsFocus: Boolean,
    totalCount: Int?,
    kind: BrowseKind,
    wholeLibrary: Boolean,
    sort: BrowseSort,
    filter: BrowseFilter,
    filterOptions: FilterOptions?,
    sortIsDefault: Boolean,
    focusMemory: FocusMemory,
    filterChipFocus: FocusRequester,
    onOpenUpcoming: () -> Unit,
    onOpenFacets: () -> Unit,
    onHome: Boolean?,
    addingToHome: Boolean,
    onToggleHomeRow: () -> Unit,
    onSelectSort: (BrowseSort) -> Unit,
    layout: LibraryLayout,
    onSelectLayout: (LibraryLayout) -> Unit,
    onOpenFilter: () -> Unit,
    onClearFilter: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = KoiDimens.SafeAreaHorizontal, end = KoiDimens.SafeAreaHorizontal - HeaderFocusRoom)
            .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp)
            .focusProperties { onEnter = { if (!acceptsFocus) cancelFocusChange() } }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (totalCount != null) {
                Text(
                    text = pluralStringResource(R.plurals.library_count, totalCount, totalCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // 从网格按上键回到这一排时，回到上次选的那个按钮
        Row(
            modifier = Modifier
                .leaveRoomFor(TitleMinWidth + if (LocalInterfaceEffects.current.headerClock) ClockRoom else 0.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = HeaderFocusRoom)
                .loopsAround()
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 播出日历只有剧集才有
            if (wholeLibrary && kind == BrowseKind.TV_SHOWS) {
                AssistChip(
                    onClick = onOpenUpcoming,
                    modifier = Modifier.restorableFocus(memory = focusMemory, key = "upcoming"),
                ) { Text(stringResource(R.string.library_upcoming)) }
            }
            if (wholeLibrary && kind.hasFilterOptions) {
                AssistChip(
                    onClick = onOpenFacets,
                    modifier = Modifier.restorableFocus(memory = focusMemory, key = "facets"),
                ) { Text(stringResource(R.string.library_facets)) }
            }
            if (onHome != null) {
                val label = stringResource(
                    when {
                        addingToHome -> R.string.library_adding_to_home
                        onHome -> R.string.library_on_home
                        else -> R.string.library_add_to_home
                    },
                )
                FilterChip(
                    selected = onHome,
                    onClick = onToggleHomeRow,
                    modifier = Modifier.staysInView().restorableFocus(memory = focusMemory, key = "home-row")
                        .spokenWhenChanged(label),
                ) { Text(label) }
            }
            FilterChip(
                selected = layout == LibraryLayout.LIST,
                onClick = {
                    onSelectLayout(if (layout == LibraryLayout.LIST) LibraryLayout.POSTERS else LibraryLayout.LIST)
                },
                modifier = Modifier
                    .staysInView()
                    .restorableFocus(memory = focusMemory, key = "layout")
                    .spokenToggle(
                        stringResource(
                            if (layout == LibraryLayout.LIST) UiR.string.ui_switch_on else UiR.string.ui_switch_off,
                        ),
                    ),
            ) { Text(stringResource(R.string.library_list_view)) }
            var sortOpen by remember { mutableStateOf(false) }
            // 不是筛选条件，用没有选中状态的 AssistChip，读屏不会念“未选择”
            AssistChip(
                onClick = { sortOpen = true },
                modifier = Modifier
                    .staysInView()
                    .restorableFocus(memory = focusMemory, key = "sort", isDefault = sortIsDefault),
            ) { Text(stringResource(R.string.library_sort_by, stringResource(sort.label(kind)))) }
            if (sortOpen) {
                ChoicePanel(
                    title = stringResource(R.string.library_sort),
                    options = kind.sorts,
                    isSelected = { it == sort },
                    label = { stringResource(it.label(kind)) },
                    onSelect = onSelectSort,
                    onDismiss = { sortOpen = false },
                )
            }
            FilterChip(
                selected = filter.isActive,
                onClick = onOpenFilter,
                modifier = Modifier
                    .focusRequester(filterChipFocus)
                    .lastInRow(!filter.isActive)
                    .restorableFocus(memory = focusMemory, key = "filter"),
            ) {
                Text(
                    text = filterSummary(kind, filter, filterOptions),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 筛选会记到下次，在这里一按就能清掉
            if (filter.isActive) {
                AssistChip(
                    onClick = onClearFilter,
                    modifier = Modifier
                        .lastInRow(true)
                        .restorableFocus(memory = focusMemory, key = "clear-filter"),
                ) { Text(stringResource(R.string.library_filter_clear)) }
            }
        }
        HeaderClock(modifier = Modifier.padding(horizontal = HeaderFocusRoom))
    }
}

/** 按钮多、字又大时，标题至少留这么宽，按钮放不下的左右滚动。 */
private val TitleMinWidth = 140.dp

/** 最右边的时间最多占这么宽，12 小时制时更长一些。 */
private val ClockRoom = 104.dp

/** 按钮获得焦点时会放大，两边留出空间，不会被裁掉。 */
private val HeaderFocusRoom = 8.dp

/** 放在 Row 里：给另一边的内容至少留出 [width]。 */
private fun Modifier.leaveRoomFor(width: Dp): Modifier = layout { measurable, constraints ->
    val placeable =
        measurable.measure(
            constraints.copy(maxWidth = (constraints.maxWidth - width.roundToPx()).coerceAtLeast(constraints.minWidth)),
        )
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** 标题栏这一行的最后一个按钮，按右键不往下跑到跳转栏。 */
private fun Modifier.lastInRow(last: Boolean): Modifier = focusProperties { if (last) right = FocusRequester.Cancel }

/** 筛选按钮上的字：没筛选时是“筛选”，筛选了就写出条件，比如“未看完 · 喜剧”；条件多了写不下，只写有几项。 */
@Composable
private fun filterSummary(kind: BrowseKind, filter: BrowseFilter, options: FilterOptions?): String {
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
    filter.year?.let { year ->
        val quarter = filter.quarter
        add(
            if (quarter == null) {
                year.toString()
            } else {
                stringResource(
                    R.string.library_filter_year_quarter,
                    year,
                    stringResource(quarter.label),
                )
            },
        )
    }
    if (filter.tags.isNotEmpty()) add(anyOfLabel(R.string.library_filter_tag, filter.tags) { it })
    if (filter.studioIds.isNotEmpty()) {
        add(anyOfLabel(R.string.library_filter_studio, filter.studioIds) { options?.studioName(it) })
    }
    filter.officialRating?.let(::add)
    filter.hasSubtitles?.let { add(stringResource(subtitlesLabel(it))) }
    if (filter.only4k) add(stringResource(R.string.library_filter_4k))
}

internal fun BrowseSort.label(kind: BrowseKind): Int = when (this) {
    BrowseSort.NAME -> R.string.library_sort_name
    BrowseSort.DATE_ADDED ->
        if (kind == BrowseKind.TV_SHOWS) R.string.library_sort_date_updated else R.string.library_sort_date_added
    BrowseSort.YEAR -> R.string.library_sort_year
    BrowseSort.RATING -> R.string.library_sort_rating
    BrowseSort.LAST_PLAYED -> R.string.library_sort_last_played
    BrowseSort.RUNTIME -> R.string.library_sort_runtime
}

/** 可以选的排序。合集本身没有播放时间，电影和剧集混在一起时两者的播放时间记法不同，都不列“最近播放”。片长只有电影库里能比。 */
private val BrowseKind.sorts: List<BrowseSort>
    get() = when (this) {
        BrowseKind.MOVIES -> BrowseSort.entries
        BrowseKind.TV_SHOWS, BrowseKind.FOLDER -> BrowseSort.entries - BrowseSort.RUNTIME
        BrowseKind.COLLECTIONS, BrowseKind.ALL_TITLES, BrowseKind.FAVORITES ->
            BrowseSort.entries - setOf(BrowseSort.LAST_PLAYED, BrowseSort.RUNTIME)
    }
