package io.github.gladtbam.koi.feature.library

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.episodeNumberText
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** 正在更新的剧，从今天起按星期几分组。卡片上写媒体库里最新的是哪一集、哪天播的。 */
@Composable
internal fun WeeklyGrid(
    state: CalendarContent.Weekly,
    focusMemory: FocusMemory,
    posterSize: PosterSize,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onBackdrop: (ItemImage?) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val keys = remember(state.days) { state.days.flatMap { day -> day.series.map { it.keyOn(day.day) } } }
    val gridKeys = remember(state.days) {
        state.days.flatMap { day -> listOf(dayKey(day.day)) + day.series.map { it.keyOn(day.day) } }
    }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var focusedIndex by remember { mutableIntStateOf(0) }
    val lastKey = rememberSaveable { mutableStateOf<String?>(null) }
    val gridFocus = remember { FocusRequester() }
    suspend fun show(key: String) {
        val index = gridKeys.indexOf(key)
        if (index >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            gridState.scrollToItem(index)
        }
    }
    KeepFocusedInPlace(gridState, gridKeys) { focusedKey }
    RestoreFocusEffect(
        memory = focusMemory,
        key = Unit,
        // 记住的那部没有了，第一部又滚出了屏幕：放到屏幕上的第一部
        onNotRestored = { gridFocus.tryRequestFocus() },
        beforeRestore = { focusMemory.restoreKey?.let { show(it) } },
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(posterSize.gridCellMinWidth(landscape = false)),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(gridFocus)
            // 在后台刷新后焦点所在的那部没有了：放到现在这个位置上的那部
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
                scrollTo = { show(it) },
                lastKey = lastKey,
            )
            .returnFocusToLast(lastKey),
        contentPadding = PaddingValues(
            start = KoiDimens.SafeAreaHorizontal,
            end = KoiDimens.SafeAreaHorizontal,
            bottom = KoiDimens.SafeAreaVertical,
        ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        for (day in state.days) {
            item(key = dayKey(day.day), span = { GridItemSpan(maxLineSpan) }, contentType = "day") {
                DateHeader(weekdayText(day.day, state.today), inset = 0.dp)
            }
            items(day.series, key = { it.keyOn(day.day) }, contentType = { "series" }) { entry ->
                val key = entry.keyOn(day.day)
                PosterCard(
                    item = entry.series,
                    onClick = { onOpenItem(entry.series.id) },
                    modifier = Modifier
                        .restorableFocus(focusMemory, key, isDefault = key == keys.first())
                        .onFocusChanged {
                            if (it.isFocused) {
                                focusedKey = key
                                focusedIndex = keys.indexOf(key)
                                onBackdrop(entry.series.backdrop)
                            }
                        },
                    fillWidth = true,
                    note = newestText(entry.newest),
                    // 上面的星期几拿不到焦点，读屏不念它
                    spokenNote = joinWithDot(
                        listOfNotNull(weekdayText(day.day, state.today), newestText(entry.newest, spoken = true)),
                    ),
                    onLongClick = { onItemMenu(entry.series) },
                )
            }
        }
    }
}

private fun dayKey(day: DayOfWeek) = "weekday/$day"

/** 每天都更新的剧每天都列一次，key 要带上是哪天。 */
private fun WeeklySeries.keyOn(day: DayOfWeek) = "$day/${series.id}"

/** “今天 · 星期四”。星期按界面语言写，不能用系统默认语言。 */
@Composable
private fun weekdayText(day: DayOfWeek, today: LocalDate): String = joinWithDot(
    listOfNotNull(
        when (day) {
            today.dayOfWeek -> stringResource(R.string.library_upcoming_today)
            today.plusDays(1).dayOfWeek -> stringResource(R.string.library_upcoming_tomorrow)
            else -> null
        },
        day.getDisplayName(TextStyle.FULL_STANDALONE, LocalConfiguration.current.locales[0]),
    ),
)

/** “第 12 集 · 12/24”：不写是第几季，海报下面放不下；英文的“Episode”也要缩写，[spoken] 为 true 时不缩写。 */
@Composable
private fun newestText(newest: UpcomingEpisode, spoken: Boolean = false): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "Md"), locale)
    }
    val numbers = newest.item.episodeNumbers
    val number = when {
        numbers == null -> null
        spoken || numbers.first != numbers.last -> episodeNumberText(newest.item)
        else -> stringResource(R.string.library_calendar_episode, numbers.first)
    }
    return joinWithDot(listOfNotNull(number, newest.airDate.format(formatter)))
}
