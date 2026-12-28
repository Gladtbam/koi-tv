package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.AssistChip
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.launch

/** 卡片之间的间距。海报 128dp 加 16dp 间距，1080p 电视上一行正好 6 张。 */
private val CardGap = 16.dp

/** 跳转栏离屏幕右边的距离：在网格右边的安全边距里，和最后一列卡片隔开一点。 */
private val JumpBarEndPadding = 16.dp

/** 离最后一项（或第一项）还有这么多项时开始读下一页（或前一页），大约 3 行海报。 */
private const val LOAD_AHEAD = 18

/** 筛选按钮上最多写出几个条件。 */
private const val MAX_SUMMARY_PARTS = 2

/** 媒体库页上的操作，交给 [LibraryScreenContent]。 */
@Stable
internal class LibraryActions(
    val onItemClick: (MediaItem) -> Unit,
    val onItemMenu: (MediaItem) -> Unit,
    val onOpenUpcoming: () -> Unit,
    val onOpenFacets: () -> Unit,
    val onToggleHomeRow: () -> Unit,
    val onSelectSort: (BrowseSort) -> Unit,
    val onSelectFilter: (BrowseFilter) -> Unit,
    val onLoadFilterOptions: () -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onRetryLoadMore: () -> Unit,
    val onLoadEarlier: () -> Unit,
    val onRetryLoadEarlier: () -> Unit,
    val onJump: (Char) -> Unit,
    val onJumpFocused: () -> Unit,
    /** 网格一行排得下几张卡片。 */
    val onColumns: (Int) -> Unit,
)

/**
 * 媒体库页。顶部是标题、数量、排序和筛选（电影库和剧集库还有类型和制作公司总览，剧集库还有播出日历），下面是卡片网格，按名称排序时右边有字母跳转栏；
 * 合集和文件夹点进去是下一层媒体库页。
 *
 * [landscape] 为 true 时用横版卡片，给一般没有海报的家庭视频、音乐视频用。[facet] 不为 null 时只列这一类。
 * [canAddToHome] 为 true 时可以把这一页加到首页：媒体库本身在侧栏里，不用再加。
 */
