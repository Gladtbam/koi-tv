package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.MoreCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.PosterHeight
import io.github.gladtbam.koi.core.ui.PosterWidth
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.ThumbHeight
import io.github.gladtbam.koi.core.ui.ThumbWidth
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenTime
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.workTitle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun HomeScreen(
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    /** 退出账号之前要经过的一步：设置上了锁时先输入 PIN。 */
    guardSignOut: (signOut: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    elsewhereViewModel: ElsewhereViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val elsewhere by elsewhereViewModel.items.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var takingOver by remember { mutableStateOf(false) }
    HomeScreenContent(
        uiState = uiState,
        onItemClick = onItemClick,
        onItemMenu = onItemMenu,
        onOpenRow = onOpenRow,
        elsewhere = elsewhere,
        onTakeOver = { playing ->
            // 连按两下也只播一次
            if (!takingOver) {
                scope.launch {
                    takingOver = true
                    onPlay(elsewhereViewModel.takeOver(playing))
                    takingOver = false
                }
            }
        },
        onRetry = viewModel::retry,
        onLogout = { guardSignOut(viewModel::logout) },
        modifier = modifier,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    elsewhere: List<ElsewhereItem> = emptyList(),
    onTakeOver: (PlayingElsewhere) -> Unit = {},
) {
    val pageFocus = remember { PageFocus() }
    // 简洁界面的侧栏里没有媒体库
    val simple = LocalInterfaceEffects.current.simple
    Surface(
        modifier = modifier.fillMaxSize().onFocusChanged {
            pageFocus.onChanged(it.hasFocus)
        }.announced(stringResource(R.string.home_title)),
    ) {
        when (val content = uiState.content) {
            HomeContent.Loading -> HomeSkeleton(accountName = uiState.accountName, serverName = uiState.serverName)
            HomeContent.NothingToShow -> StatusMessage(
                text = stringResource(
                    if (simple) R.string.home_nothing_to_show_simple else R.string.home_nothing_to_show,
                ),
            )
            HomeContent.AllRowsHidden -> StatusMessage(
                text = stringResource(
                    if (simple) R.string.home_all_rows_hidden_simple else R.string.home_all_rows_hidden,
                ),
            )
            HomeContent.Empty -> StatusMessage(
                text = stringResource(R.string.home_empty),
                primaryAction = StatusAction(stringResource(logoutLabel(uiState.loggingOut)), onLogout),
            )
            is HomeContent.Error -> StatusMessage(
                text = stringResource(content.error.loadErrorMessage()),
                primaryAction = StatusAction(stringResource(UiR.string.ui_retry), onRetry),
                secondaryAction = StatusAction(stringResource(logoutLabel(uiState.loggingOut)), onLogout),
            )
            is HomeContent.Rows -> HomeRows(
                uiState = uiState,
                rows = content.rows,
                onItemClick = onItemClick,
                onItemMenu = onItemMenu,
                onOpenRow = onOpenRow,
                elsewhere = elsewhere,
                onTakeOver = onTakeOver,
                takesFocus = remember { !pageFocus.left },
            )
        }
    }
}

/** 首页上有没有焦点。不是界面状态，变了不用重组。 */
private class PageFocus {
    private var hasFocus = false
    private var hadFocus = false

    /** 正在加载，或者显示着错误时，用户已经移到左侧导航上了。这时换成各行内容，不能把焦点抢过来。 */
    val left: Boolean get() = hadFocus && !hasFocus

    fun onChanged(hasFocus: Boolean) {
        this.hasFocus = hasFocus
        hadFocus = hadFocus || hasFocus
    }
}

@Composable
private fun HomeRows(
    uiState: HomeUiState,
    rows: List<HomeRow>,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    elsewhere: List<ElsewhereItem>,
    onTakeOver: (PlayingElsewhere) -> Unit,
    /** 显示出来时要不要把焦点放到卡片上。 */
    takesFocus: Boolean,
) {
    // 第一次进入时焦点在第一张卡片上；从详情页返回时回到原来那张卡片
    val focusMemory = rememberFocusMemory()
    val listState = rememberLazyListState()
    val anchor = rememberListAnchor(listState)
    // 之后内容刷新时不再恢复：焦点可能已经移到左侧导航上了。焦点所在的卡片没了时见下面的 refocusWhenGone
    if (takesFocus) {
        RestoreFocusEffect(focusMemory, Unit) {
            // 记住的卡片已经不在了（比如取消了收藏），焦点要放到第一张卡片上：先回到顶部，它才排得出来
            val remembered = focusMemory.restoreKey
            val gone = remembered != null && rows.none { row ->
                row is HomeRow.Items &&
                    (
                        row.items.any { "${row.key}/${it.id}" == remembered } ||
                            (row.more != null && "${row.key}/$MORE_KEY" == remembered)
                        )
            }
            if (gone) {
                listState.scrollBackTo(0, 0)
                return@RestoreFocusEffect
            }
            val index = when (val key = anchor.entryKey) {
                null -> -1
                HEADER_KEY -> 0
                else -> rows.indexOfFirst { it.key == key }.let { if (it < 0) -1 else it + 1 }
            }
            listState.scrollBackTo(index, anchor.entryOffset)
        }
    }

    // 背景跟着焦点所在的卡片换；焦点停稳了才换，快速划过时不加载中间那些图
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }

    var focusedCard by remember { mutableStateOf<FocusedCard?>(null) }
    // 内容在后台刷新时，正在看的那一行、那一张都不动
    KeepFocusedInPlace(
        listState,
        keys = remember(rows) {
            listOf(HEADER_KEY) + rows.map { it.key }
        },
    ) { focusedCard?.rowKey }
    Box(modifier = Modifier.fillMaxSize()) {
        FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
        LazyColumn(
            // 从左侧导航回来时回到原来那一行（行里再回到原来那张卡片）
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .refocusWhenGone(
                    memory = focusMemory,
                    replacement = { focusedCard?.replacementIn(rows, elsewhere)?.let { (row, item) -> "$row/$item" } },
                    // 整行没了时，顶上来的那一行可能在屏幕外面
                    scrollTo = { key ->
                        val index = rows.indexOfFirst { key.startsWith("${it.key}/") } + 1
                        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                            listState.scrollBackTo(
                                index,
                                0,
                            )
                        }
                    },
                )
                .returnFocusOnEnter(focusMemory),
            state = listState,
            contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = HEADER_KEY) {
                HomeHeader(accountName = uiState.accountName, serverName = uiState.serverName) {
                    for (one in elsewhere) {
                        key(one.playing.sessionId) {
                            ElsewhereCard(
                                shown = one,
                                onClick = { onTakeOver(one.playing) },
                                modifier = Modifier
                                    .width(if (elsewhere.size > 1) ElsewhereCardNarrow else ElsewhereCardWide)
                                    .restorableFocus(memory = focusMemory, key = "$HEADER_KEY/${one.playing.sessionId}")
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedBackdrop = one.item.backdrop
                                            // 那台设备停了、卡片没了时，焦点放到第一行
                                            focusedCard = FocusedCard(HEADER_KEY, 0, one.playing.sessionId, 0)
                                        }
                                    },
                            )
                        }
                    }
                }
            }
            // 海报行和横版行的卡片不一样，滚动时各复用各的
            itemsIndexed(
                rows,
                key = { _, row -> row.key },
                contentType = { _, row -> (row as? HomeRow.Items)?.style },
            ) {
                    rowIndex,
                    row,
                ->
                when (row) {
                    is HomeRow.Items -> {
                        // 卡片的回调只引用这几项，不引用整行：行里有一部变了时，其他卡片不用跟着重组
                        val rowKey = row.key
                        val resuming = row.title == RowTitle.ContinueWatching
                        val following = resuming || row.title == RowTitle.NextUp
                        val marksNew = row.marksNew
                        val rowState = rememberLazyListState()
                        KeepFocusedInPlace(
                            rowState,
                            keys = remember(row) {
                                row.items.map { it.id } + listOfNotNull(row.more?.let { MORE_KEY })
                            },
                        ) {
                            focusedCard?.takeIf { it.rowKey == rowKey }?.itemId
                        }
                        CardRow(title = row.title.text(), state = rowState) {
                            itemsIndexed(row.items, key = { _, item -> item.id }) { itemIndex, item ->
                                val cardModifier = Modifier
                                    .restorableFocus(
                                        memory = focusMemory,
                                        key = "$rowKey/${item.id}",
                                        isDefault = rowIndex == 0 && itemIndex == 0,
                                    )
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedBackdrop = item.backdrop
                                            focusedCard = FocusedCard(rowKey, rowIndex, item.id, itemIndex)
                                        }
                                    }
                                // 合成一行时里面也有“接下来”的，没有进度，不能移出“继续观看”
                                val started = item.resumePositionMillis != null
                                val openMenu = { onItemMenu(item, resuming && started, following && !started) }
                                val isNew = marksNew && item.id in uiState.newItems
                                when (row.style) {
                                    CardStyle.POSTER ->
                                        PosterCard(
                                            item,
                                            onClick = { onItemClick(item) },
                                            modifier = cardModifier,
                                            isNew = isNew,
                                            onLongClick = openMenu,
                                        )
                                    CardStyle.THUMB ->
                                        ThumbCard(
                                            item,
                                            onClick = { onItemClick(item) },
                                            modifier = cardModifier,
                                            isNew = isNew,
                                            onLongClick = openMenu,
                                        )
                                }
                            }
                            row.more?.let { more ->
                                item(key = MORE_KEY) {
                                    MoreCard(
                                        text = stringResource(R.string.home_row_more),
                                        landscape = row.style == CardStyle.THUMB,
                                        onClick = { onOpenRow(more) },
                                        modifier = Modifier
                                            .restorableFocus(memory = focusMemory, key = "$rowKey/$MORE_KEY")
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    focusedCard = FocusedCard(
                                                        rowKey,
                                                        rowIndex,
                                                        MORE_KEY,
                                                        row.items.size,
                                                    )
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val HEADER_KEY = "header"

/** 一行最后“查看全部”那张卡片的 key，不会和条目 ID 重复。 */
internal const val MORE_KEY = "more"

/** 焦点所在的卡片：在哪一行、第几张。“查看全部”那张的 [itemId] 是 [MORE_KEY]。 */
internal data class FocusedCard(val rowKey: String, val rowIndex: Int, val itemId: String, val itemIndex: Int) {

    /**
     * 内容换成 [rows]、右上角换成 [elsewhere] 后焦点该放到哪张卡片（行的 key 和条目 ID）；原来那张还在时返回 null，不用动。
     */
    fun replacementIn(rows: List<HomeRow>, elsewhere: List<ElsewhereItem> = emptyList()): Pair<String, String>? {
        if (rowKey == HEADER_KEY && elsewhere.any { it.playing.sessionId == itemId }) return null
        val lists = rows.filterIsInstance<HomeRow.Items>()
        val same = lists.firstOrNull { it.key == rowKey }
        if (same != null) {
            if (same.items.any { it.id == itemId } || (itemId == MORE_KEY && same.more != null)) return null
            return rowKey to same.items[itemIndex.coerceIn(same.items.indices)].id
        }
        // 整行没了，放到顶上来的那一行的第一张
        val next = lists.getOrNull(rowIndex.coerceIn(0, lists.lastIndex.coerceAtLeast(0))) ?: return null
        return next.key to next.items.first().id
    }
}

/** 首页背景图再压暗的程度：上面有一排排卡片标题，要看得清。 */
private const val BACKDROP_DIM = 0.45f

/** 首页还在读取时的占位：和读完以后一样的排版，卡片的位置先放灰色块，换成真内容时页面不跳。 */
@Composable
private fun HomeSkeleton(accountName: String, serverName: String) {
    // 还没有卡片，焦点先放在这里：不然看不出用户是还在等，还是已经移到左侧导航上了
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focus.tryRequestFocus()
    }
    Column(
        modifier = Modifier.fillMaxSize().focusRequester(focus).focusable(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeHeader(accountName = accountName, serverName = serverName)
        SkeletonRow(width = ThumbWidth, height = ThumbHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
    }
}

@Composable
private fun SkeletonRow(width: Dp, height: Dp) {
    val color = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                .size(SkeletonTitleWidth, SkeletonTitleHeight)
                .background(color, RoundedCornerShape(4.dp)),
        )
        // 和 CardRow 一样的边距和间隔。这一排按实际宽度排开（比屏幕宽），超出屏幕的部分裁掉
        Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
            Row(
                modifier = Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                repeat(SKELETON_CARDS) {
                    Box(modifier = Modifier.size(width, height).background(color, RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

private const val SKELETON_CARDS = 8
private val SkeletonTitleWidth = 120.dp
private val SkeletonTitleHeight = 18.dp

/** 离开首页时列表最上面那一项的 key 和偏移，[entryKey] 是这次进入页面时读到的值。 */
private class ListAnchor(val entryKey: String?, val entryOffset: Int)

/**
 * 按 key 记住列表的位置。LazyListState 离开页面时只按序号保存位置：
 * 离开期间上面多了几行（比如播放后多出“继续观看”），回来就会停在别的行上，
 * 记住的卡片不在屏幕上，焦点也恢复不了。
 */
@Composable
private fun rememberListAnchor(listState: LazyListState): ListAnchor {
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    // 先读出进入时的值，之后滚动会更新保存的值
    val anchor = remember { ListAnchor(key, offset) }
    LaunchedEffect(listState) {
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key to
                listState.firstVisibleItemScrollOffset
        }.collect { (visibleKey, visibleOffset) ->
            if (visibleKey is String) {
                key = visibleKey
                offset = visibleOffset
            }
        }
    }
    return anchor
}

/** 滚回 [index] 那一项，等它排好版再返回；[index] 小于 0 或已经在那里时不动。 */
private suspend fun LazyListState.scrollBackTo(index: Int, offset: Int) {
    if (index < 0 || (firstVisibleItemIndex == index && firstVisibleItemScrollOffset == offset)) return
    scrollToItem(index, offset)
    withTimeoutOrNull(LAYOUT_WAIT_MS) {
        snapshotFlow { layoutInfo.visibleItemsInfo.any { it.index == index } }.first { it }
    }
}

/** 滚动后最多等这么久让列表排好版。 */
private const val LAYOUT_WAIT_MS = 500L

@Composable
private fun HomeHeader(accountName: String, serverName: String, trailing: @Composable () -> Unit = {}) {
    // 换账号、退出登录在设置页
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.home_user_at_server, accountName, serverName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

/** 正在别的设备上看的一部，按一下在这台电视上接着看。 */
@Composable
private fun ElsewhereCard(shown: ElsewhereItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val item = shown.item
    val title = joinWithDot(listOfNotNull(seriesTitle(item) ?: workTitle(item), episodeCode(item)))
    val position = shown.playing.positionMillis
    val here = stringResource(R.string.home_elsewhere_continue)
    val spoken =
        spokenList(title, stringResource(R.string.home_elsewhere, shown.playing.deviceName, spokenTime(position)), here)
    ActionListItem(
        onClick = onClick,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                // 放不下时截掉的是最后的“在电视上接着看”
                text = joinWithDot(listOf(shown.playing.deviceName, positionText(position), here)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { KoiIcon(KoiIcons.PlayArrow, contentDescription = null, filled = true) },
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .spokenAs(spoken),
    )
}

private val ElsewhereCardWide = 360.dp

/** 两张并排时。 */
private val ElsewhereCardNarrow = 290.dp

@Composable
private fun RowTitle.text(): String = when (this) {
    RowTitle.ContinueWatching -> stringResource(R.string.home_row_continue_watching)
    RowTitle.NextUp -> stringResource(R.string.home_row_next_up)
    RowTitle.Favorites -> stringResource(R.string.home_row_favorites)
    RowTitle.Suggestions -> stringResource(R.string.home_row_suggestions)
    is RowTitle.Latest -> stringResource(R.string.home_row_latest, libraryName)
    is RowTitle.Custom -> name
}

private fun logoutLabel(loggingOut: Boolean): Int = if (loggingOut) R.string.home_logging_out else R.string.home_logout

@Preview(device = "id:tv_1080p")
@Composable
private fun HomePreview() {
    val episode = MediaItem(
        id = "1",
        type = MediaType.EPISODE,
        name = "出发",
        seriesName = "某部动画",
        seasonNumber = 1,
        episodeNumber = 3,
        progress = 0.4f,
    )
    val movie = MediaItem(id = "2", type = MediaType.MOVIE, name = "某部电影", productionYear = 2024)
    val series = MediaItem(id = "3", type = MediaType.SERIES, name = "某部剧", productionYear = 2023, unplayedCount = 5)
    KoiTheme {
        HomeScreenContent(
            uiState = HomeUiState(
                accountName = "小明",
                serverName = "家里的 NAS",
                content = HomeContent.Rows(
                    listOf(
                        HomeRow.Items("resume", RowTitle.ContinueWatching, CardStyle.THUMB, listOf(episode, movie)),
                        HomeRow.Items("latest", RowTitle.Latest("动画"), CardStyle.POSTER, listOf(series, movie)),
                    ),
                ),
            ),
            onItemClick = {},
            onItemMenu = { _, _, _ -> },
            onOpenRow = {},
            onRetry = {},
            onLogout = {},
        )
    }
}
