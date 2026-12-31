package io.github.gladtbam.koi.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch

/**
 * 往下翻远了（[isFar]）时按返回键先回到最上面，再按一次才离开这一页。没翻远、焦点不在这里（比如在左侧导航上）时
 * 不管返回键，照原来的处理。[toTop] 滚到最上面，并把焦点放过去。
 */
@Composable
fun Modifier.backToTop(isFar: () -> Boolean, toTop: suspend () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val currentIsFar by rememberUpdatedState(isFar)
    var hasFocus by remember { mutableStateOf(false) }
    val handles by remember { derivedStateOf { hasFocus && currentIsFar() } }
    BackHandler(enabled = handles) { scope.launch { toTop() } }
    return onFocusChanged { hasFocus = it.hasFocus }
}

/** 最上面已经在一整屏以外。 */
val LazyListState.isPageAway: Boolean
    get() = layoutInfo.visibleItemsInfo.size.let { it in 1..firstVisibleItemIndex }

/** 同上，按格子算。 */
val LazyGridState.isPageAway: Boolean
    get() = layoutInfo.visibleItemsInfo.size.let { it in 1..firstVisibleItemIndex }
