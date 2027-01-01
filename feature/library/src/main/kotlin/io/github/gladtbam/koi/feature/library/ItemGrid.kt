package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.LocalHeldScrolling
import io.github.gladtbam.koi.core.ui.MediaRow
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.paced
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.usualBringIntoViewSpec
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** 卡片之间的间距。海报 128dp 加 16dp 间距，1080p 电视上一行正好 6 张。 */
private val CardGap = 16.dp

/** 列表视图里两行之间的间距。 */
private val RowGap = 4.dp

/** 离最后一项（或第一项）还有这么多项时开始读下一页（或前一页），大约 5 行海报。 */
private const val LOAD_AHEAD = 30

/** 按住方向键时提前这么多，大约 20 行、滚 3 秒：外网的服务器读一页常要一两秒，到了末尾就得停下来等。 */
private const val LOAD_AHEAD_HELD = 120

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ItemGrid(
    content: LibraryContent.Items,
    landscape: Boolean,
    layout: LibraryLayout,
    /** 海报下面写排序用的那一样：按片长排时写片长，按年份排时连载中的剧也写年份。 */
    sort: BrowseSort,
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
    val currentJump by rememberUpdatedState(jumpFocus)
    // 网格状态按排序和筛选各一份，跟着它换：换了以后原来那张卡片不在这批内容里了
    val focusedItem = remember(gridState) { mutableStateOf<String?>(null) }
    var focusedItemId by focusedItem
    // 焦点所在卡片的位置：刷新后这张卡片不在了（比如“没看过”里刚看完的那部），焦点交给现在这个位置上的卡片
    var focusedIndex by remember(gridState) { mutableIntStateOf(0) }
    var gridHasFocus by remember { mutableStateOf(false) }
    // 焦点在首尾的“重试”上，不在卡片上
    var onStatusRow by remember { mutableStateOf(false) }
    val statusRow = Modifier.onFocusChanged { onStatusRow = it.hasFocus }
    val scope = rememberCoroutineScope()
    val held = LocalHeldScrolling.current
    val lastFocusedRequester = remember { FocusRequester() }
    // 数量变了也要再看一次：读完一页还停在末尾附近时接着读
    LaunchedEffect(gridState) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo
            val before = visible.firstOrNull()?.index ?: return@snapshotFlow null
            val total = gridState.layoutInfo.totalItemsCount
            val ahead = if (held.isHeld) LOAD_AHEAD_HELD else LOAD_AHEAD
            // 变了的只会是这几项，两边够不够在 collect 里再看
            listOf(before, total - visible.last().index, total, ahead)
        }.filterNotNull().collect { (before, after, _, ahead) ->
            if (after <= ahead) currentActions.onLoadMore()
            if (before < ahead && currentContent.hasEarlier) currentActions.onLoadEarlier()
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
    val steps = rememberGridSteps(gridState, content)
    val rowGap = with(LocalDensity.current) { CardGap.roundToPx() }
    val bringIntoView = usualBringIntoViewSpec().paced {
        rowGap + (gridState.layoutInfo.visibleItemsInfo.lastOrNull { it.contentType == CARD_TYPE }?.size?.height ?: 0)
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
        LazyVerticalGrid(
            // 海报按屏宽排：一行放得下几张就放几张，卡片再拉宽填满，右边不留一大块空白
            columns = if (layout == LibraryLayout.LIST) GridCells.Fixed(1) else GridCells.Adaptive(cellMinWidth),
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
                    // 是跳到别处去换掉的，由上面的跳转去放焦点
                    val jumping = currentJump?.let { shown.gridIndexOf(it.itemId) >= 0 } == true
                    if (lost && gone && !jumping && shown.items.isNotEmpty()) {
                        val target = shown.items[focusedIndex.coerceIn(0, shown.items.lastIndex)]
                        focusedItemId = target.id
                        scope.launch {
                            val index = shown.gridIndexOf(target.id)
                            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                                gridState.scrollToItem(index)
                            }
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
                    if (steps.onKey(event, currentContent, focusedItemId.takeUnless { onStatusRow })) {
                        return@onPreviewKeyEvent true
                    }
                    // 跳到后面以后，前面的内容还在读：焦点停在第一行，不让它跑到上面的排序按钮去
                    if (event.key != Key.DirectionUp ||
                        event.type != KeyEventType.KeyDown
                    ) {
                        return@onPreviewKeyEvent false
                    }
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
            verticalArrangement = Arrangement.spacedBy(if (layout == LibraryLayout.LIST) RowGap else CardGap),
        ) {
            if (content.showsEarlierRow) {
                item(key = EARLIER_KEY, span = { GridItemSpan(maxLineSpan) }) {
                    LoadStatusRow(
                        failed = content.loadEarlierFailed,
                        failedText = stringResource(R.string.library_load_earlier_failed),
                        onRetry = { retry(actions.onRetryLoadEarlier) },
                        modifier = statusRow,
                    )
                }
            }
            itemsIndexed(content.items, key = { _, item -> item.id }, contentType = { _, _ -> CARD_TYPE }) {
                    index,
                    item,
                ->
                // 直接读 focusedItemId 的话，焦点每动一下，屏幕上的卡片就全部重组一遍
                val wasFocused by remember(item.id, focusedItem) { derivedStateOf { focusedItem.value == item.id } }
                val isNext by remember(item.id, steps) { derivedStateOf { steps.target == item.id } }
                val cardModifier = Modifier
                    .restorableFocus(
                        memory = focusMemory,
                        key = ITEM_FOCUS_PREFIX + item.id,
                        // 从头显示时焦点默认在第一张卡片上；跳到后面时由跳转放焦点
                        isDefault = !content.hasEarlier && item.id == content.items.first().id,
                    )
                    .then(if (item.id == jumpFocus?.itemId) Modifier.focusRequester(jumpRequester) else Modifier)
                    .then(if (isNext) Modifier.focusRequester(steps.requester) else Modifier)
                    .then(if (wasFocused) Modifier.focusRequester(lastFocusedRequester) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused) {
                            focusedItemId = item.id
                            focusedIndex = index
                            onItemFocused(item.id)
                        }
                    }
                if (layout == LibraryLayout.LIST) {
                    MediaRow(
                        item,
                        landscape = landscape,
                        onClick = { actions.onItemClick(item) },
                        modifier = cardModifier,
                        onLongClick = { actions.onItemMenu(item) },
                    )
                } else if (landscape) {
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
                        showRuntime = sort == BrowseSort.RUNTIME,
                        episodesSoFar = sort != BrowseSort.YEAR,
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
                        modifier = statusRow,
                    )
                }
            }
        }
    }
}

