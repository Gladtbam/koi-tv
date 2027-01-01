package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.workTitle
import io.github.gladtbam.koi.feature.settings.R

/** 在卡片菜单里选了“不再列出这部剧”的 [series]，按下后从右侧选一部重新列出。 */
@Composable
internal fun DroppedSeriesRow(series: List<MediaItem>, onRestore: (id: String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.home_layout_dropped)
    ActionListItem(
        // 一部都没有了也可以按，只是什么都不做：变成不可用的话，焦点会跳走
        onClick = { open = series.isNotEmpty() },
        modifier = modifier,
        headlineContent = { Text(title) },
        supportingContent = { Text(stringResource(R.string.home_layout_dropped_detail)) },
        trailingContent = {
            Text(
                if (series.isEmpty()) {
                    stringResource(R.string.home_layout_dropped_none)
                } else {
                    pluralStringResource(R.plurals.home_layout_dropped_count, series.size, series.size)
                },
            )
        },
    )
    if (open) {
        ChoicePanel(
            title = title,
            options = series,
            isSelected = { false },
            label = { workTitle(it) },
            onSelect = { onRestore(it.id) },
            onDismiss = { open = false },
            description = stringResource(R.string.home_layout_dropped_choose),
            showSelection = false,
        )
    }
}
