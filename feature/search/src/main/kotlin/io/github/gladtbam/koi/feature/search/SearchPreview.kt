package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory

@Preview(device = "id:tv_1080p")
@Composable
private fun SearchResultsPreview() {
    val rows = listOf(
        SearchRow(
            SearchCategory.SERIES,
            listOf(MediaItem(id = "1", type = MediaType.SERIES, name = "冰海战记", productionYear = 2019)),
        ),
        SearchRow(
            SearchCategory.EPISODES,
            listOf(
                MediaItem(
                    id = "2",
                    type = MediaType.EPISODE,
                    name = "这里以外的另一个地方",
                    seriesName = "冰海战记",
                    seasonNumber = 1,
                    episodeNumber = 1,
                ),
            ),
        ),
    )
    KoiTheme {
        SearchContent(
            uiState = SearchUiState(
                query = "冰海",
                content = SearchContent.Results(rows, listOf(Person("3", "冰海 某", image = null))),
            ),
            textState = rememberTextFieldState("冰海"),
            onSubmit = {},
            onRetry = {},
            onItemClick = {},
            onItemMenu = {},
        )
    }
}