@Composable
fun LibraryScreen(
    parentId: String,
    kind: BrowseKind,
    title: String,
    landscape: Boolean,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onOpenUpcoming: () -> Unit,
    onOpenFacets: () -> Unit,
    modifier: Modifier = Modifier,
    facet: TitleFacet? = null,
    canAddToHome: Boolean = false,
    viewModel: LibraryViewModel = hiltViewModel<LibraryViewModel, LibraryViewModel.Factory>(
        creationCallback = { factory -> factory.create(parentId, kind, facet) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val posterSize by viewModel.posterSize.collectAsStateWithLifecycle()
    val onHome by viewModel.onHome.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onItemClick, onItemMenu, onOpenUpcoming, onOpenFacets, title, landscape) {
        LibraryActions(
            onItemClick = onItemClick,
            onItemMenu = onItemMenu,
            onOpenUpcoming = onOpenUpcoming,
            onOpenFacets = onOpenFacets,
            onToggleHomeRow = { viewModel.toggleHomeRow(title, landscape) },
            onSelectSort = viewModel::selectSort,
            onSelectFilter = viewModel::selectFilter,
            onLoadFilterOptions = viewModel::loadFilterOptions,
            onRetry = viewModel::retry,
            onLoadMore = viewModel::loadMore,
            onRetryLoadMore = viewModel::retryLoadMore,
            onLoadEarlier = viewModel::loadEarlier,
            onRetryLoadEarlier = viewModel::retryLoadEarlier,
            onJump = viewModel::jumpTo,
            onJumpFocused = viewModel::onJumpFocused,
            onColumns = viewModel::onColumns,
        )
    }
    LibraryScreenContent(
        uiState = uiState,
        kind = kind,
        title = title,
        landscape = landscape,
        actions = actions,
        modifier = modifier,
        posterSize = posterSize,
        onHome = onHome.takeIf { canAddToHome },
        facet = facet?.kind,
    )
}

@Composable
internal fun LibraryScreenContent(
    uiState: LibraryUiState,
    kind: BrowseKind,
    title: String,
    landscape: Boolean,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    posterSize: PosterSize = PosterSize.MEDIUM,
    /** 这一页在不在首页上；null 表示不能加到首页，没有这个按钮。 */
    onHome: Boolean? = null,
    /** 只列某一类时是哪一种；null 表示列的是整个媒体库，才有播出日历和类型总览。 */
    facet: TitleFacet.Kind? = null,
) {
    // 第一次进入时焦点在第一张卡片上；从详情页返回时回到原来那张卡片
    val focusMemory = rememberFocusMemory()
    // 每种排序和筛选各记各的滚动位置：换了从头开始，从详情页返回时回到原来的位置
    val gridState = key(uiState.sort, uiState.filter) { rememberLazyGridState() }
    val content = uiState.content
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    val filterChipFocus = remember { FocusRequester() }
    // 请求网格本身的焦点时，焦点进到屏幕上的第一张卡片
    val gridFocus = remember { FocusRequester() }
    // 焦点所在的卡片，用来在跳转栏上标出当前字母
    // 换了排序或筛选，原来焦点所在的卡片不在这批内容里了，跳转栏先不高亮字母
    var focusedItemId by remember(uiState.sort, uiState.filter) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val filterEmpty = content == LibraryContent.Empty && uiState.filter.isActive
    // 刚进来还在读的时候，页面上只有标题栏的按钮能拿焦点，系统会自动放上去，读完就不再去第一张卡片了
    var everLoaded by remember { mutableStateOf(content != LibraryContent.Loading) }
    SideEffect { if (content != LibraryContent.Loading) everLoaded = true }

    if (content is LibraryContent.Items || content == LibraryContent.Empty) {
        // 换排序时焦点在排序按钮上，内容换了也不去动它
        RestoreFocusEffect(
            memory = focusMemory,
            key = uiState.sort,
            // 记住的卡片没了（比如“没看过”里刚看完的那部），默认的第一张又滚出了屏幕：放到屏幕上的第一张
            onNotRestored = { gridFocus.tryRequestFocus() },
        ) {
            val items = content as? LibraryContent.Items ?: return@RestoreFocusEffect
            val id = focusMemory.restoreKey?.removePrefix(ITEM_FOCUS_PREFIX) ?: return@RestoreFocusEffect
            val index = items.gridIndexOf(id)
            if (index >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                gridState.scrollToItem(index)
            }
        }
    }

    fun closeFilter() {
        filterOpen = false
        // 筛完没有内容时，焦点交给“清除筛选”按钮；否则回到筛选按钮
        if (!filterEmpty) {
            scope.launch {
                withFrameNanos { }
                filterChipFocus.tryRequestFocus()
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Box(modifier = Modifier.fillMaxSize().focusMemoryContainer(focusMemory)) {
            // 背景跟着焦点所在的条目换，焦点停稳了才换
            val focusedBackdrop = (content as? LibraryContent.Items)?.items?.firstOrNull { it.id == focusedItemId }?.backdrop
            FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
            Column {
                LibraryHeader(
                    title = title,
                    acceptsFocus = everLoaded,
                    totalCount = (content as? LibraryContent.Items)?.totalCount,
                    kind = kind,
                    wholeLibrary = facet == null,
                    sort = uiState.sort,
                    filter = uiState.filter,
                    filterOptions = uiState.filterOptions,
                    // 没有内容时焦点放在排序按钮上，不然遥控器按什么都没反应
                    sortIsDefault = content == LibraryContent.Empty,
                    focusMemory = focusMemory,
                    filterChipFocus = filterChipFocus,
                    onOpenUpcoming = actions.onOpenUpcoming,
                    onOpenFacets = actions.onOpenFacets,
                    onHome = onHome,
                    onToggleHomeRow = actions.onToggleHomeRow,
                    onSelectSort = actions.onSelectSort,
                    onOpenFilter = {
                        filterOpen = true
                        actions.onLoadFilterOptions()
                    },
                    onClearFilter = {
                        // 按完这个按钮就没了，先把焦点交给筛选按钮
                        filterChipFocus.tryRequestFocus()
                        actions.onSelectFilter(BrowseFilter())
                    },
                )
                when (content) {
                    LibraryContent.Loading -> StatusMessage(text = stringResource(R.string.library_loading), loading = true)
                    LibraryContent.Empty -> if (uiState.filter.isActive) {
                        StatusMessage(
                            text = stringResource(R.string.library_filter_empty),
                            // 面板开着时不放按钮，免得按钮抢走面板里的焦点
                            primaryAction = StatusAction(stringResource(R.string.library_filter_clear)) { actions.onSelectFilter(BrowseFilter()) }
                                .takeUnless { filterOpen },
                        )
                    } else {
                        StatusMessage(text = stringResource(R.string.library_empty))
                    }
                    is LibraryContent.Error -> StatusMessage(
                        text = stringResource(content.error.loadErrorMessage()),
                        primaryAction = StatusAction(stringResource(UiR.string.ui_retry), actions.onRetry),
                    )
                    is LibraryContent.Items -> Box(modifier = Modifier.fillMaxSize()) {
                        ItemGrid(
                            content = content,
                            landscape = landscape,
                            cellMinWidth = posterSize.gridCellMinWidth(landscape),
                            gridState = gridState,
                            gridFocus = gridFocus,
                            focusMemory = focusMemory,
                            jumpFocus = uiState.jumpFocus,
                            onItemFocused = { focusedItemId = it },
                            actions = actions,
                        )
                        val jumpIndex = uiState.jumpIndex
                        if (jumpIndex != null && uiState.sort == BrowseSort.NAME) {
                            JumpBar(
                                index = jumpIndex,
                                currentLetter = jumpIndex.letterOf(focusedItemId),
                                onJump = actions.onJump,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = JumpBarEndPadding, top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                            )
                        }
                    }
                }
            }
            if (filterOpen) {
                Box(modifier = Modifier.fillMaxSize().pointerTap(::closeFilter))
                FilterPanel(
                    kind = kind,
                    filter = uiState.filter,
                    options = uiState.filterOptions,
                    failed = uiState.filterOptionsFailed,
                    fixed = facet,
                    onRetry = actions.onLoadFilterOptions,
                    onSelect = actions.onSelectFilter,
                    onClose = ::closeFilter,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LibraryHeader(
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
    onToggleHomeRow: () -> Unit,
    onSelectSort: (BrowseSort) -> Unit,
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
                .leaveRoomFor(TitleMinWidth)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = HeaderFocusRoom)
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
                FilterChip(
                    selected = onHome,
                    onClick = onToggleHomeRow,
                    modifier = Modifier.restorableFocus(memory = focusMemory, key = "home-row"),
                ) { Text(stringResource(if (onHome) R.string.library_on_home else R.string.library_add_to_home)) }
            }
            var sortOpen by remember { mutableStateOf(false) }
            // 不是筛选条件，用没有选中状态的 AssistChip，读屏不会念“未选择”
            AssistChip(
                onClick = { sortOpen = true },
                modifier = Modifier.restorableFocus(memory = focusMemory, key = "sort", isDefault = sortIsDefault),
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
    }
}

/** 按钮多、字又大时，标题至少留这么宽，按钮放不下的左右滚动。 */
private val TitleMinWidth = 160.dp

/** 按钮获得焦点时会放大，两边留出空间，不会被裁掉。 */
private val HeaderFocusRoom = 8.dp

/** 放在 Row 里：给另一边的内容至少留出 [width]。 */
private fun Modifier.leaveRoomFor(width: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(maxWidth = (constraints.maxWidth - width.roundToPx()).coerceAtLeast(constraints.minWidth)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** 标题栏这一行的最后一个按钮，按右键不往下跑到跳转栏。 */
private fun Modifier.lastInRow(last: Boolean): Modifier = focusProperties { if (last) right = FocusRequester.Cancel }

/** 筛选按钮上的字：没筛选时是“筛选”，筛选了就写出条件，比如“未看完 · 喜剧”；条件多了写不下，只写有几项。 */
@Composable
private fun filterSummary(kind: BrowseKind, filter: BrowseFilter, options: FilterOptions?): String {
    if (!filter.isActive) return stringResource(R.string.library_filter)
    val parts = buildList {
        if (filter.played != PlayedFilter.ALL) add(stringResource(filter.played.label(kind)))
        if (filter.favoritesOnly) add(stringResource(R.string.library_filter_favorites))
        filter.status?.let { add(stringResource(it.label)) }
        filter.genreId?.let { id ->
            add(options?.genreName(id) ?: stringResource(R.string.library_filter_genre))
        }
        filter.year?.let { year ->
            val quarter = filter.quarter
            add(if (quarter == null) year.toString() else stringResource(R.string.library_filter_year_quarter, year, stringResource(quarter.label)))
        }
        filter.tag?.let(::add)
        filter.studioId?.let { id ->
            add(options?.studioName(id) ?: stringResource(R.string.library_filter_studio))
        }
        filter.officialRating?.let(::add)
        filter.hasSubtitles?.let { add(stringResource(subtitlesLabel(it))) }
        if (filter.only4k) add(stringResource(R.string.library_filter_4k))
    }
    return if (parts.size > MAX_SUMMARY_PARTS) stringResource(R.string.library_filter_count, parts.size) else joinWithDot(parts)
}

@Composable
private fun ItemGrid(
    content: LibraryContent.Items,
    landscape: Boolean,
    cellMinWidth: Dp,
    gridState: LazyGridState,
    gridFocus: FocusRequester,
    focusMemory: FocusMemory,
    jumpFocus: JumpFocus?,
    onItemFocused: (String) -> Unit,
    actions: LibraryActions,
) {
    val currentContent by rememberUpdatedState(content)
    val currentActions by rememberUpdatedState(actions)
    // 网格状态按排序和筛选各一份，跟着它换：换了以后原来那张卡片不在这批内容里了
    val focusedItem = remember(gridState) { mutableStateOf<String?>(null) }
    var focusedItemId by focusedItem
    // 焦点所在卡片的位置：刷新后这张卡片不在了（比如“没看过”里刚看完的那部），焦点交给现在这个位置上的卡片
    var focusedIndex by remember(gridState) { mutableIntStateOf(0) }
    var gridHasFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lastFocusedRequester = remember { FocusRequester() }
    // 数量变了也要再看一次：读完一页还停在末尾附近时接着读
    LaunchedEffect(gridState) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo
            Triple(visible.firstOrNull()?.index ?: -1, visible.lastOrNull()?.index ?: -1, gridState.layoutInfo.totalItemsCount)
        }.collect { (firstVisible, lastVisible, total) ->
            if (total > 0 && lastVisible >= total - LOAD_AHEAD) currentActions.onLoadMore()
            if (firstVisible in 0 until LOAD_AHEAD && currentContent.hasEarlier) currentActions.onLoadEarlier()
        }
    }
    // 读到的一页全是打不开的条目时网格是空的，滚动触发不了，直接接着读
    if (content.items.isEmpty()) {
        LaunchedEffect(content.nextIndex, content.startIndex) {
            if (content.hasMore) currentActions.onLoadMore() else currentActions.onLoadEarlier()
        }
    }
    // 字母跳转后，把目标滚到最上面一行，焦点放上去
    val jumpRequester = remember { FocusRequester() }
    if (jumpFocus != null) {
        LaunchedEffect(jumpFocus) {
            val index = currentContent.gridIndexOf(jumpFocus.itemId)
            if (index >= 0) {
                gridState.scrollToItem(index)
                withFrameNanos { }
                jumpRequester.tryRequestFocus()
            }
            currentActions.onJumpFocused()
        }
    }

    // 按了重试，按钮就收起来了，焦点先放回原来那张卡片
    fun retry(load: () -> Unit) {
        lastFocusedRequester.tryRequestFocus()
        load()
    }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.maxSpan }.collect { if (it > 0) currentActions.onColumns(it) }
    }

    val keys = remember(content.items, content.showsEarlierRow) {
        listOfNotNull(EARLIER_KEY.takeIf { content.showsEarlierRow }) + content.items.map { it.id }
    }
    KeepFocusedInPlace(gridState, keys) { focusedItemId }

    LazyVerticalGrid(
        // 按屏宽排：一行放得下几张就放几张，卡片再拉宽填满，右边不留一大块空白
        columns = GridCells.Adaptive(cellMinWidth),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(gridFocus)
            .onFocusChanged { state ->
                val lost = gridHasFocus && !state.hasFocus
                gridHasFocus = state.hasFocus
                // 焦点是因为卡片没了才离开网格的（移到别处时那张卡片还在）
                val shown = currentContent
                val gone = focusedItemId?.let { id -> shown.items.none { it.id == id } } == true
                if (lost && gone && shown.items.isNotEmpty()) {
                    val target = shown.items[focusedIndex.coerceIn(0, shown.items.lastIndex)]
                    focusedItemId = target.id
                    scope.launch {
                        val index = shown.gridIndexOf(target.id)
                        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) gridState.scrollToItem(index)
                        withFrameNanos { }
                        lastFocusedRequester.tryRequestFocus()
                    }
                }
            }
            // 从左侧导航、跳转栏或排序按钮按方向键移回来时，回到原来那张卡片。不用 focusRestorer：
            // 代码直接请求某张卡片的焦点（字母跳转、从详情页返回）它也会改到原来那张
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection != FocusDirection.Enter) lastFocusedRequester.tryRequestFocus()
                }
            }
            .onPreviewKeyEvent { event ->
                // 跳到后面以后，前面的内容还在读：焦点停在第一行，不让它跑到上面的排序按钮去
                if (event.key != Key.DirectionUp || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val shown = currentContent
                if (!shown.hasEarlier || shown.loadEarlierFailed) return@onPreviewKeyEvent false
                val visible = gridState.layoutInfo.visibleItemsInfo
                val firstRow = visible.firstOrNull { it.key == shown.items.firstOrNull()?.id }?.row
                val focusedRow = visible.firstOrNull { it.key == focusedItemId }?.row
                if (firstRow == null || focusedRow != firstRow) return@onPreviewKeyEvent false
                currentActions.onLoadEarlier()
                true
            },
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
        if (content.showsEarlierRow) {
            item(key = EARLIER_KEY, span = { GridItemSpan(maxLineSpan) }) {
                LoadStatusRow(
                    failed = content.loadEarlierFailed,
                    failedText = stringResource(R.string.library_load_earlier_failed),
                    onRetry = { retry(actions.onRetryLoadEarlier) },
                )
            }
        }
        itemsIndexed(content.items, key = { _, item -> item.id }, contentType = { _, _ -> CARD_TYPE }) { index, item ->
            // 直接读 focusedItemId 的话，焦点每动一下，屏幕上的卡片就全部重组一遍
            val wasFocused by remember(item.id, focusedItem) { derivedStateOf { focusedItem.value == item.id } }
            val cardModifier = Modifier
                .restorableFocus(
                    memory = focusMemory,
                    key = ITEM_FOCUS_PREFIX + item.id,
                    // 从头显示时焦点默认在第一张卡片上；跳到后面时由跳转放焦点
                    isDefault = !content.hasEarlier && item.id == content.items.first().id,
                )
                .then(if (item.id == jumpFocus?.itemId) Modifier.focusRequester(jumpRequester) else Modifier)
                .then(if (wasFocused) Modifier.focusRequester(lastFocusedRequester) else Modifier)
                .onFocusChanged {
                    if (it.isFocused) {
                        focusedItemId = item.id
                        focusedIndex = index
                        onItemFocused(item.id)
                    }
                }
            if (landscape) {
                ThumbCard(
                    item,
                    onClick = { actions.onItemClick(item) },
                    modifier = cardModifier,
                    fillWidth = true,
                    onLongClick = { actions.onItemMenu(item) },
                )
            } else {
                PosterCard(
                    item,
                    onClick = { actions.onItemClick(item) },
                    modifier = cardModifier,
                    fillWidth = true,
                    onLongClick = { actions.onItemMenu(item) },
                )
            }
        }
        if (content.loadingMore || content.loadMoreFailed) {
            item(key = FOOTER_KEY, span = { GridItemSpan(maxLineSpan) }) {
                LoadStatusRow(
                    failed = content.loadMoreFailed,
                    failedText = stringResource(R.string.library_load_more_failed),
                    onRetry = { retry(actions.onRetryLoadMore) },
                )
            }
        }
    }
}

/** 网格卡片的最小宽度：1080p 电视上（约 960dp 宽）海报一行 8、6、5 张，横版一行 5、4、3 张。 */
private fun PosterSize.gridCellMinWidth(landscape: Boolean): Dp = when (this) {
    PosterSize.SMALL -> if (landscape) 140.dp else 84.dp
    PosterSize.MEDIUM -> if (landscape) 180.dp else 112.dp
    PosterSize.LARGE -> if (landscape) 230.dp else 140.dp
}

/** 背景图再压暗的程度：网格里的标题、年份压在上面要看得清。 */
internal const val BACKDROP_DIM = 0.65f

/** 网格和列表首尾的一行：正在读前一页或下一页，或者读失败时的重试按钮，它在 [focusMemory] 里的 key 是 [LOAD_RETRY_KEY]。 */
@Composable
internal fun LoadStatusRow(failed: Boolean, failedText: String, onRetry: () -> Unit, focusMemory: FocusMemory? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) {
            Text(text = failedText, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onRetry,
                modifier = if (focusMemory != null) Modifier.restorableFocus(focusMemory, LOAD_RETRY_KEY) else Modifier,
            ) { Text(stringResource(UiR.string.ui_retry)) }
        } else {
            Text(
                text = stringResource(R.string.library_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal const val LOAD_RETRY_KEY = "retry"
private const val EARLIER_KEY = "earlier"
private const val FOOTER_KEY = "footer"
private const val ITEM_FOCUS_PREFIX = "item/"

/** 网格里卡片的类型：滚动时卡片只拿卡片来复用，不拿首尾的状态行。 */
private const val CARD_TYPE = "card"

/** 网格最上面有没有“前面的内容”那一行。 */
private val LibraryContent.Items.showsEarlierRow: Boolean get() = loadingEarlier || loadEarlierFailed

/** 条目在网格里的位置，算上最上面那一行；不在这一段里时是 -1。 */
private fun LibraryContent.Items.gridIndexOf(itemId: String): Int {
    val index = items.indexOfFirst { it.id == itemId }
    return if (index < 0) -1 else index + if (showsEarlierRow) 1 else 0
}

private fun BrowseSort.label(kind: BrowseKind): Int = when (this) {
    BrowseSort.NAME -> R.string.library_sort_name
    BrowseSort.DATE_ADDED ->
        if (kind == BrowseKind.TV_SHOWS) R.string.library_sort_date_updated else R.string.library_sort_date_added
    BrowseSort.YEAR -> R.string.library_sort_year
    BrowseSort.RATING -> R.string.library_sort_rating
    BrowseSort.LAST_PLAYED -> R.string.library_sort_last_played
}

/** 可以选的排序。合集本身没有播放时间，电影和剧集混在一起时两者的播放时间记法不同，都不列“最近播放”。 */
private val BrowseKind.sorts: List<BrowseSort>
    get() = when (this) {
        BrowseKind.COLLECTIONS, BrowseKind.ALL_TITLES -> BrowseSort.entries - BrowseSort.LAST_PLAYED
        BrowseKind.MOVIES, BrowseKind.TV_SHOWS, BrowseKind.FOLDER -> BrowseSort.entries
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
                filter = BrowseFilter(played = PlayedFilter.UNPLAYED),
                content = LibraryContent.Items(items = items, totalCount = 120, nextIndex = items.size),
            ),
            kind = BrowseKind.MOVIES,
            title = "电影",
            landscape = false,
            actions = LibraryActions(
                onItemClick = {},
                onItemMenu = {},
                onOpenUpcoming = {},
                onOpenFacets = {},
                onToggleHomeRow = {},
                onSelectSort = {},
                onSelectFilter = {},
                onLoadFilterOptions = {},
                onRetry = {},
                onLoadMore = {},
                onRetryLoadMore = {},
                onLoadEarlier = {},
                onRetryLoadEarlier = {},
                onJump = {},
                onJumpFocused = {},
                onColumns = {},
            ),
        )
    }
}
