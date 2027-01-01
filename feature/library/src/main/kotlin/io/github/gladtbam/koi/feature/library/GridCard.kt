package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.gladtbam.koi.core.data.LibraryLayout
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.MediaRow
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.durationText

/** 媒体库网格里的一项：海报、横图，或者列表里的一行。[landscape] 是家庭视频这类没有海报的库。 */
@Composable
internal fun GridCard(
    item: MediaItem,
    layout: LibraryLayout,
    landscape: Boolean,
    sort: BrowseSort,
    actions: LibraryActions,
    modifier: Modifier,
) {
    val onClick = { actions.onItemClick(item) }
    val onLongClick = { actions.onItemMenu(item) }
    when {
        layout == LibraryLayout.LIST ->
            MediaRow(item, landscape = landscape, onClick = onClick, modifier = modifier, onLongClick = onLongClick)
        landscape ->
            ThumbCard(item, onClick = onClick, modifier = modifier, fillWidth = true, onLongClick = onLongClick)
        else -> PosterCard(
            item,
            onClick = onClick,
            modifier = modifier,
            fillWidth = true,
            landscape = layout == LibraryLayout.LANDSCAPE,
            note = item.runTimeMillis?.takeIf { sort == BrowseSort.RUNTIME }?.let { durationText(it) },
            episodesSoFar = sort != BrowseSort.YEAR,
            alwaysRating = sort == BrowseSort.RATING,
            onLongClick = onLongClick,
        )
    }
}
