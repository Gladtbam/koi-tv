package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import java.time.DayOfWeek
import java.time.LocalDate

/** 播出日历：剧集库 [libraryName] 里正在更新的剧各在星期几更新，以及接下来一个月播出的单集。 */
@Composable
fun CalendarScreen(
    libraryId: String,
    libraryName: String,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CalendarViewModel = hiltViewModel<CalendarViewModel, CalendarViewModel.Factory>(
        creationCallback = { factory -> factory.create(libraryId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val posterSize by viewModel.posterSize.collectAsStateWithLifecycle()
    // 系统回收 Koi 之后再打开，还是原来那种列法
    var chosen by rememberSaveable { mutableStateOf(uiState.view) }
    LaunchedEffect(Unit) { viewModel.show(chosen) }
    CalendarPage(
        uiState = uiState,
        libraryName = libraryName,
        onShow = {
            chosen = it
            viewModel.show(it)
        },
        onRetry = viewModel::retry,
        onOpenItem = onOpenItem,
        onItemMenu = onItemMenu,
        modifier = modifier,
        posterSize = posterSize,
    )
}

@Composable
internal fun CalendarPage(
    uiState: CalendarUiState,
    libraryName: String,
    onShow: (CalendarView) -> Unit,
    onRetry: () -> Unit,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    posterSize: PosterSize = PosterSize.MEDIUM,
) {
    val focusMemory = rememberFocusMemory()
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }
    // 第一次读到以后按钮就一直在：换一种列法要重新读时，焦点留在按下的按钮上
    var everLoaded by remember { mutableStateOf(false) }
    var onButtons by remember { mutableStateOf(false) }
    val content = uiState.content
    if (content is CalendarContent.Loaded) SideEffect { everLoaded = true }
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.library_calendar))) {
        Box(modifier = Modifier.fillMaxSize().focusMemoryContainer(focusMemory)) {
            FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
            Column {
                CalendarHeader(libraryName) {
                    // 正在读时页面上只有它们能拿焦点，会一直停在上面
                    if (everLoaded || content !is CalendarContent.Loading) {
                        CalendarViews(
                            uiState,
                            focusMemory,
                            onShow = {
                                everLoaded = true
                                onShow(it)
                            },
                            modifier = Modifier.onFocusChanged { onButtons = it.hasFocus },
                        )
                    }
                }
                when (content) {
                    CalendarContent.Loading ->
                        StatusMessage(text = stringResource(R.string.library_loading), loading = true)
                    is CalendarContent.Error -> LoadErrorMessage(
                        content.error,
                        onRetry = {
                            // “重试”按下后就没有了，按钮还在的话焦点会跑到它们上面，读完也不进列表。
                            // 连上服务器后会自己重试，那时焦点可能在按钮上，按钮要留着
                            everLoaded = onButtons
                            onRetry()
                        },
                    )
                    is CalendarContent.Loaded -> key(uiState.view) {
                        if (content.isEmpty) {
                            RestoreFocusEffect(focusMemory, Unit)
                            StatusMessage(text = stringResource(uiState.view.emptyText))
                        } else {
                            when (content) {
                                is CalendarContent.Weekly -> WeeklyGrid(
                                    content,
                                    focusMemory,
                                    posterSize,
                                    onOpenItem,
                                    onItemMenu,
                                ) { focusedBackdrop = it }
                                is CalendarContent.Upcoming ->
                                    UpcomingList(content, focusMemory, onOpenItem) { focusedBackdrop = it }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarHeader(libraryName: String, buttons: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.library_calendar),
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = libraryName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        buttons()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CalendarViews(
    uiState: CalendarUiState,
    focusMemory: FocusMemory,
    onShow: (CalendarView) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.focusRestorer().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (view in CalendarView.entries) {
            val nothingElse = (uiState.content as? CalendarContent.Loaded)?.isEmpty == true
            FilterChip(
                selected = view == uiState.view,
                onClick = { onShow(view) },
                modifier = Modifier.restorableFocus(
                    focusMemory,
                    "$CALENDAR_VIEW_KEY$view",
                    isDefault = view == uiState.view && nothingElse,
                ),
            ) { Text(stringResource(view.label)) }
        }
    }
}

/** 换列法的按钮在 [FocusMemory] 里的 key 都以它开头。 */
internal const val CALENDAR_VIEW_KEY = "calendar-view/"

private val CalendarView.label: Int
    get() = when (this) {
        CalendarView.WEEKLY -> R.string.library_calendar_weekly
        CalendarView.UPCOMING -> R.string.library_calendar_upcoming
    }

private val CalendarView.emptyText: Int
    get() = when (this) {
        CalendarView.WEEKLY -> R.string.library_calendar_weekly_empty
        CalendarView.UPCOMING -> R.string.library_upcoming_empty
    }

@Preview(device = "id:tv_1080p")
@Composable
private fun CalendarPreview() {
    val today = LocalDate.of(2026, 12, 22)
    fun newest(number: Int) = UpcomingEpisode(
        MediaItem("$number", MediaType.EPISODE, "TBA", seasonNumber = 1, episodeNumber = number),
        today.minusDays(7),
        available = true,
    )
    KoiTheme {
        CalendarPage(
            uiState = CalendarUiState(
                content = CalendarContent.Weekly(
                    today,
                    listOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY).map { day ->
                        WeeklyDay(
                            day,
                            List(3) { WeeklySeries(MediaItem("$it", MediaType.SERIES, "某部剧 $it"), newest(it + 9)) },
                        )
                    },
                ),
            ),
            libraryName = "动画",
            onShow = {},
            onRetry = {},
            onOpenItem = {},
            onItemMenu = {},
        )
    }
}
