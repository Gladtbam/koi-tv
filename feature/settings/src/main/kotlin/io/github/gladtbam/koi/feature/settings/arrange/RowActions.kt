package io.github.gladtbam.koi.feature.settings.arrange

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.feature.settings.R

/** 对用户自己排的一列里的一行能做的事，比如首页的行、控制栏的按钮。[PICTURES] 只有首页上的海报行才有，[RENAME]、[REMOVE] 只有首页上自己加的行才有。 */
internal enum class RowAction {
    TOGGLE,

    /** 在海报和横图之间换。 */
    PICTURES,
    MOVE_UP,
    MOVE_DOWN,
    MOVE_TOP,
    MOVE_BOTTOM,
    RENAME,
    REMOVE,
    ;

    companion object {
        val ARRANGING = listOf(TOGGLE, MOVE_UP, MOVE_DOWN, MOVE_TOP, MOVE_BOTTOM)
    }
}

/** 从第 [index] 个移到哪里；不是移动的返回 null。移过头的由保存的地方按两头算。 */
internal fun RowAction.target(index: Int): Int? = when (this) {
    RowAction.MOVE_UP -> index - 1
    RowAction.MOVE_DOWN -> index + 1
    RowAction.MOVE_TOP -> 0
    RowAction.MOVE_BOTTOM -> Int.MAX_VALUE
    RowAction.TOGGLE, RowAction.PICTURES, RowAction.RENAME, RowAction.REMOVE -> null
}

/** 各行显示着、没显示时怎么写，[show]、[hide] 是改过来的那一项。 */
internal class RowTexts(
    @param:StringRes val shown: Int,
    @param:StringRes val hidden: Int,
    @param:StringRes val show: Int,
    @param:StringRes val hide: Int,
)

/** 正在排的一行：第 [index] 个，一共 [count] 个。 */
internal class ArrangedRow(
    val name: String,
    val shown: Boolean,
    val index: Int,
    val count: Int,
    /** 海报行现在用的是不是横图；没有 [RowAction.PICTURES] 的行用不到。 */
    val landscape: Boolean = false,
)

/**
 * 按下一行后从右侧打开的面板，列出能做的 [actions]。按下后不收起，可以连续移动；后面也不变暗，看得到这一行移到了哪。
 */
@Composable
internal fun RowActionPanel(
    row: ArrangedRow,
    actions: List<RowAction>,
    texts: RowTexts,
    onAction: (RowAction) -> Unit,
    onClose: () -> Unit,
) = ChoicePanel(
    title = row.name,
    options = actions,
    isSelected = { false },
    label = { actionLabel(it, if (row.shown) texts.hide else texts.show, row.landscape) },
    onSelect = onAction,
    onDismiss = onClose,
    description = joinWithDot(
        listOf(
            stringResource(R.string.arrange_position, row.index + 1, row.count),
            stringResource(if (row.shown) texts.shown else texts.hidden),
        ),
    ),
    closeOnSelect = false,
    dimBehind = false,
    showSelection = false,
)

@Composable
private fun actionLabel(action: RowAction, @StringRes toggle: Int, landscape: Boolean): String = stringResource(
    when (action) {
        RowAction.TOGGLE -> toggle
        RowAction.PICTURES ->
            if (landscape) R.string.home_layout_action_posters else R.string.home_layout_action_landscape
        RowAction.MOVE_UP -> R.string.arrange_up
        RowAction.MOVE_DOWN -> R.string.arrange_down
        RowAction.MOVE_TOP -> R.string.arrange_top
        RowAction.MOVE_BOTTOM -> R.string.arrange_bottom
        RowAction.RENAME -> R.string.account_names_rename
        RowAction.REMOVE -> R.string.home_layout_action_remove
    },
)

/**
 * 移动后列表按原来第一个看得见的行保持位置，移动的那一行 [key] 可能被挡住：让它完整露出来。
 * [above] 是它上面那一项在列表里的位置；[isFirst] 为 true 时那一项是标题，也一起露出来。
 */
internal suspend fun LazyListState.reveal(key: Any, above: Int, isFirst: Boolean) {
    withFrameNanos { }
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    val fullyVisible = item != null && item.offset >= 0 && item.offset + item.size <= layoutInfo.viewportEndOffset
    if (!fullyVisible || isFirst) animateScrollToItem(above)
}
