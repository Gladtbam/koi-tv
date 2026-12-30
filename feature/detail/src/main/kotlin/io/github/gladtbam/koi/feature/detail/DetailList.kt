package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.ui.paced
import kotlinx.coroutines.launch

/**
 * 详情页的纵向列表：上下留出安全区，各部分自己处理左右边距，横向列表才能贴到屏幕边缘。
 *
 * 电视上列表默认把获得焦点的那一项滚到离顶部约三成的地方，详情页一打开焦点在“播放”上，
 * 整页就往上滚，标题被切掉一半。这里改成只在焦点项看不全时才滚，滚到刚好看全为止，
 * 上下留出安全边距，免得贴着屏幕边缘的那一行被电视的过扫描切掉。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailList(state: LazyListState, content: LazyListScope.() -> Unit) {
    val marginPx = with(LocalDensity.current) { KoiDimens.SafeAreaVertical.toPx() }
    val bringIntoView = remember(marginPx) { minimalBringIntoView(marginPx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView.paced()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** 焦点项在上下边距以内就不滚；超出时滚到刚好进到边距以内，比这段空间还高时对齐上边距。 */
@OptIn(ExperimentalFoundationApi::class)
private fun minimalBringIntoView(marginPx: Float) = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = marginPx
        val bottom = containerSize - marginPx
        val trailing = offset + size
        return when {
            offset >= top && trailing <= bottom -> 0f
            offset < top || size > bottom - top -> offset - top
            else -> trailing - bottom
        }
    }
}

/**
 * 焦点移进这一块时把整块滚进屏幕。焦点所在的卡片只要求把卡片本身滚进来，
 * 往下移时卡片下面的名字和标题会被切在屏幕外面。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.showWholeOnFocus(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    return bringIntoViewRequester(requester)
        .onFocusChanged { if (it.hasFocus) scope.launch { requester.bringIntoView() } }
}

/**
 * 焦点回到最上面的标题和按钮时，整页滚回顶部：只把按钮滚进屏幕的话，上面的标题还是被切掉的。
 */
@Composable
internal fun Modifier.scrollToTopOnFocus(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return onFocusChanged { if (it.hasFocus) scope.launch { state.animateScrollToItem(0) } }
}
