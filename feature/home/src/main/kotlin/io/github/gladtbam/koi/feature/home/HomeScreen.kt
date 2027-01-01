package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.LoadingFocus
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.PageFocus
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.backToTop
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.isPageAway
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
    val takesFocus = pageFocus.takesFocus(uiState.content::class)
    // 简洁界面的侧栏里没有媒体库
    val simple = LocalInterfaceEffects.current.simple
    Surface(
        modifier = modifier.fillMaxSize().onFocusChanged {
            pageFocus.onChanged(it.hasFocus)
        }.announced(stringResource(R.string.home_title)),
    ) {
        val hasButtons = uiState.content != HomeContent.NothingToShow && uiState.content != HomeContent.AllRowsHidden
        LoadingFocus(pageFocus, uiState.content == HomeContent.Loading, takesFocus, holds = hasButtons)
        when (val content = uiState.content) {
            HomeContent.Loading -> HomeSkeleton(uiState.accountName, uiState.serverName)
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
                takesFocus = takesFocus,
            )
            is HomeContent.Error -> LoadErrorMessage(
                error = content.error,
                onRetry = onRetry,
                secondaryAction = StatusAction(stringResource(logoutLabel(uiState.loggingOut)), onLogout),
                takesFocus = takesFocus,
            )
            is HomeContent.Rows -> HomeRows(
                uiState = uiState,
                rows = content.rows,
                onItemClick = onItemClick,
                onItemMenu = onItemMenu,
                onOpenRow = onOpenRow,
                elsewhere = elsewhere,
                onTakeOver = onTakeOver,
                takesFocus = takesFocus,
            )
        }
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
    val firstRow = remember { FocusRequester() }
    // 之后内容刷新时不再恢复：焦点可能已经移到左侧导航上了。焦点所在的卡片没了时见下面的 refocusWhenGone
    RestoreFocusEffect(focusMemory, Unit, takesFocus = takesFocus) {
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

    val focus = remember { HomeFocus() }
    // 内容在后台刷新时，正在看的那一行、那一张都不动
    KeepFocusedInPlace(
        listState,
        keys = remember(rows) {
            listOf(HEADER_KEY) + rows.map { it.key }
        },
    ) { focus.card?.rowKey }
    Box(modifier = Modifier.fillMaxSize()) {
        FollowingBackdrop(focus.backdrop, dim = BACKDROP_DIM)
        LazyColumn(
            // 从左侧导航回来时回到原来那一行（行里再回到原来那张卡片）
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .backToTop(isFar = { listState.isPageAway }) {
                    listState.scrollBackTo(0, 0)
                    firstRow.tryRequestFocus()
                }
                .refocusWhenGone(
                    memory = focusMemory,
                    replacement = { focus.card?.replacementIn(rows, elsewhere)?.let { (row, item) -> "$row/$item" } },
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
                HomeHeader(uiState.accountName, uiState.serverName, showsClock = elsewhere.size < 2) {
                    ElsewhereCards(elsewhere, focusMemory, focus, onTakeOver)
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
                    is HomeRow.Items -> HomeCardRow(
                        row = row,
                        rowIndex = rowIndex,
                        newItems = uiState.newItems,
                        focusMemory = focusMemory,
                        focus = focus,
                        onItemClick = onItemClick,
                        onItemMenu = onItemMenu,
                        onOpenRow = onOpenRow,
                        modifier = if (rowIndex == 0) Modifier.focusRequester(firstRow) else Modifier,
                    )
                }
            }
        }
    }
}

/** 首页背景图再压暗的程度：上面有一排排卡片标题，要看得清。 */
private const val BACKDROP_DIM = 0.45f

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
