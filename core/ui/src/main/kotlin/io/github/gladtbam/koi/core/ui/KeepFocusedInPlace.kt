package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * 列表的内容在后台刷新后，焦点所在的那一项留在屏幕上原来的位置。
 *
 * 不管的话 Compose 让屏幕上的第一项留在原位：它被移到了别处（比如“继续观看”里刚在别的设备上看过的排到最前面），
 * 整行就跟着跳走；它和焦点之间多了几项，焦点又会被挤出屏幕。
 *
 * 焦点不在这个列表里、列表又停在最前面时，刷新后也停在最前面，新加的才看得到。
 *
 * [keys] 是列表里全部项的 key，用 remember 记着，内容变了才换一份；[focusedKey] 是焦点所在那一项的 key，不在列表里时返回 null。
 */
@Composable
fun KeepFocusedInPlace(state: LazyListState, keys: List<Any>, focusedKey: () -> Any?) {
    val last = remember(state) { LastKeys() }
    // 重组完、排版之前做：排版时直接按新的位置排，画面不会先跳一下再回来
    SideEffect {
        // 正在滚动时不管：打断了的话，焦点可能停在屏幕边上
        if (!last.changedTo(keys) || state.isScrollInProgress) return@SideEffect
        scrollToKeep(
            shown = state.layoutInfo.visibleItemsInfo.map { ShownItem(it.key, it.index, it.offset) },
            atStart = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0,
            keys = keys,
            focusedKey = focusedKey(),
        )?.let { state.requestScrollToItem(it.index, it.offset) }
    }
}

/** 和列表的一样，用在网格上。 */
@Composable
fun KeepFocusedInPlace(state: LazyGridState, keys: List<Any>, focusedKey: () -> Any?) {
    val last = remember(state) { LastKeys() }
    SideEffect {
        if (!last.changedTo(keys) || state.isScrollInProgress) return@SideEffect
        val layout = state.layoutInfo
        scrollToKeep(
            shown = layout.visibleItemsInfo.map { ShownItem(it.key, it.index, it.offset.y) },
            atStart = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0,
            keys = keys,
            focusedKey = focusedKey(),
            perLine = layout.maxSpan,
        )?.let { state.requestScrollToItem(it.index, it.offset) }
    }
}

private class LastKeys {
    private var keys: List<Any>? = null

    /** 第一次显示出来不算变了。 */
    fun changedTo(new: List<Any>): Boolean {
        val old = keys
        keys = new
        return old != null && old !== new
    }
}

/** 刷新之前屏幕上的一项：在列表里是第几项，离列表开头多少像素。 */
internal data class ShownItem(val key: Any, val index: Int, val offset: Int)

/** 滚到第 [index] 项，它的开头滚出去 [offset] 像素；负数是还没到开头。 */
internal data class KeepScroll(val index: Int, val offset: Int)

/**
 * 内容换成 [keys] 后要滚到哪里；不用滚，或者 Compose 自己就会停在对的位置时返回 null。
 * [perLine] 是网格一行有几项：前面多出不满一行时，焦点那一项会换到别的列，也可能换行。
 */
internal fun scrollToKeep(
    shown: List<ShownItem>,
    atStart: Boolean,
    keys: List<Any>,
    focusedKey: Any?,
    perLine: Int = 1,
): KeepScroll? {
    val first = shown.firstOrNull() ?: return null
    val focused = shown.firstOrNull { it.key == focusedKey }
    if (focused == null) {
        return if (atStart && keys.isNotEmpty() && keys.first() != first.key) {
            KeepScroll(0, 0)
        } else {
            null
        }
    }
    val index = keys.indexOf(focused.key)
    if (index < 0) return null
    // 屏幕上的第一项到焦点之间没变：Compose 停在第一项上，焦点也就没动
    val between = shown.takeWhile { it.index <= focused.index }.map { it.key }
    val from = index - between.lastIndex
    val same = from >= 0 && (index - focused.index) % maxOf(perLine, 1) == 0 && keys.subList(from, index + 1) == between
    return if (same) null else KeepScroll(index, -focused.offset)
}