/** 网格卡片的最小宽度：1080p 电视上（约 960dp 宽）海报一行 8、6、5 张，横版一行 5、4、3 张。 */
internal fun PosterSize.gridCellMinWidth(landscape: Boolean): Dp = when (this) {
    PosterSize.SMALL -> if (landscape) 140.dp else 84.dp
    PosterSize.MEDIUM -> if (landscape) 180.dp else 112.dp
    PosterSize.LARGE -> if (landscape) 230.dp else 140.dp
}

private const val EARLIER_KEY = "earlier"
private const val FOOTER_KEY = "footer"
internal const val ITEM_FOCUS_PREFIX = "item/"

/** 网格里卡片的类型：滚动时卡片只拿卡片来复用，不拿首尾的状态行。 */
private const val CARD_TYPE = "card"

/** 网格最上面有没有“前面的内容”那一行。 */
private val LibraryContent.Items.showsEarlierRow: Boolean get() = loadingEarlier || loadEarlierFailed

/** 条目在网格里的位置，算上最上面那一行；不在这一段里时是 -1。 */
internal fun LibraryContent.Items.gridIndexOf(itemId: String): Int {
    val index = items.indexOfFirst { it.id == itemId }
    return if (index < 0) -1 else index + if (showsEarlierRow) 1 else 0
}
