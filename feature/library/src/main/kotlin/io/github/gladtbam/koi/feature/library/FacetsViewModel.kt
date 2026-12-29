package io.github.gladtbam.koi.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.TitleFacet
import java.text.CollationKey
import java.text.Collator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface FacetsUiState {
    data object Loading : FacetsUiState

    data class Error(val error: ServerError) : FacetsUiState

    data class Loaded(val genres: List<FacetCount>, val studios: List<FacetCount>) : FacetsUiState {
        fun of(kind: TitleFacet.Kind): List<FacetCount> = if (kind == TitleFacet.Kind.STUDIO) studios else genres
    }
}

/** 总览页的排序。 */
enum class FacetSort { COUNT, NAME }

/** 类型和制作公司总览：媒体库里有哪些类型和制作公司，各有多少部。媒体库里有了新的内容时在后台重新读。 */
@HiltViewModel(assistedFactory = FacetsViewModel.Factory::class)
class FacetsViewModel @AssistedInject constructor(
    @Assisted private val libraryId: String,
    @Assisted private val kind: BrowseKind,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackEvents: PlaybackEvents,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(libraryId: String, kind: BrowseKind): FacetsViewModel
    }

    private val _uiState = MutableStateFlow<FacetsUiState>(FacetsUiState.Loading)
    val uiState: StateFlow<FacetsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            // 在别的页面上看过、收藏了什么也会来问，但数量多半没变：等这一页显示出来再读，隔着几次变化也只读一次
            playbackEvents.refreshes.collectLatest {
                _uiState.subscriptionCount.first { it > 0 }
                loadJob?.join()
                load(quiet = true)
            }
        }
    }

    fun retry() = load()

    /** [quiet] 为 true 时是后台刷新：读取失败就保留现在的内容。 */
    private fun load(quiet: Boolean = false) {
        loadJob?.cancel()
        if (!quiet) _uiState.value = FacetsUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = libraryService.facetCounts(session, libraryId, kind)) {
                is ServerResult.Success -> {
                    val (studios, genres) = result.value.partition { it.facet.kind == TitleFacet.Kind.STUDIO }
                    _uiState.value = FacetsUiState.Loaded(genres, studios)
                }
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session.key)
                } else if (!quiet) {
                    _uiState.value = FacetsUiState.Error(result.error)
                }
            }
        }
    }
}

/** 按 [sort] 排好。数量一样的按名称排；[collator] 按界面语言，中文名按拼音。 */
internal fun List<FacetCount>.sortedFor(sort: FacetSort, collator: Collator): List<FacetCount> {
    // 每个名字的排序键只算一次：有几百家公司，比较时反复算，弱设备上换个排序要卡一下
    val keyed = map { it to collator.getCollationKey(it.facet.name) }
    val byName = compareBy<Pair<FacetCount, CollationKey>> { it.second }
    val sorted = when (sort) {
        FacetSort.NAME -> keyed.sortedWith(byName)
        FacetSort.COUNT -> keyed.sortedWith(
            compareByDescending<Pair<FacetCount, CollationKey>> { it.first.count }.then(byName),
        )
    }
    return sorted.map { it.first }
}
