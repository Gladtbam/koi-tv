package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface PersonUiState {
    data object Loading : PersonUiState

    data class Error(val error: ServerError) : PersonUiState

    /** 人物的资料和他在媒体库里的作品，作品按类型分成几行，每行按年份从新到旧。 */
    data class Loaded(
        val person: PersonDetail,
        /** 电影和视频。 */
        val movies: List<MediaItem>,
        val series: List<MediaItem>,
        /** 只在某几集里出现（客串）的单集。 */
        val episodes: List<MediaItem>,
    ) : PersonUiState {
        val isEmpty: Boolean get() = movies.isEmpty() && series.isEmpty() && episodes.isEmpty()
    }
}

@HiltViewModel(assistedFactory = PersonViewModel.Factory::class)
class PersonViewModel @AssistedInject constructor(
    @Assisted private val personId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackEvents: PlaybackEvents,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(personId: String): PersonViewModel
    }

    private val _uiState = MutableStateFlow<PersonUiState>(PersonUiState.Loading)
    val uiState: StateFlow<PersonUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    /** 后台刷新时又有作品变了：这次读到的可能是变化之前的，刷新完再刷新一次。 */
    private var refreshAgain = false

    init {
        load()
        // 看完或标记了某部作品，卡片上的进度和已看标记跟着更新
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { refreshItemsQuietly() }
        }
    }

    fun retry() = load()

    private fun load() {
        loadJob?.cancel()
        refreshAgain = false
        _uiState.value = PersonUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val items = async { libraryService.personItems(session, personId, ITEM_LIMIT) }
            val person = libraryService.person(session, personId)
            val works = items.await()
            val failure = (person as? ServerResult.Failure) ?: (works as? ServerResult.Failure)
            if (failure != null) {
                if (failure.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session.key)
                } else {
                    _uiState.value = PersonUiState.Error(failure.error)
                }
                return@launch
            }
            _uiState.value = personLoaded(
                (person as ServerResult.Success).value,
                (works as ServerResult.Success).value,
            )
        }
    }

    /** 只重新读作品，不显示加载中；读取失败就保留现在的内容。 */
    private fun refreshItemsQuietly() {
        if (_uiState.value !is PersonUiState.Loaded) return
        if (loadJob?.isActive == true) {
            refreshAgain = true
            return
        }
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val works = libraryService.personItems(session, personId, ITEM_LIMIT)) {
                is ServerResult.Success -> _uiState.update { state ->
                    if (state is PersonUiState.Loaded) personLoaded(state.person, works.value) else state
                }
                is ServerResult.Failure -> if (works.error == ServerError.SESSION_EXPIRED) sessionRepository.expire(session.key)
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                if (cause == null && refreshAgain) {
                    refreshAgain = false
                    refreshItemsQuietly()
                }
            }
        }
    }

    private companion object {
        /** 作品最多列这么多，演过几百部的人也只列最近的。 */
        const val ITEM_LIMIT = 300
    }
}

internal fun personLoaded(person: PersonDetail, works: List<MediaItem>) = PersonUiState.Loaded(
    person = person,
    movies = works.filter { it.type != MediaType.SERIES && it.type != MediaType.EPISODE },
    series = works.filter { it.type == MediaType.SERIES },
    episodes = works.filter { it.type == MediaType.EPISODE },
)
