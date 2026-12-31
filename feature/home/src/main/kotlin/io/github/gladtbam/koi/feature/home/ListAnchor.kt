package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** 离开首页时列表最上面那一项的 key 和偏移，[entryKey] 是这次进入页面时读到的值。 */
internal class ListAnchor(val entryKey: String?, val entryOffset: Int)

/**
 * 按 key 记住列表的位置。LazyListState 离开页面时只按序号保存位置：
 * 离开期间上面多了几行（比如播放后多出“继续观看”），回来就会停在别的行上，
 * 记住的卡片不在屏幕上，焦点也恢复不了。
 */
@Composable
internal fun rememberListAnchor(listState: LazyListState): ListAnchor {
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
internal suspend fun LazyListState.scrollBackTo(index: Int, offset: Int) {
    if (index < 0 || (firstVisibleItemIndex == index && firstVisibleItemScrollOffset == offset)) return
    scrollToItem(index, offset)
    withTimeoutOrNull(LAYOUT_WAIT_MS) {
        snapshotFlow { layoutInfo.visibleItemsInfo.any { it.index == index } }.first { it }
    }
}

/** 滚动后最多等这么久让列表排好版。 */
private const val LAYOUT_WAIT_MS = 500L
