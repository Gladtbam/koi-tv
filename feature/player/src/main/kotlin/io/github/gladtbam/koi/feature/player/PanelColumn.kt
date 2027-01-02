package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.SidePanelWidth
import io.github.gladtbam.koi.core.ui.announced

/**
 * 播放页右侧面板的外框，[title] 给读屏在打开时念，面板里的标题由 [content] 自己放。
 *
 * 选了以后上面会多出或少掉几行（打开字幕后才有字幕时间、大小），焦点所在的一行留在屏幕上原来的位置。
 * 焦点所在的一行没了时调用 [onFocusedRowGone]。
 */
@Composable
internal fun PanelColumn(
    title: String,
    modifier: Modifier,
    state: LazyListState = rememberLazyListState(),
    onFocusedRowGone: () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val focused = remember { FocusedRow() }
    // 先只数一遍有哪些行。一样时用原来的那份：KeepFocusedInPlace 看是不是同一份来判断变没变
    val keys = RowKeys().apply(content).keys.let { now -> remember(now) { now } }
    KeepFocusedInPlace(state, keys) { focused.key }
    val currentOnFocusedRowGone by rememberUpdatedState(onFocusedRowGone)
    LaunchedEffect(keys) {
        val key = focused.key ?: return@LaunchedEffect
        if (key in keys) return@LaunchedEffect
        withFrameNanos { }
        currentOnFocusedRowGone()
    }
    LazyColumn(
        state = state,
        modifier = modifier
            .fillMaxHeight()
            .width(SidePanelWidth + KoiDimens.PanelInset)
            .announced(title)
            .blocksPointer()
            .background(KoiTheme.colors.playerSidePanel),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp + KoiDimens.PanelInset,
            top = KoiDimens.SafeAreaVertical,
            bottom = KoiDimens.SafeAreaVertical,
        ),
        content = { FocusTrackingRows(this, focused).content() },
    )
}

/** 焦点最后在哪一行上。那一行没了也还记着，才知道焦点是跟着它一起没的。 */
private class FocusedRow {
    var key: Any? = null
}

/** 不排版，只记下各行的 key，没写的按顺序编号。 */
private class RowKeys : LazyListScope {
    val keys = mutableListOf<Any>()

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        keys += key ?: keys.size
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        repeat(count) { keys += key?.invoke(it) ?: keys.size }
    }

    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.(Int) -> Unit) =
        item(key, contentType) { content(0) }
}

/** 照样排版，另外记下焦点到了哪一行。没写 key 的行不记。 */
private class FocusTrackingRows(private val rows: LazyListScope, private val focused: FocusedRow) :
    LazyListScope by rows {

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val focused = focused
        rows.item(key, contentType) { Tracked(key, focused) { content() } }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val focused = focused
        rows.items(count, key, contentType) { index -> Tracked(key?.invoke(index), focused) { itemContent(index) } }
    }
}

@Composable
private fun Tracked(key: Any?, focused: FocusedRow, content: @Composable () -> Unit) {
    Box(Modifier.onFocusChanged { if (it.hasFocus && key != null) focused.key = key }) { content() }
}
