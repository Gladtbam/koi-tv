package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError

@Composable
fun HomeScreen(
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreenContent(
        uiState = uiState,
        onItemClick = onItemClick,
        onLibraryClick = onLibraryClick,
        onRetry = viewModel::refresh,
        onLogout = viewModel::logout,
        modifier = modifier,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        when (val content = uiState.content) {
            HomeContent.Loading -> StatusMessage(text = stringResource(R.string.home_loading))
            HomeContent.Empty -> StatusMessage(
                text = stringResource(R.string.home_empty),
                primaryAction = stringResource(logoutLabel(uiState.loggingOut)) to onLogout,
            )
            is HomeContent.Error -> StatusMessage(
                text = stringResource(content.error.messageRes()),
                primaryAction = stringResource(R.string.home_retry) to onRetry,
                secondaryAction = stringResource(logoutLabel(uiState.loggingOut)) to onLogout,
            )
            is HomeContent.Rows -> HomeRows(
                uiState = uiState,
                rows = content.rows,
                onItemClick = onItemClick,
                onLibraryClick = onLibraryClick,
                onLogout = onLogout,
            )
        }
    }
}

@Composable
private fun HomeRows(
    uiState: HomeUiState,
    rows: List<HomeRow>,
    onItemClick: (MediaItem) -> Unit,
    onLibraryClick: (MediaLibrary) -> Unit,
    onLogout: () -> Unit,
) {
    val firstCardFocus = remember { FocusRequester() }
    // 进入首页时焦点放在第一张卡片上，而不是顶部的按钮；卡片在下一帧排版后才存在
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstCardFocus.requestFocus()
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            HomeHeader(
                userName = uiState.userName,
                serverName = uiState.serverName,
                loggingOut = uiState.loggingOut,
                onLogout = onLogout,
            )
        }
        itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
            val focusFirst = if (index == 0) firstCardFocus else null
            when (row) {
                is HomeRow.Items -> CardRow(title = row.title.text()) {
                    itemsIndexed(row.items, key = { _, item -> item.id }) { itemIndex, item ->
                        val cardModifier = focusFirst.takeIf { itemIndex == 0 }
                            ?.let { Modifier.focusRequester(it) } ?: Modifier
                        when (row.style) {
                            CardStyle.POSTER -> PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                            CardStyle.THUMB -> ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                        }
                    }
                }
                is HomeRow.Libraries -> CardRow(title = stringResource(R.string.home_row_libraries)) {
                    itemsIndexed(row.libraries, key = { _, library -> library.id }) { itemIndex, library ->
                        val cardModifier = focusFirst.takeIf { itemIndex == 0 }
                            ?.let { Modifier.focusRequester(it) } ?: Modifier
                        LibraryCard(library, onClick = { onLibraryClick(library) }, modifier = cardModifier)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(userName: String, serverName: String, loggingOut: Boolean, onLogout: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.home_user_at_server, userName, serverName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onLogout) {
            Text(text = stringResource(logoutLabel(loggingOut)))
        }
    }
}

/** 一行卡片。离开这一行再回来时，焦点回到上次停留的卡片。 */
@Composable
private fun CardRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer(),
            // 上下留出空间，卡片获得焦点放大时不会被裁掉
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

@Composable
private fun StatusMessage(
    text: String,
    primaryAction: Pair<String, () -> Unit>? = null,
    secondaryAction: Pair<String, () -> Unit>? = null,
) {
    val primaryFocus = remember { FocusRequester() }
    if (primaryAction != null) {
        LaunchedEffect(Unit) { primaryFocus.requestFocus() }
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 560.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                primaryAction?.let { (label, action) ->
                    Button(onClick = action, modifier = Modifier.focusRequester(primaryFocus)) { Text(label) }
                }
                secondaryAction?.let { (label, action) ->
                    Button(onClick = action) { Text(label) }
                }
            }
        }
    }
}

@Composable
private fun RowTitle.text(): String = when (this) {
    RowTitle.ContinueWatching -> stringResource(R.string.home_row_continue_watching)
    RowTitle.NextUp -> stringResource(R.string.home_row_next_up)
    is RowTitle.Latest -> stringResource(R.string.home_row_latest, libraryName)
}

private fun logoutLabel(loggingOut: Boolean): Int =
    if (loggingOut) R.string.home_logging_out else R.string.home_logout

private fun ServerError.messageRes(): Int = when (this) {
    ServerError.UNREACHABLE -> R.string.home_error_unreachable
    ServerError.SECURE_CONNECTION_FAILED -> R.string.home_error_secure_connection
    else -> R.string.home_error_unknown
}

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
                userName = "小明",
                serverName = "家里的 NAS",
                content = HomeContent.Rows(
                    listOf(
                        HomeRow.Items("resume", RowTitle.ContinueWatching, CardStyle.THUMB, listOf(episode, movie)),
                        HomeRow.Libraries(
                            listOf(
                                MediaLibrary("a", "电影", LibraryType.MOVIES, image = null),
                                MediaLibrary("b", "动画", LibraryType.TV_SHOWS, image = null),
                            ),
                        ),
                        HomeRow.Items("latest", RowTitle.Latest("动画"), CardStyle.POSTER, listOf(series, movie)),
                    ),
                ),
            ),
            onItemClick = {},
            onLibraryClick = {},
            onRetry = {},
            onLogout = {},
        )
    }
}
