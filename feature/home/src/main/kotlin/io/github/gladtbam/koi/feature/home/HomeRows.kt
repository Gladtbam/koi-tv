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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.backToTop
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.isPageAway
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.flow.map

/** 首页的各行，最上面是账号名和正在别的设备上播放的。 */
@Composable
internal fun HomeRows(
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
