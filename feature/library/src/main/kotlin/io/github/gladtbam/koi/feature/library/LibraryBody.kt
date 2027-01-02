package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.LocalScreenMargins
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage

/** 跳转栏离屏幕右边的距离：在网格右边的边距里，年份宽一些，更靠右。边距调过就放在边距以内。 */
@Composable
private fun jumpBarEnd(years: Boolean): Dp = when {
    LocalScreenMargins.current.isAdjusted -> KoiDimens.SafeAreaHorizontal
    years -> 8.dp
    else -> 16.dp
}

/** 网格右边留出的距离：按名称、年份排序时有跳转栏，要放得下它，和最后一列卡片隔开一点。 */
@Composable
private fun gridEnd(sort: BrowseSort): Dp {
    val years = sort == BrowseSort.YEAR
    if (!years && sort != BrowseSort.NAME) return KoiDimens.SafeAreaHorizontal
    val bar = jumpBarEnd(years) + (if (years) YearBarWidth else JumpBarWidth) + 4.dp
    return maxOf(KoiDimens.SafeAreaHorizontal, bar)
}

/** 标题栏下面的内容：卡片网格和跳转栏，或者正在读、没有内容、读取失败时的说明。 */
@Composable
internal fun LibraryBody(
    uiState: LibraryUiState,
    landscape: Boolean,
    posterSize: PosterSize,
    gridState: LazyGridState,
    gridFocus: FocusRequester,
    focusMemory: FocusMemory,
    takesFocus: Boolean,
    /** 筛选面板开着时下面不放按钮，免得按钮抢走面板里的焦点。 */
    filterOpen: Boolean,
    focusedItemId: String?,
    onItemFocused: (String?) -> Unit,
    actions: LibraryActions,
) {
    when (val content = uiState.content) {
        LibraryContent.Loading -> PageLoading()
        LibraryContent.Empty -> if (uiState.filter.isActive) {
            StatusMessage(
                text = stringResource(R.string.library_filter_empty),
                primaryAction = StatusAction(stringResource(R.string.library_filter_clear)) {
                    actions.onChangeFilter { BrowseFilter() }
                }.takeUnless { filterOpen },
                takesFocus = takesFocus,
            )
        } else {
            StatusMessage(text = stringResource(R.string.library_empty))
        }
        is LibraryContent.Error ->
            LoadErrorMessage(content.error, actions.onRetry, takesFocus = takesFocus && !filterOpen)
        is LibraryContent.Items -> Box(modifier = Modifier.fillMaxSize()) {
            ItemGrid(
                content = content,
                landscape = landscape,
                layout = uiState.view.layout,
                sort = uiState.sort,
                endPadding = gridEnd(uiState.sort),
                cellMinWidth = posterSize
                    .gridCellMinWidth(landscape || uiState.view.layout == LibraryLayout.LANDSCAPE),
                gridState = gridState,
                gridFocus = gridFocus,
                focusMemory = focusMemory,
                jumpFocus = uiState.jumpFocus,
                onItemFocused = onItemFocused,
                actions = actions,
            )
            val jumpIndex = uiState.jumpIndex
            if (jumpIndex != null) {
                val years = uiState.sort == BrowseSort.YEAR
                JumpBar(
                    index = jumpIndex,
                    current = jumpIndex.labelOf(focusedItemId),
                    onJump = actions.onJump,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = jumpBarEnd(years), top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                    years = years,
                )
            }
        }
    }
}
