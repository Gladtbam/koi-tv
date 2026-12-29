package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus

/** “接着看什么”：[name] 放完后，列出同一合集里的其他作品和相似的影片，选一部打开它的详情页。没有可列的时调用 [onNothing]。 */
@Composable
fun AfterPlayScreen(
    titleId: String,
    name: String,
    onOpenItem: (String) -> Unit,
    onNothing: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AfterPlayViewModel = hiltViewModel<AfterPlayViewModel, AfterPlayViewModel.Factory>(
        creationCallback = { factory -> factory.create(titleId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val focusMemory = rememberFocusMemory()
    if (uiState == AfterPlayUiState.Nothing) LaunchedEffect(Unit) { onNothing() }
    Surface(
        modifier = modifier.fillMaxSize().announced(stringResource(R.string.after_play_title))
            .focusMemoryContainer(focusMemory),
    ) {
        when (val state = uiState) {
            AfterPlayUiState.Loading ->
                StatusMessage(text = stringResource(R.string.detail_loading), loading = true)
            is AfterPlayUiState.Loaded -> {
                RestoreFocusEffect(focusMemory, titleId)
                AfterPlayContent(name, state, focusMemory, onOpenItem)
            }
            AfterPlayUiState.Nothing -> Unit
        }
    }
}

private class SuggestionRow(val key: String, val title: String, val items: List<MediaItem>)

@Composable
internal fun AfterPlayContent(
    name: String,
    state: AfterPlayUiState.Loaded,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }
    val rows = state.collections.map {
        SuggestionRow(
            "collection/${it.collection.id}",
            stringResource(R.string.detail_collection_row, it.collection.name),
            it.items,
        )
    } + listOf(SuggestionRow("similar", stringResource(R.string.detail_similar), state.similar))
        .filter { it.items.isNotEmpty() }
    // 焦点先放在第一行里还没看过的那部上：看完第一部，多半接着看第二部
    val firstItems = rows.firstOrNull()?.items.orEmpty()
    val firstIndex = firstItems.indexOfFirst { !it.played }.coerceAtLeast(0)
    val firstChoice = firstItems.getOrNull(firstIndex)
    // 合集里的作品多时，那一部可能在屏幕外面，要先滚过去才放得上焦点
    val firstRowState = rememberLazyListState(initialFirstVisibleItemIndex = firstIndex)
    Box(modifier = Modifier.fillMaxSize()) {
        FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
        DetailList(listState) {
            item(key = "header") { AfterPlayHeader(name) }
            rows.forEachIndexed { rowIndex, row ->
                item(key = row.key) {
                    // 回到第一行时整页滚回顶部，标题才看得到
                    val rowModifier =
                        if (rowIndex == 0) Modifier.scrollToTopOnFocus(listState) else Modifier.showWholeOnFocus()
                    val rowState = if (rowIndex == 0) firstRowState else rememberLazyListState()
                    CardRow(title = row.title, modifier = rowModifier, state = rowState) {
                        items(row.items, key = { it.id }) { item ->
                            PosterCard(
                                item = item,
                                onClick = { onOpenItem(item.id) },
                                modifier = Modifier
                                    .restorableFocus(
                                        memory = focusMemory,
                                        key = "${row.key}/${item.id}",
                                        isDefault = rowIndex == 0 && item.id == firstChoice?.id,
                                    )
                                    .onFocusChanged { if (it.isFocused) focusedBackdrop = item.backdrop },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AfterPlayHeader(name: String) {
    Column(
        modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.after_play_finished, name),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = stringResource(R.string.after_play_title), style = MaterialTheme.typography.headlineLarge)
    }
}
