package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.LibraryCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import io.github.gladtbam.koi.core.ui.R as UiR

@Composable
fun HomeScreen(
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreenContent(
        uiState = uiState,
        onItemClick = onItemClick,
        onLibraryClick = onLibraryClick,
        onRetry = viewModel::refresh,
        onLogout = viewModel::logout,
        modifier = modifier,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        when (val content = uiState.content) {
            HomeContent.Loading -> StatusMessage(text = stringResource(R.string.home_loading))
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
                onLibraryClick = onLibraryClick,
                onLogout = onLogout,
            )
        }
    }
}

@Composable
private fun HomeRows(
    uiState: HomeUiState,
    rows: List<HomeRow>,
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    onLogout: () -> Unit,
) {
    // 第一次进入时焦点在第一张卡片上，而不是顶部的按钮；从详情页返回时回到原来那张卡片
    val focusMemory = rememberFocusMemory()
    val listState = rememberLazyListState()
    val anchor = rememberListAnchor(listState)
    RestoreFocusEffect(focusMemory, rows) {
        val index = when (val key = anchor.entryKey) {
            null -> -1
            HEADER_KEY -> 0
            else -> rows.indexOfFirst { it.key == key }.let { if (it < 0) -1 else it + 1 }
        }
        listState.scrollBackTo(index, anchor.entryOffset)
    }

    LazyColumn(
        modifier = Modifier.focusMemoryContainer(focusMemory),
        state = listState,
        contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = HEADER_KEY) {
            HomeHeader(
                userName = uiState.userName,
                serverName = uiState.serverName,
                loggingOut = uiState.loggingOut,
                onLogout = onLogout,
                modifier = Modifier.restorableFocus(focusMemory, key = "logout"),
            )
        }
        itemsIndexed(rows, key = { _, row -> row.key }) { rowIndex, row ->
            when (row) {
                is HomeRow.Items -> CardRow(title = row.title.text()) {
                    itemsIndexed(row.items, key = { _, item -> item.id }) { itemIndex, item ->
                        val cardModifier = Modifier.restorableFocus(
                            memory = focusMemory,
                            key = "${row.key}/${item.id}",
                            isDefault = rowIndex == 0 && itemIndex == 0,
                        )
                        when (row.style) {
                            CardStyle.POSTER -> PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                            CardStyle.THUMB -> ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                        }
                    }
                }
                is HomeRow.Libraries -> CardRow(title = stringResource(R.string.home_row_libraries)) {
                    itemsIndexed(row.libraries, key = { _, library -> library.id }) { itemIndex, library ->
                        LibraryCard(
                            library,
                            onClick = { onLibraryClick(library) },
                            modifier = Modifier.restorableFocus(
                                memory = focusMemory,
                                key = "${row.key}/${library.id}",
                                isDefault = rowIndex == 0 && itemIndex == 0,
                            ),
                        )
                    }
                }
            }
        }
    }
}

private const val HEADER_KEY = "header"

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
private fun HomeHeader(
    userName: String,
    serverName: String,
    loggingOut: Boolean,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.home_user_at_server, userName, serverName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onLogout, modifier = modifier) {
            Text(text = stringResource(logoutLabel(loggingOut)))
        }
    }
}

/** 一行卡片。离开这一行再回来时，焦点回到上次停留的卡片。 */
@Composable
private fun CardRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer(),
            // 上下留出空间，卡片获得焦点放大时不会被裁掉
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
private fun RowTitle.text(): String = when (this) {
    RowTitle.ContinueWatching -> stringResource(R.string.home_row_continue_watching)
    RowTitle.NextUp -> stringResource(R.string.home_row_next_up)
    is RowTitle.Latest -> stringResource(R.string.home_row_latest, libraryName)
}

private fun logoutLabel(loggingOut: Boolean): Int =
    if (loggingOut) R.string.home_logging_out else R.string.home_logout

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
                userName = "小明",
                serverName = "家里的 NAS",
                content = HomeContent.Rows(
                    listOf(
                        HomeRow.Items("resume", RowTitle.ContinueWatching, CardStyle.THUMB, listOf(episode, movie)),
                        HomeRow.Libraries(
                            listOf(
                                MediaLibrary("a", "电影", LibraryType.MOVIES, image = null),
                                MediaLibrary("b", "动画", LibraryType.TV_SHOWS, image = null),
                            ),
                        ),
                        HomeRow.Items("latest", RowTitle.Latest("动画"), CardStyle.POSTER, listOf(series, movie)),
                    ),
                ),
            ),
            onItemClick = {},
            onLibraryClick = {},
            onRetry = {},
            onLogout = {},
        )
    }
}
