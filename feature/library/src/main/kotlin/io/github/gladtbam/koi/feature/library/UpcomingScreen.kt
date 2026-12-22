package io.github.gladtbam.koi.feature.library

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.ui.Backdrop
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.rememberSettled
import io.github.gladtbam.koi.core.ui.restorableFocus
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 播出日历：剧集库 [libraryName] 里接下来一个月播出的单集，按日期分组。
 * 按下打开剧集详情；媒体库里已经有这一集时打开这一集。
 */
@Composable
fun UpcomingScreen(
    libraryId: String,
    libraryName: String,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: UpcomingViewModel = hiltViewModel<UpcomingViewModel, UpcomingViewModel.Factory>(
        creationCallback = { factory -> factory.create(libraryId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    UpcomingContent(uiState, libraryName, viewModel::retry, onOpenItem, modifier)
}

@Composable
internal fun UpcomingContent(
    uiState: UpcomingUiState,
    libraryName: String,
    onRetry: () -> Unit,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }
    Surface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().focusMemoryContainer(focusMemory)) {
            Backdrop(rememberSettled(focusedBackdrop), dim = BACKDROP_DIM)
            Column {
                Column(
                    modifier = Modifier
                        .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                        .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp),
                ) {
                    Text(stringResource(R.string.library_upcoming), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = libraryName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (uiState) {
                    UpcomingUiState.Loading -> StatusMessage(text = stringResource(R.string.library_loading))
                    is UpcomingUiState.Error -> StatusMessage(
                        text = stringResource(uiState.error.loadErrorMessage()),
                        primaryAction = StatusAction(stringResource(UiR.string.ui_retry), onRetry),
                    )
                    is UpcomingUiState.Loaded -> if (uiState.days.isEmpty()) {
                        StatusMessage(text = stringResource(R.string.library_upcoming_empty))
                    } else {
                        DayList(uiState, focusMemory, onOpenItem) { focusedBackdrop = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayList(
    state: UpcomingUiState.Loaded,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
    onBackdrop: (ItemImage?) -> Unit,
) {
    // 滚动位置跟着页面保存，从详情页返回时上次那一行还在屏幕上，焦点能直接放回去
    val listState = rememberLazyListState()
    RestoreFocusEffect(focusMemory, state.today)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KoiDimens.SafeAreaHorizontal - RowInset,
            end = KoiDimens.SafeAreaHorizontal - RowInset,
            bottom = KoiDimens.SafeAreaVertical,
        ),
    ) {
        state.days.forEachIndexed { dayIndex, day ->
            item(key = "day/${day.date}") {
                Text(
                    text = dayText(day.date, state.today),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = RowInset, top = 16.dp, bottom = 4.dp),
                )
            }
            itemsIndexed(day.episodes, key = { _, episode -> episode.key }) { index, episode ->
                EpisodeRow(
                    episode = episode,
                    onClick = { episode.targetId?.let(onOpenItem) },
                    modifier = Modifier
                        .restorableFocus(focusMemory, episode.key, isDefault = dayIndex == 0 && index == 0)
                        .onFocusChanged { if (it.isFocused) onBackdrop(episode.item.backdrop) },
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: UpcomingEpisode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val item = episode.item
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier,
        headlineContent = {
            Text(item.seriesName ?: item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            // 名字还没定时元数据里写的是 TBA，不显示
            val name = item.name.takeUnless { it.equals(NAME_UNKNOWN, ignoreCase = true) || item.seriesName == null }
            Text(joinWithDot(listOfNotNull(episodeCode(item), name)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = (item.thumb ?: item.backdrop)?.let { image ->
            {
                NetworkImage(image, modifier = Modifier.size(ThumbWidth, ThumbHeight).clip(MaterialTheme.shapes.extraSmall))
            }
        },
        trailingContent = if (episode.available) {
            { Text(stringResource(R.string.library_upcoming_available)) }
        } else {
            null
        },
    )
}

/** 比如“今天 · 12月22日星期二”。日期按界面语言写，不能用系统默认语言。 */
@Composable
private fun dayText(date: LocalDate, today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMdEEEE"), locale)
    }
    val relative = when (date) {
        today -> stringResource(R.string.library_upcoming_today)
        today.plusDays(1) -> stringResource(R.string.library_upcoming_tomorrow)
        else -> null
    }
    return joinWithDot(listOfNotNull(relative, date.format(formatter)))
}

/** 行里的内容离行边的距离，让文字和页面标题对齐。 */
private val RowInset = 16.dp
private val ThumbWidth = 96.dp
private val ThumbHeight = 54.dp

/** 元数据网站上名字还没定的单集。 */
private const val NAME_UNKNOWN = "TBA"

@Preview(device = "id:tv_1080p")
@Composable
private fun UpcomingPreview() {
    val today = LocalDate.of(2026, 12, 22)
    fun episode(id: Int, date: LocalDate, available: Boolean = false) = UpcomingEpisode(
        item = MediaItem("$id", MediaType.EPISODE, "TBA", seriesName = "某部剧 $id", seasonNumber = 2, episodeNumber = id),
        airDate = date,
        available = available,
    )
    KoiTheme {
        UpcomingContent(
            uiState = UpcomingUiState.Loaded(
                today,
                listOf(
                    UpcomingDay(today, listOf(episode(1, today, available = true), episode(2, today))),
                    UpcomingDay(today.plusDays(1), listOf(episode(3, today.plusDays(1)))),
                ),
            ),
            libraryName = "动画",
            onRetry = {},
            onOpenItem = {},
        )
    }
}
