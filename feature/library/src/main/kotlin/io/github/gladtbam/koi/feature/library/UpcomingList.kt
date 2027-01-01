package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.time.LocalDate

/** 接下来播出的单集，按日期分组。按下打开剧集详情；媒体库里已经有这一集时打开这一集。 */
@Composable
internal fun UpcomingList(
    state: CalendarContent.Upcoming,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
    onBackdrop: (ItemImage?) -> Unit,
) {
    // 滚动位置跟着页面保存，从详情页返回时上次那一行还在屏幕上，焦点能直接放回去
    val listState = rememberLazyListState()
    val listFocus = remember { FocusRequester() }
    // 记住的那一集没有了，第一集又滚出了屏幕：放到屏幕上的第一集
    RestoreFocusEffect(focusMemory, state.today, onNotRestored = { listFocus.tryRequestFocus() })
    val keys = remember(state.days) { state.days.flatMap { it.episodes }.map { it.key } }
    var focusedIndex by remember { mutableIntStateOf(0) }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val lastKey = rememberSaveable { mutableStateOf<String?>(null) }
    KeepFocusedInPlace(
        listState,
        keys = remember(state.days) {
            state.days.flatMap { day -> listOf(dayKey(day.date)) + day.episodes.map { it.key } }
        },
    ) {
        focusedKey
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(listFocus)
            // 在后台刷新后焦点所在的那一集不在了（改了播出日期，或者有了文件换了 ID）：放到顶上它位置的那一集
            .refocusWhenGone(
                memory = focusMemory,
                replacement = { gone ->
                    // 移到上面的按钮上时也会问，那不是没有了
                    if (gone in keys || gone.startsWith(CALENDAR_VIEW_KEY)) {
                        null
                    } else {
                        keys.getOrNull(focusedIndex.coerceAtMost(keys.lastIndex))
                    }
                },
                lastKey = lastKey,
            )
            .returnFocusToLast(lastKey),
        contentPadding = PaddingValues(
            start = KoiDimens.SafeAreaHorizontal - RowInset,
            end = KoiDimens.SafeAreaHorizontal - RowInset,
            bottom = KoiDimens.SafeAreaVertical,
        ),
    ) {
        state.days.forEachIndexed { dayIndex, day ->
            item(key = dayKey(day.date)) { DateHeader(dayText(day.date, state.today)) }
            itemsIndexed(day.episodes, key = { _, episode -> episode.key }) { index, episode ->
                EpisodeRow(
                    episode = episode,
                    onClick = { episode.targetId?.let(onOpenItem) },
                    modifier = Modifier
                        .restorableFocus(focusMemory, episode.key, isDefault = dayIndex == 0 && index == 0)
                        .onFocusChanged {
                            if (it.isFocused) {
                                focusedKey = episode.key
                                focusedIndex = keys.indexOf(episode.key)
                                onBackdrop(episode.item.backdrop)
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: UpcomingEpisode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val item = episode.item
    // 名字还没定时元数据里写的是 TBA，不显示
    val name = item.name.takeUnless { it.equals(NAME_UNKNOWN, ignoreCase = true) || item.seriesName == null }
    DatedItemRow(
        item = item,
        supporting = joinWithDot(listOfNotNull(episodeCode(item), name)),
        trailing = stringResource(R.string.library_upcoming_available).takeIf { episode.available },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun dayText(date: LocalDate, today: LocalDate): String = dateHeader(
    date = date,
    today = today,
    relative = when (date) {
        today -> stringResource(R.string.library_upcoming_today)
        today.plusDays(1) -> stringResource(R.string.library_upcoming_tomorrow)
        else -> null
    },
)

/** 元数据网站上名字还没定的单集。 */
private const val NAME_UNKNOWN = "TBA"
