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
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.HeaderClock
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenToggle
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.staysInView

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LibraryHeader(
    title: String,
    uiState: LibraryUiState,
    kind: BrowseKind,
    wholeLibrary: Boolean,
    /** 可以换成按文件夹看。 */
    hasFolders: Boolean,
    /** 本来就用横图的库。 */
    landscape: Boolean,
    /** 可以把同一合集的电影合成一张。 */
    canGroup: Boolean,
    acceptsFocus: Boolean,
    focusMemory: FocusMemory,
    filterChipFocus: FocusRequester,
    onHome: Boolean?,
    addingToHome: Boolean,
    actions: LibraryActions,
    onOpenFilter: () -> Unit,
    onClearFilter: () -> Unit,
) {
    val filter = uiState.filter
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
            (uiState.content as? LibraryContent.Items)?.totalCount?.let { totalCount ->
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
            if (actions.onSearch != null) {
                AssistChip(
                    onClick = actions.onSearch,
                    modifier = Modifier.staysInView().restorableFocus(memory = focusMemory, key = "search"),
                ) { Text(stringResource(R.string.library_search)) }
            }
            // 播出日历只有剧集才有
            if (wholeLibrary && kind == BrowseKind.TV_SHOWS) {
                AssistChip(
                    onClick = actions.onOpenUpcoming,
                    modifier = Modifier.restorableFocus(memory = focusMemory, key = "upcoming"),
                ) { Text(stringResource(R.string.library_calendar)) }
            }
            if (wholeLibrary && kind.hasFilterOptions) {
                AssistChip(
                    onClick = actions.onOpenFacets,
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
                    onClick = actions.onToggleHomeRow,
                    modifier = Modifier.staysInView().restorableFocus(memory = focusMemory, key = "home-row")
                        .spokenWhenChanged(label),
                ) { Text(label) }
            }
            if (hasFolders) {
                ToggleChip(
                    text = stringResource(R.string.library_folders),
                    checked = uiState.view.folders,
                    onChange = actions.onSelectFolders,
                    modifier = Modifier.staysInView().restorableFocus(memory = focusMemory, key = "folders"),
                )
            }
            LayoutButton(
                layout = uiState.view.layout,
                landscape = landscape,
                grouped = uiState.grouped.takeIf { canGroup },
                groupingChosen = uiState.view.groupCollections != null,
                onChange = actions.onChangeView,
                modifier = Modifier.staysInView().restorableFocus(memory = focusMemory, key = "layout"),
            )
            SortButton(
                kind = kind,
                sort = uiState.sort,
                reversed = uiState.view.reversed,
                onSelect = actions.onSelectSort,
                modifier = Modifier.staysInView().restorableFocus(
                    memory = focusMemory,
                    key = "sort",
                    // 没有内容时焦点放在排序按钮上，不然遥控器按什么都没反应
                    isDefault = uiState.content == LibraryContent.Empty,
                ),
            )
            FilterChip(
                selected = filter.isActive,
                onClick = onOpenFilter,
                modifier = Modifier
                    .focusRequester(filterChipFocus)
                    .lastInRow(!filter.isActive)
                    .restorableFocus(memory = focusMemory, key = "filter"),
            ) {
                Text(
                    text = filterSummary(kind, filter, uiState.filterOptions),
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

/** 标题栏上的开关，读屏念开着还是关着。 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ToggleChip(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = checked,
        onClick = { onChange(!checked) },
        modifier = modifier
            .spokenToggle(stringResource(if (checked) UiR.string.ui_switch_on else UiR.string.ui_switch_off)),
    ) { Text(text) }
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

/** 从媒体库打开的“播出日历”“类型和公司”两页的标题，下面写着是哪个媒体库，右边是 [buttons]。 */
@Composable
internal fun LibraryPageHeader(title: String, libraryName: String, buttons: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = libraryName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        buttons()
    }
}
