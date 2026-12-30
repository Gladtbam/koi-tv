package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 网格里往上、往下移动一行。
 *
 * 那一行还没排出来时，Compose 只会一项一项地往后找，焦点跑到别的列上：连着按几下，
 * 或者海报大、一屏只有一行时就是这样。这里先滚到那一行，排出来了再把焦点放到同一列。
 */
internal class GridSteps(private val grid: LazyGridState) {

    /** 要去的那一项，还没排出来。它要加上 [requester]。 */
    var target by mutableStateOf<String?>(null)

    val requester = FocusRequester()

    /** 收到一次按键，[focused] 是焦点所在的那一项。返回 false 时交给 Compose 处理。 */
    fun onKey(event: KeyEvent, content: LibraryContent.Items, focused: String?): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val down = event.key == Key.DirectionDown
        if (!down && event.key != Key.DirectionUp) {
            target = null
            return false
        }
        val waiting = target != null
        val next = content.inNextRow(target ?: focused, down, grid.layoutInfo.maxSpan) ?: return waiting
        if (!waiting && grid.layoutInfo.visibleItemsInfo.any { it.key == next }) return false
        // 按住时等它排出来再走，不往前攒
        val held = event.nativeKeyEvent.repeatCount > 0
        if (!held || (!waiting && !grid.isScrollInProgress)) target = next
        return true
    }

    /** [from] 下一行（或上一行）同一列的那一项，最后一行没排满时是最后一项；没有那一行时为 null。 */
    private fun LibraryContent.Items.inNextRow(from: String?, down: Boolean, columns: Int): String? {
        val index = items.indexOfFirst { it.id == from }
        if (index < 0 || columns <= 0) return null
        val next = if (down) index + columns else index - columns
        val hasRow = if (down) index / columns < items.lastIndex / columns else next >= 0
        return if (hasRow) items[next.coerceAtMost(items.lastIndex)].id else null
    }
}

@Composable
internal fun rememberGridSteps(grid: LazyGridState, content: LibraryContent.Items): GridSteps {
    val steps = remember(grid) { GridSteps(grid) }
    val currentContent by rememberUpdatedState(content)
    val target = steps.target
    if (target != null) {
        LaunchedEffect(target) {
            try {
                val index = currentContent.gridIndexOf(target)
                if (index < 0) return@LaunchedEffect
                // 和焦点平时停的位置差不多，放上焦点以后不用再滚
                val top = -(grid.layoutInfo.viewportSize.height * FOCUS_AT).toInt()
                grid.animateScrollToItem(index, top)
                // 滚的时候前面又读到了一页：滚到的是原来那个位置，现在上面是别的
                val moved = currentContent.gridIndexOf(target)
                if (moved >= 0 && moved != index) grid.scrollToItem(moved, top)
                withFrameNanos { }
                steps.requester.tryRequestFocus()
            } finally {
                // 滚到一半用鼠标拖了一下也会到这里；已经换了目标的不动
                if (steps.target == target) steps.target = null
            }
        }
    }
    return steps
}

/** 电视上 Compose 把获得焦点的那一项滚到这个高度。 */
private const val FOCUS_AT = 0.3f
