package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.RenameDialog
import io.github.gladtbam.koi.feature.settings.arrange.ArrangedRow
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.RowActionPanel
import io.github.gladtbam.koi.feature.settings.arrange.RowTexts

/**
 * 按下首页的一行（[editing] 是它的 key）后打开的面板：显示或不显示、用海报还是横图、上下移动、改名和移除。
 * 移除前先用 [onRemoving] 告诉顶上它位置的是哪一行。
 */
@Composable
internal fun HomeRowPanel(
    rows: List<HomeRowItem>,
    editing: String?,
    onAction: (key: String, RowAction) -> Unit,
    onRename: (key: String, name: String) -> Unit,
    onRemoving: (next: String) -> Unit,
    onClose: () -> Unit,
) {
    var renaming by remember { mutableStateOf<HomeRowItem?>(null) }
    val index = rows.indexOfFirst { it.key == editing }
    if (index >= 0) {
        val row = rows[index]
        RowActionPanel(
            row = ArrangedRow(rowName(row), row.shown, index, rows.size, row.landscape == true),
            actions = row.actions,
            texts = HOME_ROW_TEXTS,
            onAction = {
                if (it == RowAction.REMOVE) onRemoving((rows.getOrNull(index + 1) ?: rows[index - 1]).key)
                if (it == RowAction.RENAME) {
                    onClose()
                    renaming = row
                } else {
                    onAction(row.key, it)
                }
            },
            onClose = onClose,
        )
    }
    renaming?.let { row ->
        RenameDialog(
            name = row.name.orEmpty(),
            placeholder = row.name.orEmpty(),
            onSave = {
                onRename(row.key, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
}

private val HOME_ROW_TEXTS = RowTexts(
    shown = R.string.home_layout_shown,
    hidden = R.string.home_layout_hidden,
    show = R.string.home_layout_action_show,
    hide = R.string.home_layout_action_hide,
)
