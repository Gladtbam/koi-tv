package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.text.NamePinyin
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LOADING_SPEECH_DELAY_MS
import io.github.gladtbam.koi.core.ui.OtherServerItems
import io.github.gladtbam.koi.core.ui.PersonCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RetryWhenReconnected
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorText
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow

/** 键盘右边的内容：搜索结果，或者最近搜过的词。 */
internal fun LazyListScope.searchResults(
    uiState: SearchUiState,
    libraryName: String?,
    focusMemory: FocusMemory,
    history: List<String>,
    phoneUrls: List<String>,
    onRetry: (byUser: Boolean) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onOtherItemClick: (account: String, item: MediaItem) -> Unit,
    onOpenPerson: (personId: String) -> Unit,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    when (val content = uiState.content) {
        SearchContent.Idle -> {
            item(key = STATUS_KEY) {
                Column(modifier = Modifier.padding(ResultsPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SearchHint(libraryName)
                    if (phoneUrls.isNotEmpty()) PhoneInput(phoneUrls)
                }
            }
            historyItems(history, focusMemory, onHistoryClick, onClearHistory)
        }
        SearchContent.Loading -> item(key = STATUS_KEY) {
            val text = stringResource(R.string.search_loading)
            StatusText(text, Modifier.padding(ResultsPadding).spokenNow(text, LOADING_SPEECH_DELAY_MS))
        }
        SearchContent.NoResults -> item(key = STATUS_KEY) {
            val text = stringResource(R.string.search_no_results, uiState.query)
            StatusText(text, Modifier.padding(ResultsPadding).spokenNow(text))
        }
        is SearchContent.Error -> item(key = STATUS_KEY) { ErrorMessage(content.error, focusMemory, onRetry) }
        is SearchContent.Results -> {
            items(content.rows, key = { it.category.name }) { row ->
                ResultRow(row, row.category.title(), focusMemory, focusKeyPrefix = "", onItemClick, onItemMenu)
            }
            if (content.people.isNotEmpty()) {
                item(key = PEOPLE_KEY) { PeopleRow(content.people, focusMemory, onOpenPerson) }
            }
        }
    }
    // 当前账号的还没搜完时先不列，免得后面插进来的行把焦点挤走
    if (uiState.content == SearchContent.Loading) return
    uiState.others.forEach { other ->
        items(other.rows, key = { "${other.account}/${it.category.name}" }) { row ->
            OtherServerItems {
                ResultRow(
                    row = row,
                    title = joinWithDot(listOf(row.category.title(), other.serverName)),
                    focusMemory = focusMemory,
                    focusKeyPrefix = "${other.account}/",
                    onItemClick = { onOtherItemClick(other.account, it) },
                    // 卡片菜单里的操作都是对当前账号做的
                    onItemMenu = null,
                )
            }
        }
    }
}

/** 还没输入时的说明：搜哪里，能怎么输入。 */
@Composable
private fun SearchHint(libraryName: String?) {
    val where = libraryName?.let { stringResource(R.string.search_hint_library, it) }
        ?: stringResource(R.string.search_hint_everywhere)
    val pinyin = if (NamePinyin.isAvailable) R.string.search_hint_pinyin else R.string.search_hint_initials
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusText(where)
        StatusText(stringResource(pinyin))
        StatusText(stringResource(R.string.search_hint_system_keyboard))
    }
}

/** 一类结果一行。[onItemMenu] 为 null 时长按没有菜单。 */
@Composable
private fun ResultRow(
    row: SearchRow,
    title: String,
    focusMemory: FocusMemory,
    focusKeyPrefix: String,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: ((MediaItem) -> Unit)?,
) {
    CardRow(title = title, startPadding = ResultsStartPadding) {
        items(row.items, key = { it.id }) { item ->
            val cardModifier = Modifier.restorableFocus(focusMemory, key = resultKey(focusKeyPrefix, row, item))
            val onLongClick = onItemMenu?.let { { it(item) } }
            if (row.category.landscape) {
                ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier, onLongClick = onLongClick)
            } else {
                PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier, onLongClick = onLongClick)
            }
        }
    }
}

/** 名字匹配的演职人员，卡片和详情页的“演职人员”一样。 */
@Composable
private fun PeopleRow(people: List<Person>, focusMemory: FocusMemory, onOpenPerson: (personId: String) -> Unit) {
    CardRow(title = stringResource(R.string.search_row_people), startPadding = ResultsStartPadding) {
        items(people, key = { it.id }) { person ->
            PersonCard(
                name = person.name,
                subtitle = null,
                image = person.image,
                onClick = { onOpenPerson(person.id) },
                modifier = Modifier.restorableFocus(focusMemory, key = personKey(person)),
            )
        }
    }
}

/** 结果离左边键盘的距离，卡片获得焦点放大时不会碰到键盘。 */
internal val ResultsStartPadding = 32.dp
internal val ResultsPadding = PaddingValues(start = ResultsStartPadding, end = KoiDimens.SafeAreaHorizontal)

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
private fun ErrorMessage(error: ServerError, focusMemory: FocusMemory, onRetry: (byUser: Boolean) -> Unit) {
    RetryWhenReconnected(error) { onRetry(false) }
    Column(
        modifier = Modifier.padding(ResultsPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val text = error.loadErrorText()
        StatusText(text, Modifier.spokenNow(text))
        Button(onClick = { onRetry(true) }, modifier = Modifier.restorableFocus(focusMemory, key = RETRY_KEY)) {
            Text(stringResource(UiR.string.ui_retry))
        }
    }
}

/** 单集和视频用横版卡片，其余用竖版海报。 */
private val SearchCategory.landscape: Boolean
    get() = this == SearchCategory.EPISODES || this == SearchCategory.VIDEOS

@Composable
internal fun SearchCategory.title(): String = stringResource(
    when (this) {
        SearchCategory.MOVIES -> R.string.search_row_movies
        SearchCategory.SERIES -> R.string.search_row_series
        SearchCategory.EPISODES -> R.string.search_row_episodes
        SearchCategory.VIDEOS -> R.string.search_row_videos
        SearchCategory.COLLECTIONS -> R.string.search_row_collections
    },
)
