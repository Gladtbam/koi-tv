package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.WatchedItem
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.LoadingFocus
import io.github.gladtbam.koi.core.ui.LocalHeldScrolling
import io.github.gladtbam.koi.core.ui.PageFocus
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.playsOnPlayKey
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.time.Instant
import java.time.LocalDate
import java.util.Date

/**
 * 观看历史：当前账号看过和看了一半的电影、单集，按天列出。
 * 按下打开详情；按住确认键打开卡片菜单，可以重新播放、标记为没看过。
 */
@Composable
fun WatchHistoryScreen(
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WatchHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    WatchHistoryContent(
        uiState = uiState,
        onRetry = viewModel::retry,
        onLoadMore = viewModel::loadMore,
        onRetryLoadMore = viewModel::retryLoadMore,
        onOpenItem = onOpenItem,
        onItemMenu = onItemMenu,
        modifier = modifier,
    )
}

@Composable
internal fun WatchHistoryContent(
    uiState: WatchHistoryUiState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }
    val pageFocus = remember { PageFocus() }
    val takesFocus = pageFocus.takesFocus(uiState)
    Surface(
        modifier = modifier.fillMaxSize()
            .onFocusChanged { pageFocus.onChanged(it.hasFocus) }
            .announced(stringResource(R.string.library_history)),
    ) {
        LoadingFocus(
            pageFocus,
            loading = uiState == WatchHistoryUiState.Loading,
            takesFocus = takesFocus,
            holds = (uiState as? WatchHistoryUiState.Loaded)?.days?.isEmpty() != true,
        )
        Box(modifier = Modifier.fillMaxSize()) {
            FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
            Column {
                Column(
                    modifier = Modifier
                        .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                        .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp),
                ) {
                    Text(stringResource(R.string.library_history), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = stringResource(R.string.library_history_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (uiState) {
                    WatchHistoryUiState.Loading -> StatusMessage(
                        text = stringResource(R.string.library_loading),
                        loading = true,
                    )
                    is WatchHistoryUiState.Error -> LoadErrorMessage(uiState.error, onRetry, takesFocus = takesFocus)
                    is WatchHistoryUiState.Loaded -> if (uiState.days.isEmpty()) {
                        StatusMessage(text = stringResource(R.string.library_history_empty))
                    } else {
                        HistoryList(uiState, takesFocus, onLoadMore, onRetryLoadMore, onOpenItem, onItemMenu) {
                            focusedBackdrop = it
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryList(
    state: WatchHistoryUiState.Loaded,
    /** 显示出来时要不要把焦点放到第一项（或者上次那一项）上。 */
    takesFocus: Boolean,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onBackdrop: (ItemImage?) -> Unit,
) {
    val focusMemory = rememberFocusMemory()
    // 滚动位置跟着页面保存，从详情页返回时上次那一行还在屏幕上，焦点能直接放回去
    val listState = rememberLazyListState()
    val listFocus = remember { FocusRequester() }
    // 上次那一项没了（在详情页标记为没看过）、第一项又不在屏幕上时，放到屏幕上的某一项
    RestoreFocusEffect(focusMemory, Unit, onNotRestored = { listFocus.tryRequestFocus() }, takesFocus = takesFocus)
    val ids = remember(state.days) { state.days.flatMap { day -> day.items.map { it.item.id } } }
    var focusedIndex by remember { mutableIntStateOf(0) }
    var focusedId by remember { mutableStateOf<String?>(null) }
    val held = LocalHeldScrolling.current
    KeepFocusedInPlace(
        listState,
        keys = remember(state.days) {
            state.days.flatMap { day -> listOf(dayKey(day.date)) + day.items.map { it.item.id } }
        },
    ) {
        focusedId
    }
    LazyColumn(
        state = listState,
        // 从左侧导航回来时回到原来那一行
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(listFocus)
            .focusMemoryContainer(focusMemory)
            .refocusWhenGone(
                memory = focusMemory,
                replacement = { gone ->
                    when (gone) {
                        // 按了重试，按钮收起来了
                        LOAD_RETRY_KEY -> ids.lastOrNull().takeIf { !state.moreFailed }
                        in ids -> null
                        // 标记为没看过：放到顶上它位置的那一项
                        else -> ids.getOrNull(focusedIndex.coerceAtMost(ids.lastIndex))
                    }
                },
            )
            .returnFocusOnEnter(focusMemory),
        contentPadding = PaddingValues(
            // 行不能伸到标题左边：那里是导航的图标
            start = KoiDimens.SafeAreaHorizontal,
            end = KoiDimens.SafeAreaHorizontal,
            bottom = KoiDimens.SafeAreaVertical,
        ),
    ) {
        state.days.forEach { day ->
            item(key = dayKey(day.date)) { DateHeader(dayText(day.date, state.today), inset = 0.dp) }
            items(day.items, key = { it.item.id }) { watched ->
                val id = watched.item.id
                HistoryRow(
                    watched = watched,
                    onClick = { onOpenItem(id) },
                    onLongClick = { onItemMenu(watched.item) },
                    modifier = Modifier
                        .restorableFocus(focusMemory, id, isDefault = id == ids.first())
                        .onFocusChanged {
                            if (it.isFocused) {
                                val index = ids.indexOf(id)
                                focusedIndex = index
                                focusedId = id
                                onBackdrop(watched.item.backdrop)
                                val ahead = if (held.isHeld) LOAD_MORE_WITHIN_HELD else LOAD_MORE_WITHIN
                                if (index >= ids.size - ahead) onLoadMore()
                            }
                        },
                )
            }
        }
        if (state.moreFailed) {
            item(key = LOAD_RETRY_KEY) {
                LoadStatusRow(
                    failed = true,
                    failedText = stringResource(R.string.library_load_more_failed),
                    onRetry = onRetryLoadMore,
                    focusMemory = focusMemory,
                )
            }
        }
    }
}

/** 离底部不到这么多项时接着读下一页。 */
private const val LOAD_MORE_WITHIN = 10

/** 按住方向键时提前这么多，免得到了底停下来等。 */
private const val LOAD_MORE_WITHIN_HELD = 50

@Composable
private fun HistoryRow(
    watched: WatchedItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val item = watched.item
    val time = remember(watched.lastPlayed) { clockFormat(context).format(Date.from(watched.lastPlayed)) }
    DatedItemRow(
        item = item,
        supporting = joinWithDot(
            listOfNotNull(
                episodeCode(item),
                item.name.takeIf { item.seriesName != null && it.isNotBlank() },
                item.productionYear?.toString().takeIf { item.type == MediaType.MOVIE },
                item.resumePositionMillis
                    ?.let { stringResource(R.string.library_history_watched_to, positionText(it)) },
            ),
        ),
        trailing = time,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.playsOnPlayKey(item),
    )
}

@Composable
private fun dayText(date: LocalDate, today: LocalDate): String = dateHeader(
    date = date,
    today = today,
    relative = when (date) {
        today -> stringResource(R.string.library_upcoming_today)
        today.minusDays(1) -> stringResource(R.string.library_history_yesterday)
        else -> null
    },
)

@Preview(device = "id:tv_1080p")
@Composable
private fun WatchHistoryPreview() {
    val today = LocalDate.of(2026, 12, 22)
    fun episode(id: Int, resume: Long? = null) = WatchedItem(
        item = MediaItem(
            "$id",
            MediaType.EPISODE,
            "第 $id 话",
            seriesName = "某部剧",
            seasonNumber = 1,
            episodeNumber = id,
            resumePositionMillis = resume,
        ),
        lastPlayed = Instant.parse("2026-12-22T12:00:00Z"),
    )
    KoiTheme {
        WatchHistoryContent(
            uiState = WatchHistoryUiState.Loaded(
                today,
                listOf(
                    WatchedDay(today, listOf(episode(3, resume = 754_000), episode(2))),
                    WatchedDay(today.minusDays(1), listOf(episode(1))),
                ),
            ),
            onRetry = {},
            onLoadMore = {},
            onRetryLoadMore = {},
            onOpenItem = {},
            onItemMenu = {},
        )
    }
}
