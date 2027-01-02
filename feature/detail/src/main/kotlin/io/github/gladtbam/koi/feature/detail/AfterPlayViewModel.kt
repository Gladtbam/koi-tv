package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PageLoad
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.orNull
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface AfterPlayUiState {
    data object Loading : AfterPlayUiState

    /** 两种至少有一种。 */
    data class Loaded(val collections: List<CollectionRow>, val similar: List<MediaItem>) : AfterPlayUiState

    /** 没有可以推荐的，或者没读到：不显示这一页。 */
    data object Nothing : AfterPlayUiState
}

/** 放完 [titleId]（电影或者整部剧）以后，列出接着可以看的。 */
@HiltViewModel(assistedFactory = AfterPlayViewModel.Factory::class)
class AfterPlayViewModel @AssistedInject constructor(
    @Assisted private val titleId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val relatedTitles: RelatedTitles,
    playbackEvents: PlaybackEvents,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(titleId: String): AfterPlayViewModel
    }

    private val _uiState = MutableStateFlow<AfterPlayUiState>(AfterPlayUiState.Loading)
    val uiState: StateFlow<AfterPlayUiState> = _uiState.asStateFlow()

    private val pageLoad = PageLoad(viewModelScope)

    init {
        pageLoad.load { load() }
        // 从这里又看了一部，回来时卡片上的进度和已看标记跟着更新
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { pageLoad.refresh { refreshQuietly() } }
        }
    }

    private suspend fun load() {
        val session = sessionRepository.activeSession.first()
        if (session == null) {
            _uiState.value = AfterPlayUiState.Nothing
            return
        }
        // 刚放完，用户在等：有一样没读到，就只列另一样
        val loaded = coroutineScope {
            val similar = async {
                withTimeoutOrNull(TIMEOUT) { relatedTitles.similar(session, titleId) as? ServerResult.Success }
            }
            val collections =
                withTimeoutOrNull(TIMEOUT) { relatedTitles.collections(session, titleId) }.orEmpty()
            val listed = collections.flatMapTo(mutableSetOf(titleId)) { row -> row.items.map { it.id } }
            AfterPlayUiState.Loaded(
                collections = collections,
                // 没看过的在前
                similar = similar.await()?.value.orEmpty()
                    .filter { it.type in RelatedTitles.OPENABLE_TYPES && it.id !in listed }
                    .sortedBy { it.played },
            )
        }
        val empty = loaded.collections.isEmpty() && loaded.similar.isEmpty()
        _uiState.value = if (empty) AfterPlayUiState.Nothing else loaded
    }

    /** 还是这几部，只重新读观看状态：相似的每次请求都不一样，不能在用户眼前换掉。读不到就保留现在的。 */
    private suspend fun refreshQuietly() {
        val shown = _uiState.value as? AfterPlayUiState.Loaded ?: return
        val session = sessionRepository.activeSession.first() ?: return
        val ids = (shown.collections.flatMap { it.items } + shown.similar).map { it.id }.distinct()
        val fresh = libraryService.itemsByIds(session, ids).orNull()
            ?.associateBy { it.id } ?: return
        fun List<MediaItem>.updated() = map { fresh[it.id] ?: it }
        _uiState.update {
            shown.copy(
                collections = shown.collections.map { it.copy(items = it.items.updated()) },
                similar = shown.similar.updated(),
            )
        }
    }

    private companion object {
        /** 第一次读合集要把账号的全部合集读一遍，等不了那么久。 */
        val TIMEOUT = 5.seconds
    }
}
