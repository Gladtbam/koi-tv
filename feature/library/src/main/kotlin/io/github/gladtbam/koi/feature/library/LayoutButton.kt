package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.AssistChip
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.SwitchListItem

/**
 * 标题栏上的“布局”按钮：写着现在的布局，按下从右侧选。[landscape] 是家庭视频这类本来就用横图的库，没有海报可选。
 * [grouped] 是同一合集的电影现在合没合成一张；不能合的库为 null，没有这个开关。[groupingChosen] 是用户选过，不是照服务器的。
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LayoutButton(
    layout: LibraryLayout,
    landscape: Boolean,
    grouped: Boolean?,
    groupingChosen: Boolean,
    onChange: ((LibraryView) -> LibraryView) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val options = if (landscape) listOf(LibraryLayout.POSTERS, LibraryLayout.LIST) else LAYOUTS
    val selected = layout.takeIf { it in options } ?: LibraryLayout.POSTERS
    AssistChip(onClick = { open = true }, modifier = modifier) {
        Text(stringResource(R.string.library_layout_by, stringResource(selected.label(landscape))))
    }
    if (!open) return
    ChoicePanel(
        title = stringResource(R.string.library_layout),
        options = options,
        isSelected = { it == selected },
        label = { stringResource(it.label(landscape)) },
        optionDetail = { option ->
            when (option) {
                LibraryLayout.LIST -> stringResource(R.string.library_layout_list_detail)
                LibraryLayout.LANDSCAPE -> stringResource(R.string.library_layout_landscape_detail)
                LibraryLayout.POSTERS -> null
            }
        },
        onSelect = { chosen -> onChange { it.copy(layout = chosen) } },
        onDismiss = { open = false },
        footer = {
            if (grouped != null) {
                item(key = "group") {
                    SwitchListItem(
                        checked = grouped,
                        onClick = { onChange { it.copy(groupCollections = !grouped) } },
                        headlineContent = { Text(stringResource(R.string.library_group_collections)) },
                        supportingContent = {
                            Column {
                                Text(stringResource(R.string.library_group_collections_detail))
                                if (!groupingChosen) Text(stringResource(R.string.library_group_collections_default))
                            }
                        },
                    )
                }
            }
        },
    )
}

/** 面板里的顺序。 */
private val LAYOUTS = listOf(LibraryLayout.POSTERS, LibraryLayout.LANDSCAPE, LibraryLayout.LIST)

private fun LibraryLayout.label(landscape: Boolean): Int = when (this) {
    LibraryLayout.POSTERS -> if (landscape) R.string.library_layout_landscape else R.string.library_layout_posters
    LibraryLayout.LANDSCAPE -> R.string.library_layout_landscape
    LibraryLayout.LIST -> R.string.library_layout_list
}
