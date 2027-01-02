package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.MoreCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 首页的一行，[rowIndex] 是第几行。[newItems] 是新入库的条目，要标出来。 */
@Composable
internal fun HomeCardRow(
    row: HomeRow.Items,
    rowIndex: Int,
    newItems: Set<String>,
    focusMemory: FocusMemory,
    focus: HomeFocus,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (item: MediaItem, inResumeRow: Boolean, inNextUp: Boolean) -> Unit,
    onOpenRow: (CustomHomeRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 卡片的回调只引用这几项，不引用整行：行里有一部变了时，其他卡片不用跟着重组
    val rowKey = row.key
    val resuming = row.title == RowTitle.ContinueWatching
    val following = resuming || row.title == RowTitle.NextUp
    val marksNew = row.marksNew
    val rowState = rememberLazyListState()
    KeepFocusedInPlace(
        rowState,
        keys = remember(row) {
            row.items.map { it.id } + listOfNotNull(row.more?.let { MORE_KEY })
        },
    ) {
        focus.card?.takeIf { it.rowKey == rowKey }?.itemId
    }
    val title = row.title.text()
    CardRow(
        title = title,
        state = rowState,
        modifier = modifier,
    ) {
        itemsIndexed(row.items, key = { _, item -> item.id }) { itemIndex, item ->
            val cardModifier = Modifier
                .restorableFocus(
                    memory = focusMemory,
                    key = "$rowKey/${item.id}",
                    isDefault = rowIndex == 0 && itemIndex == 0,
                )
                .onFocusChanged {
                    if (it.isFocused) {
                        focus.backdrop = item.backdrop
                        focus.card = FocusedCard(rowKey, rowIndex, item.id, itemIndex)
                    }
                }
            // 合成一行时里面也有“接下来”的，没有进度，不能移出“继续观看”
            val started = item.resumePositionMillis != null
            val openMenu = { onItemMenu(item, resuming && started, following && !started) }
            val isNew = marksNew && item.id in newItems
            when (row.style) {
                CardStyle.POSTER, CardStyle.LANDSCAPE ->
                    PosterCard(
                        item,
                        onClick = { onItemClick(item) },
                        modifier = cardModifier,
                        isNew = isNew,
                        landscape = row.style == CardStyle.LANDSCAPE,
                        onLongClick = openMenu,
                    )
                CardStyle.THUMB ->
                    ThumbCard(
                        item,
                        onClick = { onItemClick(item) },
                        modifier = cardModifier,
                        isNew = isNew,
                        showTimeLeft = resuming,
                        onLongClick = openMenu,
                    )
            }
        }
        row.more?.let { more ->
            item(key = MORE_KEY) {
                MoreCard(
                    text = stringResource(R.string.home_row_more),
                    landscape = row.style != CardStyle.POSTER,
                    onClick = { onOpenRow(more.copy(name = title)) },
                    modifier = Modifier
                        .restorableFocus(memory = focusMemory, key = "$rowKey/$MORE_KEY")
                        .onFocusChanged {
                            if (it.isFocused) {
                                focus.card = FocusedCard(
                                    rowKey,
                                    rowIndex,
                                    MORE_KEY,
                                    row.items.size,
                                )
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun RowTitle.text(): String = when (this) {
    RowTitle.ContinueWatching -> stringResource(R.string.home_row_continue_watching)
    RowTitle.NextUp -> stringResource(R.string.home_row_next_up)
    RowTitle.Favorites -> stringResource(R.string.home_row_favorites)
    RowTitle.Suggestions -> stringResource(R.string.home_row_suggestions)
    is RowTitle.Latest -> stringResource(R.string.home_row_latest, libraryName)
    is RowTitle.Custom -> name
}
