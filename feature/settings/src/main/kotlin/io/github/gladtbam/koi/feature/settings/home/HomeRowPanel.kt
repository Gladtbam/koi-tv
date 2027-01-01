package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.RenameDialog

/**
 * 按下首页的一行（[editing] 是它的 key）后打开的面板：显示或不显示、上下移动、改名和移除。
 * 移除前先用 [onRemoving] 告诉顶上它位置的是哪一行。
 */
@Composable
internal fun HomeRowPanel(
    rows: List<HomeRowItem>,
    editing: String?,
    onAction: (key: String, HomeRowAction) -> Unit,
    onRename: (key: String, name: String) -> Unit,
    onRemoving: (next: String) -> Unit,
    onClose: () -> Unit,
) {
    var renaming by remember { mutableStateOf<HomeRowItem?>(null) }
    val index = rows.indexOfFirst { it.key == editing }
    if (index >= 0) {
        val row = rows[index]
        ChoicePanel(
            title = rowName(row),
            options = row.actions,
            isSelected = { false },
            label = { actionLabel(it, row.shown) },
            onSelect = {
                if (it == HomeRowAction.REMOVE) onRemoving((rows.getOrNull(index + 1) ?: rows[index - 1]).key)
                if (it == HomeRowAction.RENAME) {
                    onClose()
                    renaming = row
                } else {
                    onAction(row.key, it)
                }
            },
            onDismiss = onClose,
            description = joinWithDot(
                listOf(
                    stringResource(R.string.home_layout_position, index + 1, rows.size),
                    stringResource(if (row.shown) R.string.home_layout_shown else R.string.home_layout_hidden),
                ),
            ),
            // 留着面板可以连续移动；后面不变暗，看得到这一行移到了哪
            closeOnSelect = false,
            dimBehind = false,
            showSelection = false,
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
