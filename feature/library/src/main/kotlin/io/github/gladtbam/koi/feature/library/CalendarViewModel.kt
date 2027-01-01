package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 某一天播出的单集。 */
data class UpcomingDay(val date: LocalDate, val episodes: List<UpcomingEpisode>)

/** 播出日历的两种列法。 */
enum class CalendarView {
    /** 正在更新的剧，按星期几。 */
    WEEKLY,

    /** 接下来播出的单集，按日期。 */
    UPCOMING,
}

data class CalendarUiState(
    val view: CalendarView = CalendarView.WEEKLY,
    val content: CalendarContent = CalendarContent.Loading,
)

/** [CalendarUiState.view] 这种列法的内容。`today` 是读取时的日期，用来写“今天”“明天”。 */
sealed interface CalendarContent {
    data object Loading : CalendarContent

    data class Error(val error: ServerError) : CalendarContent

    /** 读到了。[isEmpty] 为 true 时没有可列的。 */
    sealed interface Loaded : CalendarContent {
        val today: LocalDate
        val isEmpty: Boolean
    }

    data class Weekly(override val today: LocalDate, val days: List<WeeklyDay>) : Loaded {
        override val isEmpty get() = days.isEmpty()
    }

    data class Upcoming(override val today: LocalDate, val days: List<UpcomingDay>) : Loaded {
        override val isEmpty get() = days.isEmpty()
    }
}

/**
 * 播出日历：剧集库里正在更新的剧各在星期几更新，以及接下来 [UPCOMING_DAYS] 天播出的单集。
 * 换到一种列法时才读它；媒体库里有了新的内容时在后台重新读。
 */
@HiltViewModel(assistedFactory = CalendarViewModel.Factory::class)
class CalendarViewModel @AssistedInject constructor(
    @Assisted private val libraryId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
    posterSizeSetting: PosterSizeSetting,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(libraryId: String): CalendarViewModel
    }

    private val _uiState = MutableStateFlow(CalendarUiState())
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    val posterSize: StateFlow<PosterSize> = posterSizeSetting.size

    private var loadJob: Job? = null

    /** 读过的，换回去时马上显示。 */
    private val loaded = mutableMapOf<CalendarView, CalendarContent.Loaded>()

    init {
        load()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) {
                // 没显示的那种等换过去再读
                loaded.keys.retainAll(setOf(_uiState.value.view))
                if (loadJob?.isActive != true) load(quiet = true)
            }
        }
    }

    fun show(view: CalendarView) {
        val shown = _uiState.value.view
        if (view == shown) return
        // 正在后台重新读，说明显示着的是旧的
        if (loadJob?.isActive == true) loaded -= shown
        loadJob?.cancel()
        val known = loaded[view]
        _uiState.value = CalendarUiState(view, known ?: CalendarContent.Loading)
        if (known == null) load()
    }

    fun retry() = load()

    /** [quiet] 为 true 时是后台刷新：读取失败就保留现在的内容。 */
    private fun load(quiet: Boolean = false) {
        loadJob?.cancel()
        val view = _uiState.value.view
        if (!quiet) _uiState.value = CalendarUiState(view)
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val result = when (view) {
                CalendarView.WEEKLY -> weekly(session)
                CalendarView.UPCOMING -> upcoming(session)
            }
            when (result) {
                is ServerResult.Success -> {
                    loaded[view] = result.value
                    _uiState.value = CalendarUiState(view, result.value)
                }
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session)
                } else if (!quiet) {
                    _uiState.value = CalendarUiState(view, CalendarContent.Error(result.error))
                }
            }
        }
    }

    private suspend fun weekly(session: Session): ServerResult<CalendarContent.Loaded> = coroutineScope {
        val today = LocalDate.now()
        val ongoing = async {
            val continuing = BrowseFilter(status = SeriesStatus.CONTINUING)
            libraryService
                .browse(session, BrowseQuery(libraryId, BrowseKind.TV_SHOWS, filter = continuing), 0, MAX_ONGOING)
        }
        // 日期按当地的算，东边的时区已经是明天了
        val from = today.minusDays(UPDATING_DAYS + RHYTHM_DAYS)
        when (val aired = libraryService.airedEpisodes(session, libraryId, from, today.plusDays(1), MAX_AIRED)) {
            is ServerResult.Failure -> aired.also { ongoing.cancel() }
            is ServerResult.Success -> when (val series = ongoing.await()) {
                is ServerResult.Failure -> series
                is ServerResult.Success -> ServerResult.Success(
                    CalendarContent.Weekly(today, weeklySchedule(aired.value, series.value.items, today)),
                )
            }
        }
    }

    private suspend fun upcoming(session: Session): ServerResult<CalendarContent.Loaded> =
        when (val result = libraryService.upcomingEpisodes(session, libraryId, MAX_UPCOMING)) {
            is ServerResult.Failure -> result
            is ServerResult.Success -> {
                val today = LocalDate.now()
                ServerResult.Success(CalendarContent.Upcoming(today, upcomingDays(result.value, today)))
            }
        }

    private companion object {
        /** 服务器会给到大半年以后的，这么多足够盖住 [UPCOMING_DAYS] 天。 */
        const val MAX_UPCOMING = 300

        /** 七个星期里播过的。再多时少了最早的，只是看不出有的剧星期几更新。 */
        const val MAX_AIRED = 2000
        const val MAX_ONGOING = 1000
    }
}

/** 播出日历列到多少天以后。再往后的日期常常会变，也离得太远。 */
internal const val UPCOMING_DAYS = 30

/** 按日期分组，去掉今天之前的和 [UPCOMING_DAYS] 天以后的。同一天的按剧名和集号排。 */
internal fun upcomingDays(episodes: List<UpcomingEpisode>, today: LocalDate): List<UpcomingDay> {
    val end = today.plusDays(UPCOMING_DAYS.toLong())
    return episodes
        .filter { it.airDate >= today && it.airDate < end }
        .distinctBy { it.key }
        .groupBy { it.airDate }
        .toSortedMap()
        .map { (date, sameDay) ->
            UpcomingDay(
                date,
                sameDay.sortedWith(
                    compareBy(
                        { it.item.seriesName.orEmpty() },
                        { it.item.seasonNumber ?: 0 },
                        { it.item.episodeNumber ?: 0 },
                    ),
                ),
            )
        }
}
