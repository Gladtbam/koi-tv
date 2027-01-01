package io.github.gladtbam.koi.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.type
import androidx.compose.ui.tooling.preview.Preview
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter

@Preview(device = "id:tv_1080p")
@Composable
private fun LibraryPreview() {
    val items = (1..14).map { index ->
        MediaItem(
            id = "$index",
            type = if (index % 3 == 0) MediaType.SERIES else MediaType.MOVIE,
            name = "条目 $index",
            productionYear = 2010 + index,
            unplayedCount = if (index % 3 == 0) index else null,
        )
    }
    KoiTheme {
        LibraryScreenContent(
            uiState = LibraryUiState(
                view = LibraryView(filter = BrowseFilter(played = PlayedFilter.UNPLAYED)),
                content = LibraryContent.Items(items = items, totalCount = 120, nextIndex = items.size),
            ),
            kind = BrowseKind.MOVIES,
            title = "电影",
            landscape = false,
            actions = LibraryActions.NONE,
        )
    }
}
