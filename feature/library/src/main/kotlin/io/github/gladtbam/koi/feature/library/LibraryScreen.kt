package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.backToTop
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.isPageAway
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.launch

/** 跳转栏离屏幕右边的距离：在网格右边的安全边距里，和最后一列卡片隔开一点。 */
private val JumpBarEndPadding = 16.dp

/**
 * 媒体库页。顶部是标题、数量、排序和筛选（电影库和剧集库还有类型和制作公司总览，剧集库还有播出日历），下面是卡片网格，按名称排序时右边有字母跳转栏；
 * 合集和文件夹点进去是下一层媒体库页。
 *
 * [landscape] 为 true 时用横版卡片，给一般没有海报的家庭视频、音乐视频用。[facet] 不为 null 时只列这一类。
 * [canAddToHome] 为 true 时可以把这一页加到首页：媒体库本身在侧栏里，选了排序或筛选才用得着加。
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
    /** 从首页的一行打开时，那一行的排序和筛选。 */
    opened: HomeRowView? = null,
    /** 没选筛选和排序时这一页的名字；从首页的一行打开时，[title] 是那一行的标题。 */
    listName: String = title,
    canAddToHome: Boolean = false,
    viewModel: LibraryViewModel = hiltViewModel<LibraryViewModel, LibraryViewModel.Factory>(
        creationCallback = { factory -> factory.create(parentId, kind, facet, opened) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val posterSize by viewModel.posterSize.collectAsStateWithLifecycle()
    val onHome by viewModel.onHome.collectAsStateWithLifecycle()
    val homeRowButton =
        rememberToggleHomeRow(uiState, kind, title, listName, opened, onHome) {
            viewModel.toggleHomeRow(it, listName, landscape)
        }
    val toggleHomeRow by rememberUpdatedState(homeRowButton.press)
    val actions = remember(viewModel, onItemClick, onItemMenu, onOpenUpcoming, onOpenFacets) {
        LibraryActions(
            onItemClick = onItemClick,
            onItemMenu = onItemMenu,
            onOpenUpcoming = onOpenUpcoming,
            onOpenFacets = onOpenFacets,
            onToggleHomeRow = { toggleHomeRow() },
            onSelectSort = viewModel::selectSort,
            onSelectLayout = viewModel::selectLayout,
            onChangeFilter = viewModel::changeFilter,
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
        onHome = onHome.takeIf {
            kind != BrowseKind.FAVORITES && (canAddToHome || uiState.view.forHome != null)
        },
        addingToHome = homeRowButton.adding,
        facet = facet?.kind,
        wholeLibrary = facet == null && opened == null,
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
    addingToHome: Boolean = false,
    /** 只列某一类时是哪一种。 */
    facet: TitleFacet.Kind? = null,
    /** 列的是整个媒体库，才有播出日历和类型总览；从首页的一行打开的不算。 */
    wholeLibrary: Boolean = facet == null,
) {
    // 第一次进入时焦点在第一张卡片上；从详情页返回时回到原来那张卡片
    val focusMemory = rememberFocusMemory()
    // 每种排序、筛选和布局各记各的滚动位置：换了从头开始，从详情页返回时回到原来的位置
    val gridState = key(uiState.view) { rememberLazyGridState() }
    val content = uiState.content
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    val filterChipFocus = remember { FocusRequester() }
    // 请求网格本身的焦点时，焦点进到屏幕上的第一张卡片
    val gridFocus = remember { FocusRequester() }
    // 焦点所在的卡片，用来在跳转栏上标出当前字母
    // 换了排序或筛选，原来焦点所在的卡片不在这批内容里了，跳转栏先不高亮字母
    var focusedItemId by remember(uiState.view) { mutableStateOf<String?>(null) }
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

    // 按字母跳到了后面，第一部还没读时，回到最上面要跳到它的字母
    val items = content as? LibraryContent.Items
    val unreadFirst = remember(items, uiState.jumpIndex) {
        val first = uiState.jumpIndex?.takeIf { items?.hasEarlier == true }?.first
        first?.takeIf { letter -> items?.items.orEmpty().none { it.id == uiState.jumpIndex.targets[letter]?.itemId } }
    }
    // 已经在往那里跳了，还没读到：服务器很慢时再按返回键照常离开
    var openingFirst by remember(items) { mutableStateOf(false) }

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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusMemoryContainer(focusMemory)
                .backToTop(
                    isFar = { items != null && if (unreadFirst != null) !openingFirst else gridState.isPageAway },
                ) {
                    if (unreadFirst != null) {
                        openingFirst = true
                        actions.onJump(unreadFirst)
                    } else {
                        gridState.scrollToItem(0)
                        withFrameNanos { }
                        gridFocus.tryRequestFocus()
                    }
                },
        ) {
            // 背景跟着焦点所在的条目换，焦点停稳了才换
            val focusedBackdrop = (content as? LibraryContent.Items)?.items
                ?.firstOrNull { it.id == focusedItemId }?.backdrop
            FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
            Column {
                LibraryHeader(
                    title = title,
                    acceptsFocus = everLoaded,
                    totalCount = (content as? LibraryContent.Items)?.totalCount,
                    kind = kind,
                    wholeLibrary = wholeLibrary,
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
                    addingToHome = addingToHome,
                    onToggleHomeRow = actions.onToggleHomeRow,
                    onSelectSort = actions.onSelectSort,
                    layout = uiState.view.layout,
                    onSelectLayout = actions.onSelectLayout,
                    onOpenFilter = {
                        filterOpen = true
                        actions.onLoadFilterOptions()
                    },
                    onClearFilter = {
                        // 按完这个按钮就没了，先把焦点交给筛选按钮
                        filterChipFocus.tryRequestFocus()
                        actions.onChangeFilter { BrowseFilter() }
                    },
                )
                when (content) {
                    LibraryContent.Loading -> StatusMessage(
                        text = stringResource(R.string.library_loading),
                        loading = true,
                    )
                    LibraryContent.Empty -> if (uiState.filter.isActive) {
                        StatusMessage(
                            text = stringResource(R.string.library_filter_empty),
                            // 面板开着时不放按钮，免得按钮抢走面板里的焦点
                            primaryAction = StatusAction(stringResource(R.string.library_filter_clear)) {
                                actions.onChangeFilter { BrowseFilter() }
                            }
                                .takeUnless { filterOpen },
                        )
                    } else {
                        StatusMessage(text = stringResource(R.string.library_empty))
                    }
                    is LibraryContent.Error -> LoadErrorMessage(content.error, actions.onRetry)
                    is LibraryContent.Items -> Box(modifier = Modifier.fillMaxSize()) {
                        ItemGrid(
                            content = content,
                            landscape = landscape,
                            layout = uiState.view.layout,
                            showRuntime = uiState.sort == BrowseSort.RUNTIME,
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
                    onChange = actions.onChangeFilter,
                    onClose = ::closeFilter,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

/** 背景图再压暗的程度：网格里的标题、年份压在上面要看得清。 */
internal const val BACKDROP_DIM = 0.65f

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
                view = LibraryView(filter = BrowseFilter(played = PlayedFilter.UNPLAYED)),
                content = LibraryContent.Items(items = items, totalCount = 120, nextIndex = items.size),
            ),
            kind = BrowseKind.MOVIES,
            title = "电影",
            landscape = false,
            actions = LibraryActions.NONE,
        )
    }
}
