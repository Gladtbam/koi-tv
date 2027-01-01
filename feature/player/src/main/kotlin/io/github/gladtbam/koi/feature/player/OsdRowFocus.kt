package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 控制栏下方按下键进入的几排，从上到下。 */
internal enum class OsdRow { CHAPTERS, EPISODES }

/** 一排的列表位置和“当前那一项”的焦点。进入这一排时滚到当前项，把焦点给它。 */
@Stable
internal class OsdRowFocus(private val current: Int) {
    val listState = LazyListState(firstVisibleItemIndex = firstVisible())
    val currentFocus = FocusRequester()

    suspend fun enter() {
        listState.scrollToItem(firstVisible())
        // 等一帧，让滚过来的那一项挂上焦点请求器
        withFrameNanos { }
        currentFocus.tryRequestFocus()
    }

    /** 当前项的前一项排在最左边，当前项一定排在屏幕上。 */
    private fun firstVisible() = (current - 1).coerceAtLeast(0)
}
