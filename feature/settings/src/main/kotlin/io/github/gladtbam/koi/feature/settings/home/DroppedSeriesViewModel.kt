package io.github.gladtbam.koi.feature.settings.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountLists
import io.github.gladtbam.koi.core.data.DroppedSeries
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** 当前账号从“接下来”移出的剧（[NextUp]），可以重新列出。 */
@HiltViewModel
class DroppedSeriesViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val store: AccountLists<DroppedSeries>,
    private val libraryService: MediaLibraryService,
    private val nextUp: NextUp,
) : ViewModel() {

    private val attempt = MutableStateFlow(0)

    /** 最近移出的在前。服务器上已经没有的不列；读不到名字时先不列，它不影响这一页的其他设置。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal val series: StateFlow<List<MediaItem>> = sessionRepository.activeSession
        .filterNotNull()
        .distinctUntilChangedBy { it.key }
        .combine(attempt) { session, _ -> session }
        .flatMapLatest(::droppedOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun droppedOf(session: Session): Flow<List<MediaItem>> = flow {
        // 重新列出一部以后，其余的名字不用再问服务器
        var known = emptyMap<String, MediaItem>()
        store.of(session.key).collect { dropped ->
            val ids = dropped.map { it.seriesId }.asReversed()
            if (ids.any { it !in known }) {
                val read = libraryService.itemsByIds(session, ids) as? ServerResult.Success
                if (read != null) known = read.value.associateBy { it.id }
            }
            emit(ids.mapNotNull(known::get))
        }
    }

    /** 刚才没读到名字时再读一次。 */
    internal fun retry() = attempt.update { it + 1 }

    internal fun restore(id: String) = nextUp.restore(id)
}
