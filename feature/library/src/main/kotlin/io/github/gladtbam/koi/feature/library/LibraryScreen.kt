package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.PosterWidth
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.ThumbWidth
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.R as UiR

/** 卡片之间的间距。海报 128dp 加 16dp 间距，1080p 电视上一行正好 6 张。 */
private val CardGap = 16.dp

/** 离最后一项还有这么多项时开始读下一页，大约 3 行海报。 */
private const val LOAD_AHEAD = 18

/**
 * 媒体库页。顶部是标题、数量和排序，下面是卡片网格；合集和文件夹点进去是下一层媒体库页。
 *
 * [landscape] 为 true 时用横版卡片，给一般没有海报的家庭视频、音乐视频用。
 */
@Composable
fun LibraryScreen(
    parentId: String,
    kind: BrowseKind,
    title: String,
    landscape: Boolean,
    onItemClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel<LibraryViewModel, LibraryViewModel.Factory>(
        creationCallback = { factory -> factory.create(parentId, kind) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LibraryScreenContent(
        uiState = uiState,
        kind = kind,
        title = title,
        landscape = landscape,
        onItemClick = onItemClick,
        onSelectSort = viewModel::selectSort,
        onRetry = viewModel::retry,
        onLoadMore = viewModel::loadMore,
        onRetryLoadMore = viewModel::retryLoadMore,
        modifier = modifier,
    )
}

@Composable
internal fun LibraryScreenContent(
    uiState: LibraryUiState,
    kind: BrowseKind,
    title: String,
    landscape: Boolean,
    onItemClick: (MediaItem) -> Unit,
    onSelectSort: (BrowseSort) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 第一次进入时焦点在第一张卡片上；从详情页返回时回到原来那张卡片
    val focusMemory = rememberFocusMemory()
    // 每种排序各记各的滚动位置：换了排序从头开始，从详情页返回时回到原来的位置
    val gridState = key(uiState.sort) { rememberLazyGridState() }
    val content = uiState.content
    if (content is LibraryContent.Items || content == LibraryContent.Empty) {
        // 换排序时焦点在排序按钮上，内容换了也不去动它
        RestoreFocusEffect(focusMemory, key = uiState.sort) {
            val items = (content as? LibraryContent.Items)?.items.orEmpty()
            val index = items.indexOfFirst { itemFocusKey(it) == focusMemory.restoreKey }
            if (index >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                gridState.scrollToItem(index)
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.focusMemoryContainer(focusMemory)) {
            LibraryHeader(
                title = title,
                totalCount = (content as? LibraryContent.Items)?.totalCount,
                kind = kind,
                sort = uiState.sort,
                // 没有内容时焦点放在排序按钮上，不然遥控器按什么都没反应
                sortIsDefault = content == LibraryContent.Empty,
                focusMemory = focusMemory,
                onSelectSort = onSelectSort,
            )
            when (content) {
                LibraryContent.Loading -> StatusMessage(text = stringResource(R.string.library_loading))
                LibraryContent.Empty -> StatusMessage(text = stringResource(R.string.library_empty))
                is LibraryContent.Error -> StatusMessage(
                    text = stringResource(content.error.loadErrorMessage()),
                    primaryAction = StatusAction(stringResource(UiR.string.ui_retry), onRetry),
                )
                is LibraryContent.Items -> ItemGrid(
                    content = content,
                    landscape = landscape,
                    gridState = gridState,
                    focusMemory = focusMemory,
                    onItemClick = onItemClick,
                    onLoadMore = onLoadMore,
                    onRetryLoadMore = onRetryLoadMore,
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LibraryHeader(
    title: String,
    totalCount: Int?,
    kind: BrowseKind,
    sort: BrowseSort,
    sortIsDefault: Boolean,
    focusMemory: FocusMemory,
    onSelectSort: (BrowseSort) -> Unit,
) {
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
            if (totalCount != null) {
                Text(
                    text = stringResource(R.string.library_count, totalCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // 从网格按上键回到排序时，回到上次选的那个按钮
        Row(
            modifier = Modifier
                .focusRestorer()
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in BrowseSort.entries) {
                FilterChip(
                    selected = option == sort,
                    onClick = { onSelectSort(option) },
                    modifier = Modifier.restorableFocus(
                        memory = focusMemory,
                        key = "sort/${option.name}",
                        isDefault = sortIsDefault && option == sort,
                    ),
                ) { Text(stringResource(option.label(kind))) }
            }
        }
    }
}

@Composable
private fun ItemGrid(
    content: LibraryContent.Items,
    landscape: Boolean,
    gridState: LazyGridState,
    focusMemory: FocusMemory,
    onItemClick: (MediaItem) -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
) {
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    // 数量变了也要再看一次：读完一页还停在末尾附近时接着读
    LaunchedEffect(gridState) {
        snapshotFlow {
            val layout = gridState.layoutInfo
            (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) to layout.totalItemsCount
        }.collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - LOAD_AHEAD) currentOnLoadMore()
        }
    }
    // 读到的一页全是打不开的条目时网格是空的，滚动触发不了，直接接着读
    if (content.items.isEmpty()) {
        LaunchedEffect(content.nextIndex) { currentOnLoadMore() }
    }

    LazyVerticalGrid(
        columns = GridCells.FixedSize(if (landscape) ThumbWidth else PosterWidth),
        state = gridState,
        // 从左侧导航回来时回到原来那张卡片
        modifier = Modifier
            .fillMaxSize()
            .focusRestorer(),
        // 上方留出空间，卡片获得焦点放大时不会被裁掉
        contentPadding = PaddingValues(
            start = KoiDimens.SafeAreaHorizontal,
            end = KoiDimens.SafeAreaHorizontal,
            top = 8.dp,
            bottom = KoiDimens.SafeAreaVertical,
        ),
        horizontalArrangement = Arrangement.spacedBy(CardGap),
        verticalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        itemsIndexed(content.items, key = { _, item -> item.id }) { index, item ->
            val cardModifier = Modifier.restorableFocus(
                memory = focusMemory,
                key = itemFocusKey(item),
                isDefault = index == 0,
            )
            if (landscape) {
                ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
            } else {
                PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
            }
        }
        if (content.loadingMore || content.loadMoreFailed) {
            item(key = FOOTER_KEY, span = { GridItemSpan(maxLineSpan) }) {
                LoadMoreFooter(failed = content.loadMoreFailed, onRetry = onRetryLoadMore)
            }
        }
    }
}

/** 网格最后一行：正在读下一页，或者读失败时的重试按钮。 */
@Composable
private fun LoadMoreFooter(failed: Boolean, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) {
            Text(text = stringResource(R.string.library_load_more_failed), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onRetry) { Text(stringResource(UiR.string.ui_retry)) }
        } else {
            Text(
                text = stringResource(R.string.library_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val FOOTER_KEY = "footer"

private fun itemFocusKey(item: MediaItem) = "item/${item.id}"

private fun BrowseSort.label(kind: BrowseKind): Int = when (this) {
    BrowseSort.NAME -> R.string.library_sort_name
    BrowseSort.DATE_ADDED ->
        if (kind == BrowseKind.TV_SHOWS) R.string.library_sort_date_updated else R.string.library_sort_date_added
    BrowseSort.YEAR -> R.string.library_sort_year
}

@Preview(device = "id:tv_1080p")
@Composable
private fun LibraryPreview() {
    val items = (1..14).map { index ->
        MediaItem(
            id = "$index",
            type = if (index % 3 == 0) MediaType.SERIES else MediaType.MOVIE,
            name = "条目 $index",
            productionYear = 2010 + index,
            unplayedCount = if (index % 3 == 0) index else null,
        )
    }
    KoiTheme {
        LibraryScreenContent(
            uiState = LibraryUiState(
                content = LibraryContent.Items(items = items, totalCount = 120, nextIndex = items.size),
            ),
            kind = BrowseKind.MOVIES,
            title = "电影",
            landscape = false,
            onItemClick = {},
            onSelectSort = {},
            onRetry = {},
            onLoadMore = {},
            onRetryLoadMore = {},
        )
    }
}
