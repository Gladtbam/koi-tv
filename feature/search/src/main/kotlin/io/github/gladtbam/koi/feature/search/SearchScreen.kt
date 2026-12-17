package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.R as UiR

/**
 * 搜索页：上面是输入框，下面每一类结果一行。
 *
 * 进入页面时焦点在输入框上，按确认键弹出键盘。从详情页返回时焦点回到原来那张卡片，
 * 输入的文字和结果都还在。
 */
@Composable
fun SearchScreen(
    onItemClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // 文字跟着页面状态保存，从详情页返回时还在
    val textState = rememberTextFieldState()
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() }.collect(viewModel::onQueryChange)
    }
    SearchContent(
        uiState = uiState,
        textState = textState,
        onSubmit = { viewModel.submit(textState.text.toString()) },
        onRetry = viewModel::retry,
        onItemClick = onItemClick,
        modifier = modifier,
    )
}

@Composable
internal fun SearchContent(
    uiState: SearchUiState,
    textState: TextFieldState,
    onSubmit: () -> Unit,
    onRetry: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    val field = remember { FocusRequester() }

    LazyColumn(
        // 从左侧导航回来时回到原来的控件
        modifier = modifier
            .fillMaxSize()
            .focusMemoryContainer(focusMemory)
            .focusRestorer(),
        contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = FIELD_KEY) {
            KoiTextField(
                state = textState,
                label = stringResource(R.string.search_label),
                placeholder = stringResource(R.string.search_placeholder),
                imeAction = ImeAction.Search,
                onImeAction = onSubmit,
                modifier = Modifier
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                    .widthIn(max = FieldMaxWidth)
                    .focusRequester(field)
                    .restorableFocus(focusMemory, key = FIELD_KEY, isDefault = true),
            )
        }
        when (val content = uiState.content) {
            SearchContent.Idle -> item(key = STATUS_KEY) {
                StatusText(stringResource(R.string.search_hint), Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal))
            }
            SearchContent.Loading -> item(key = STATUS_KEY) {
                StatusText(stringResource(R.string.search_loading), Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal))
            }
            SearchContent.NoResults -> item(key = STATUS_KEY) {
                StatusText(
                    stringResource(R.string.search_no_results, uiState.query),
                    Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
                )
            }
            is SearchContent.Error -> item(key = STATUS_KEY) {
                ErrorMessage(
                    error = content.error,
                    // 重试后这个按钮会消失，先把焦点交给输入框，免得焦点丢掉
                    onRetry = {
                        field.requestFocus()
                        onRetry()
                    },
                )
            }
            is SearchContent.Results -> items(content.rows, key = { it.category.name }) { row ->
                CardRow(title = row.category.title()) {
                    items(row.items, key = { it.id }) { item ->
                        val cardModifier = Modifier.restorableFocus(focusMemory, key = "${row.category}/${item.id}")
                        if (row.category.landscape) {
                            ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                        } else {
                            PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorMessage(error: ServerError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusText(stringResource(error.loadErrorMessage()))
        Button(onClick = onRetry) { Text(stringResource(UiR.string.ui_retry)) }
    }
}

/** 单集和视频用横版卡片，其余用竖版海报。 */
private val SearchCategory.landscape: Boolean
    get() = this == SearchCategory.EPISODES || this == SearchCategory.VIDEOS

@Composable
private fun SearchCategory.title(): String = stringResource(
    when (this) {
        SearchCategory.MOVIES -> R.string.search_row_movies
        SearchCategory.SERIES -> R.string.search_row_series
        SearchCategory.EPISODES -> R.string.search_row_episodes
        SearchCategory.VIDEOS -> R.string.search_row_videos
        SearchCategory.COLLECTIONS -> R.string.search_row_collections
    },
)

private const val FIELD_KEY = "field"
private const val STATUS_KEY = "status"
private val FieldMaxWidth = 720.dp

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
            uiState = SearchUiState(query = "冰海", content = SearchContent.Results(rows)),
            textState = rememberTextFieldState("冰海"),
            onSubmit = {},
            onRetry = {},
            onItemClick = {},
        )
    }
}
