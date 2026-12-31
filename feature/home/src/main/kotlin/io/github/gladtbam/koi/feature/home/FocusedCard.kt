package io.github.gladtbam.koi.feature.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import kotlinx.coroutines.flow.first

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

/** 焦点所在的卡片，和跟着它换的背景图。 */
@Stable
internal class HomeFocus {
    var card by mutableStateOf<FocusedCard?>(null)

    /** 焦点停稳了才换，快速划过时不加载中间那些图，见 [FollowingBackdrop]。 */
    var backdrop by mutableStateOf<ItemImage?>(null)
}
