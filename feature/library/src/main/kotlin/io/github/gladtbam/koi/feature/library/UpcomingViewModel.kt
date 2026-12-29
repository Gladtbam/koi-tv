package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 某一天播出的单集。 */
data class UpcomingDay(val date: LocalDate, val episodes: List<UpcomingEpisode>)

sealed interface UpcomingUiState {
    data object Loading : UpcomingUiState

    data class Error(val error: ServerError) : UpcomingUiState

    /** [days] 为空时这段时间没有要播出的。[today] 是读取时的日期，用来写“今天”“明天”。 */
    data class Loaded(val today: LocalDate, val days: List<UpcomingDay>) : UpcomingUiState
}

/** 播出日历：剧集库里接下来 [UPCOMING_DAYS] 天播出的单集，按日期分组。媒体库里有了新的内容时在后台重新读。 */
@HiltViewModel(assistedFactory = UpcomingViewModel.Factory::class)
class UpcomingViewModel @AssistedInject constructor(
    @Assisted private val libraryId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(libraryId: String): UpcomingViewModel
    }

    private val _uiState = MutableStateFlow<UpcomingUiState>(UpcomingUiState.Loading)
    val uiState: StateFlow<UpcomingUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { if (loadJob?.isActive != true) load(quiet = true) }
        }
    }

    fun retry() = load()

    /** [quiet] 为 true 时是后台刷新：读取失败就保留现在的内容。 */
    private fun load(quiet: Boolean = false) {
        loadJob?.cancel()
        if (!quiet) _uiState.value = UpcomingUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = libraryService.upcomingEpisodes(session, libraryId, LIMIT)) {
                is ServerResult.Success -> {
                    val today = LocalDate.now()
                    _uiState.value = UpcomingUiState.Loaded(today, upcomingDays(result.value, today))
                }
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session.key)
                } else if (!quiet) {
                    _uiState.value = UpcomingUiState.Error(result.error)
                }
            }
        }
    }

    private companion object {
        /** 服务器会给到大半年以后的，这么多足够盖住 [UPCOMING_DAYS] 天。 */
        const val LIMIT = 300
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
