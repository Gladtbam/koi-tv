package io.github.gladtbam.koi.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType

@Preview(device = "id:tv_1080p")
@Composable
private fun HomePreview() {
    val episode = MediaItem(
        id = "1",
        type = MediaType.EPISODE,
        name = "出发",
        seriesName = "某部动画",
        seasonNumber = 1,
        episodeNumber = 3,
        progress = 0.4f,
    )
    val movie = MediaItem(id = "2", type = MediaType.MOVIE, name = "某部电影", productionYear = 2024)
    val series = MediaItem(id = "3", type = MediaType.SERIES, name = "某部剧", productionYear = 2023, unplayedCount = 5)
    KoiTheme {
        HomeScreenContent(
            uiState = HomeUiState(
                accountName = "小明",
                serverName = "家里的 NAS",
                content = HomeContent.Rows(
                    listOf(
                        HomeRow.Items("resume", RowTitle.ContinueWatching, CardStyle.THUMB, listOf(episode, movie)),
                        HomeRow.Items("latest", RowTitle.Latest("动画"), CardStyle.POSTER, listOf(series, movie)),
                    ),
                ),
            ),
            onItemClick = {},
            onItemMenu = { _, _, _ -> },
            onOpenRow = {},
            onRetry = {},
            onLogout = {},
        )
    }
}
