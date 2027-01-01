package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import io.github.gladtbam.koi.feature.settings.arrange.ArrangedRow
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.RowActionPanel
import io.github.gladtbam.koi.feature.settings.arrange.RowTexts
import io.github.gladtbam.koi.feature.settings.arrange.reveal

/** 侧栏的各项，按侧栏里的顺序；按下一项，从右侧选显示或不显示、上下移动，见 [SidebarPanel]。设置不在里面，不能藏起来。 */
internal fun LazyListScope.sidebarItems(
    items: List<SidebarItem>,
    focusMemory: FocusMemory,
    onEdit: (key: String) -> Unit,
) {
    item(key = "sidebar-title") { SectionTitle(stringResource(R.string.home_layout_sidebar)) }
    items(items, key = { itemKey(it.key) }) { item ->
        ActionListItem(
            onClick = { onEdit(item.key) },
            modifier = Modifier.restorableFocus(focusMemory, key = itemKey(item.key)),
            headlineContent = { Text(item.name()) },
            trailingContent = {
                Text(stringResource(if (item.shown) SIDEBAR_TEXTS.shown else SIDEBAR_TEXTS.hidden))
            },
        )
    }
}

/** 移动 [editing] 这一项以后让它还看得见。[hasDropped] 是“不再列出的剧”那一行在不在。 */
@Composable
internal fun KeepSidebarItemVisible(
    listState: LazyListState,
    state: HomeLayoutUiState.Ready?,
    editing: String?,
    hasDropped: Boolean,
) {
    val order = state?.sidebar?.map { it.key }
    LaunchedEffect(order) {
        val index = order?.indexOf(editing)?.takeIf { it >= 0 } ?: return@LaunchedEffect
        // 上面有：“首页”标题、首页的各行、合并的开关、不再列出的剧、“侧栏”标题
        val above = state.rows.size + (if (hasDropped) 1 else 0) + 3
        listState.reveal(itemKey(editing.orEmpty()), above = above + index - 1, isFirst = index == 0)
    }
}

/** 按下侧栏的一项（[editing] 是它的键）后打开的面板。 */
@Composable
internal fun SidebarPanel(
    items: List<SidebarItem>,
    editing: String?,
    onAction: (key: String, RowAction) -> Unit,
    onClose: () -> Unit,
) {
    val index = items.indexOfFirst { it.key == editing }
    if (index < 0) return
    val item = items[index]
    RowActionPanel(
        row = ArrangedRow(item.name(), item.shown, index, items.size),
        actions = RowAction.ARRANGING,
        texts = SIDEBAR_TEXTS,
        onAction = { onAction(item.key, it) },
        onClose = onClose,
    )
}

@Composable
private fun SidebarItem.name(): String = library?.name ?: stringResource(
    when (key) {
        SidebarKeys.SEARCH -> R.string.home_layout_sidebar_search
        SidebarKeys.HISTORY -> R.string.home_layout_sidebar_history
        SidebarKeys.SYNC_PLAY -> R.string.home_layout_sidebar_syncplay
        else -> R.string.home_layout_start_home
    },
)

private fun itemKey(key: String) = "sidebar/$key"

private val SIDEBAR_TEXTS = RowTexts(
    shown = R.string.home_layout_shown,
    hidden = R.string.home_layout_hidden,
    show = R.string.home_layout_sidebar_show,
    hide = R.string.home_layout_sidebar_hide,
)
