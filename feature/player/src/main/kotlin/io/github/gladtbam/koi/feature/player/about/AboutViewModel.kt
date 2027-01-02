package io.github.gladtbam.koi.feature.player.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.mergedByPerson
import io.github.gladtbam.koi.core.model.orNull
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 打开面板后才向服务器读的一样东西。 */
internal sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data object Failed : Loadable<Nothing>
    data class Loaded<T>(val value: T) : Loadable<T>
}

internal data class AboutUiState(
    /** 列的是哪一集、哪部电影的。 */
    val item: MediaItem? = null,
    val people: Loadable<List<CastMember>> = Loadable.Loading,
    /** 打开了谁的作品。返回演职人员后还留着，焦点回到这个人上。 */
    val person: CastMember? = null,
    val works: Loadable<List<MediaItem>> = Loadable.Loading,
    val openWork: OpenWork? = null,
)

/** 作品列表里展开看简介的一项，没有简介时是空的。 */
internal data class OpenWork(val id: String, val overview: Loadable<String>)

/** 播放页的“简介和演职人员”面板，以及从那里打开的某个人的其他作品。打开面板时才读，不耽误播放。 */
@HiltViewModel
class AboutViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AboutUiState())
    internal val uiState: StateFlow<AboutUiState> = _uiState.asStateFlow()

    private var peopleJob: Job? = null
    private var worksJob: Job? = null
    private var overviewJob: Job? = null

    /** 面板开着时，正在播的换成了 [item]。已经读到的不再读，上次没读到的再试。 */
    internal fun show(item: MediaItem) {
        val state = _uiState.value
        if (state.item?.id == item.id && state.people != Loadable.Failed) return
        peopleJob?.cancel()
        _uiState.update { it.copy(item = item, people = Loadable.Loading) }
        peopleJob = viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            // 分段影片的资料都记在第一段上
            val own = async { people(session, item.part?.filmId ?: item.id) }
            // 很多单集只写了导演和客串，主要演员写在剧集上
            val series = item.seriesId?.let { people(session, it) }
            val people = own.await()
            val loaded = if (people == null && series == null) {
                Loadable.Failed
            } else {
                Loadable.Loaded(castOf(people.orEmpty(), series.orEmpty()))
            }
            _uiState.update { it.copy(people = loaded) }
        }
    }

    internal fun openPerson(member: CastMember) {
        worksJob?.cancel()
        overviewJob?.cancel()
        _uiState.update { it.copy(person = member, works = Loadable.Loading, openWork = null) }
        worksJob = viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val works = when (val result = library.personItems(session, member.personId, WORKS_LIMIT)) {
                is ServerResult.Success -> Loadable.Loaded(otherWorks(result.value, _uiState.value.item))
                is ServerResult.Failure -> Loadable.Failed
            }
            _uiState.update { it.copy(works = works) }
        }
    }

    /** 展开一部作品的简介，再按一次收起。 */
    internal fun toggleWork(work: MediaItem) {
        overviewJob?.cancel()
        val open = _uiState.value.openWork
        // 没读到的，再按一次是重试
        if (open?.id == work.id && open.overview != Loadable.Failed) {
            _uiState.update { it.copy(openWork = null) }
            return
        }
        _uiState.update { it.copy(openWork = OpenWork(work.id, Loadable.Loading)) }
        overviewJob = viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            val overview = when (val result = library.itemDetail(session, work.id)) {
                is ServerResult.Success -> Loadable.Loaded(result.value.overview.orEmpty().trim())
                is ServerResult.Failure -> Loadable.Failed
            }
            _uiState.update { it.copy(openWork = OpenWork(work.id, overview)) }
        }
    }

    private suspend fun people(session: Session, itemId: String): List<CastMember>? =
        library.itemDetail(session, itemId).orNull()?.people

    private companion object {
        /** 单集也算在内，收起来以前要多取一些。 */
        const val WORKS_LIMIT = 300
    }
}

/** 这一集自己的在前，剧集的补在后面；演员都排在导演、编剧这些前面。 */
internal fun castOf(episode: List<CastMember>, series: List<CastMember>): List<CastMember> =
    (episode + series).mergedByPerson().sortedBy { member ->
        if (PersonKind.ACTOR in member.kinds || PersonKind.GUEST_STAR in member.kinds) 0 else 1
    }

/** 去掉正在播的这部。一部剧只列一次：剧集本身在列表里时不再列它的单集，只在几集里客串的留最近的一集。 */
internal fun otherWorks(works: List<MediaItem>, playing: MediaItem?): List<MediaItem> {
    val current = setOfNotNull(playing?.id, playing?.part?.filmId, playing?.seriesId)
    val listed = works.mapTo(mutableSetOf()) { it.id }
    return works
        .filter { it.id !in current && it.seriesId !in current && it.seriesId !in listed }
        .distinctBy { it.seriesId ?: it.id }
}
