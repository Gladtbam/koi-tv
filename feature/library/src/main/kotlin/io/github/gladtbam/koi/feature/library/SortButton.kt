package io.github.gladtbam.koi.feature.library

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
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.ui.ChoicePanel

/** 标题栏上的“排序”按钮：写着现在的排序，按下从右侧选。 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SortButton(
    kind: BrowseKind,
    sort: BrowseSort,
    onSelect: (BrowseSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    // 不是筛选条件，用没有选中状态的 AssistChip，读屏不会念“未选择”
    AssistChip(onClick = { open = true }, modifier = modifier) {
        Text(stringResource(R.string.library_sort_by, stringResource(sort.label(kind))))
    }
    if (open) {
        ChoicePanel(
            title = stringResource(R.string.library_sort),
            options = kind.sorts,
            isSelected = { it == sort },
            label = { stringResource(it.label(kind)) },
            onSelect = onSelect,
            onDismiss = { open = false },
        )
    }
}

internal fun BrowseSort.label(kind: BrowseKind): Int = when (this) {
    BrowseSort.NAME -> R.string.library_sort_name
    BrowseSort.DATE_ADDED ->
        if (kind == BrowseKind.TV_SHOWS) R.string.library_sort_date_updated else R.string.library_sort_date_added
    BrowseSort.YEAR -> R.string.library_sort_year
    BrowseSort.RATING -> R.string.library_sort_rating
    BrowseSort.LAST_PLAYED -> R.string.library_sort_last_played
    BrowseSort.RUNTIME -> R.string.library_sort_runtime
}

/** 可以选的排序。合集本身没有播放时间，电影和剧集混在一起时两者的播放时间记法不同，都不列“最近播放”。片长只有电影库里能比。 */
private val BrowseKind.sorts: List<BrowseSort>
    get() = when (this) {
        BrowseKind.MOVIES -> BrowseSort.entries
        BrowseKind.TV_SHOWS, BrowseKind.FOLDER -> BrowseSort.entries - BrowseSort.RUNTIME
        BrowseKind.COLLECTIONS, BrowseKind.ALL_TITLES, BrowseKind.FAVORITES ->
            BrowseSort.entries - setOf(BrowseSort.LAST_PLAYED, BrowseSort.RUNTIME)
    }
