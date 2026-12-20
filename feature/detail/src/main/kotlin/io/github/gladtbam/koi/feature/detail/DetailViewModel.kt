package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.preferredAudio
import io.github.gladtbam.koi.core.data.preferredSubtitle
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DetailUiState {
    data object Loading : DetailUiState

    data class Error(val error: ServerError) : DetailUiState

    /** 电影、单集、视频：可以直接播放，可以选版本、音轨和字幕。 */
    data class Playable(
        val detail: ItemDetail,
        val versionIndex: Int,
        val audioIndex: Int?,
        /** 选中的字幕；null 表示关闭字幕。 */
        val subtitleIndex: Int?,
    ) : DetailUiState {
        val version: MediaVersion? get() = detail.versions.getOrNull(versionIndex)
    }

    /** 剧集：按季列出单集。从某一季进来的也显示成剧集，选中那一季。 */
    data class Series(
        val detail: ItemDetail,
        val seasons: List<MediaItem>,
        val selectedSeasonId: String?,
        val episodes: EpisodeList,
        /** 主按钮播放的那一集：接下来该看的一集，没有时是第一集。 */
        val playTarget: MediaItem?,
    ) : DetailUiState
}

sealed interface EpisodeList {
    data object Loading : EpisodeList
    data object Failed : EpisodeList
    data class Loaded(val items: List<MediaItem>) : EpisodeList
}

@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
class DetailViewModel @AssistedInject constructor(
    @Assisted private val itemId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackMemory: PlaybackMemoryRepository,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
    private val playbackEvents: PlaybackEvents,
    private val playbackPrefetch: PlaybackPrefetch,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(itemId: String): DetailViewModel
    }

    private val _uiState = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private val _actionFailed = MutableStateFlow(false)

    /** 收藏或标记看过没存上时为 true，几秒后自动变回 false。 */
    val actionFailed: StateFlow<Boolean> = _actionFailed.asStateFlow()

    private var loadJob: Job? = null
    private var episodesJob: Job? = null
    private var actionFailedJob: Job? = null

    /** 这部剧（或这部电影）记下的音轨和字幕，可播放的条目默认照着选。 */
    private var trackPreference: TrackPreference? = null

    init {
        load()
        viewModelScope.launch {
            playbackEvents.userDataChanged.collect { refreshQuietly() }
        }
    }

    fun retry() = load()

    // ---- 可播放的条目 ----

    /** 换版本时音轨和字幕重新按偏好选，不同版本的轨道序号对不上。 */
    fun selectVersion(index: Int) = updatePlayable { state ->
        val version = state.detail.versions.getOrNull(index) ?: return@updatePlayable state
        state.copy(
            versionIndex = index,
            audioIndex = version.preferredAudio(trackPreference),
            subtitleIndex = version.preferredSubtitle(trackPreference),
        )
    }

    /** 选的音轨按剧记下，以后播放这部剧的其他集也照着选。 */
    fun selectAudio(index: Int) {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        updatePlayable { it.copy(audioIndex = index) }
        val track = state.version?.audioTracks?.firstOrNull { it.index == index } ?: return
        val traits = track.traits()
        trackPreference = (trackPreference ?: TrackPreference()).withAudio(traits)
        remember(state) { session, group -> playbackMemory.rememberAudio(session, group, traits) }
    }

    /** [index] 为 null 表示关闭字幕。选的字幕按剧记下。 */
    fun selectSubtitle(index: Int?) {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        updatePlayable { it.copy(subtitleIndex = index) }
        val traits = index?.let { i -> state.version?.subtitleTracks?.firstOrNull { it.index == i }?.traits() ?: return }
        trackPreference = (trackPreference ?: TrackPreference()).withSubtitle(traits)
        remember(state) { session, group -> playbackMemory.rememberSubtitle(session, group, traits) }
    }

    /** 在应用级作用域里存，选完马上离开页面也能存上。 */
    private fun remember(state: DetailUiState.Playable, save: suspend (Session, String) -> Unit) {
        val group = state.detail.item.trackPreferenceGroup
        applicationScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            save(session, group)
        }
    }

    /** 按当前选择播放；[fromStart] 为 false 时从上次的位置继续。 */
    fun playRequest(fromStart: Boolean): PlaybackRequest? {
        val state = _uiState.value as? DetailUiState.Playable ?: return null
        val version = state.version ?: return null
        val resume = state.detail.item.resumePositionMillis.takeUnless { fromStart } ?: 0
        return PlaybackRequest(
            itemId = state.detail.item.id,
            mediaSourceId = version.id,
            startPositionMillis = resume,
            audioStreamIndex = state.audioIndex,
            subtitleStreamIndex = state.subtitleIndex ?: PlaybackRequest.SUBTITLES_OFF,
        )
    }

    // ---- 收藏和看过 ----

    /** 收藏或取消收藏这一项（剧集页是整部剧）。先改界面，没存上再改回来。 */
    fun toggleFavorite() {
        val item = currentItem() ?: return
        val favorite = !item.favorite
        updateItem(item.id) { it.copy(favorite = favorite) }
        saveUserData(item.id, revert = { updateItem(item.id) { it.copy(favorite = !favorite) } }) { session ->
            libraryService.setFavorite(session, item.id, favorite)
        }
    }

    /** 电影、单集、视频：标记为看过或没看过，进度一起清掉。 */
    fun togglePlayed() {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        val item = state.detail.item
        val played = !item.played
        updateItem(item.id) { it.copy(played = played, progress = null, resumePositionMillis = null) }
        saveUserData(item.id, revert = { updateItem(item.id) { item } }) { session ->
            libraryService.setPlayed(session, item.id, played)
        }
    }

    /** 剧集页：把整部剧或某一季 [itemId] 标记为看过或没看过。存下后刷新单集列表和主按钮。 */
    fun setPlayed(itemId: String, played: Boolean) {
        saveUserData(itemId, revert = {}) { session -> libraryService.setPlayed(session, itemId, played) }
    }

    /**
     * 在应用级作用域里存，按完马上离开页面也能存上。存下后发出 [PlaybackEvents.onUserDataChanged]，
     * 这个页面、首页和媒体库都在后台刷新；没存上时调 [revert] 并短暂提示。
     */
    private fun saveUserData(itemId: String, revert: () -> Unit, save: suspend (Session) -> ServerResult<Unit>) {
        applicationScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = save(session)) {
                is ServerResult.Success -> playbackEvents.onUserDataChanged(itemId)
                is ServerResult.Failure -> {
                    revert()
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        sessionRepository.clearActive()
                    } else {
                        showActionFailed()
                    }
                }
            }
        }
    }

    private fun showActionFailed() {
        actionFailedJob?.cancel()
        _actionFailed.value = true
        actionFailedJob = viewModelScope.launch {
            delay(ACTION_FAILED_MILLIS)
            _actionFailed.value = false
        }
    }

    private fun currentItem(): MediaItem? = when (val state = _uiState.value) {
        is DetailUiState.Playable -> state.detail.item
        is DetailUiState.Series -> state.detail.item
        else -> null
    }

    /** 改页面上的条目 [itemId]；页面已经换成别的内容时不动。 */
    private fun updateItem(itemId: String, transform: (MediaItem) -> MediaItem) {
        _uiState.update { state ->
            when (state) {
                is DetailUiState.Playable -> if (state.detail.item.id == itemId) {
                    state.copy(detail = state.detail.copy(item = transform(state.detail.item)))
                } else {
                    state
                }
                is DetailUiState.Series -> if (state.detail.item.id == itemId) {
                    state.copy(detail = state.detail.copy(item = transform(state.detail.item)))
                } else {
                    state
                }
                else -> state
            }
        }
    }

    // ---- 剧集 ----

    fun selectSeason(seasonId: String) {
        val state = _uiState.value as? DetailUiState.Series ?: return
        if (state.selectedSeasonId == seasonId && state.episodes !is EpisodeList.Failed) return
        _uiState.value = state.copy(selectedSeasonId = seasonId, episodes = EpisodeList.Loading)
        loadEpisodes(state.detail.item.id, seasonId)
    }

    fun retryEpisodes() {
        val state = _uiState.value as? DetailUiState.Series ?: return
        state.selectedSeasonId?.let { selectSeason(it) }
    }

    /** 剧集主按钮：播放接下来该看的一集，看过一半的从上次的位置继续。音轨和字幕用服务器的默认选择。 */
    fun seriesPlayRequest(): PlaybackRequest? {
        val target = (_uiState.value as? DetailUiState.Series)?.playTarget ?: return null
        return PlaybackRequest(itemId = target.id, startPositionMillis = target.resumePositionMillis ?: 0)
    }

    // ---- 加载 ----

    private fun load() {
        loadJob?.cancel()
        episodesJob?.cancel()
        _uiState.value = DetailUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val detail = libraryService.itemDetail(session, itemId).orFail() ?: return@launch
            when (detail.item.type) {
                MediaType.SERIES -> loadSeries(session, detail, preferredSeasonId = null)
                MediaType.SEASON -> {
                    // 季没有自己的页面，显示所属剧集并选中这一季
                    val seriesId = detail.item.seriesId
                    if (seriesId == null) {
                        _uiState.value = DetailUiState.Error(ServerError.UNKNOWN)
                        return@launch
                    }
                    val series = libraryService.itemDetail(session, seriesId).orFail() ?: return@launch
                    loadSeries(session, series, preferredSeasonId = detail.item.id)
                }
                else -> {
                    val version = detail.versions.firstOrNull()
                    val preference = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
                    trackPreference = preference
                    _uiState.value = DetailUiState.Playable(
                        detail = detail,
                        versionIndex = 0,
                        audioIndex = version?.preferredAudio(preference),
                        subtitleIndex = version?.preferredSubtitle(preference),
                    )
                    playbackPrefetch.itemShown(session, detail)
                }
            }
        }
    }

    /**
     * 播放结束后在后台刷新进度：不显示加载中，保留当前选的版本、音轨、字幕和季；
     * 读取失败就保留现在的内容。
     */
    private fun refreshQuietly() {
        if (loadJob?.isActive == true) return
        val current = _uiState.value
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (current) {
                is DetailUiState.Playable -> {
                    val result = libraryService.itemDetail(session, current.detail.item.id)
                    if (result.isSessionExpired()) {
                        sessionRepository.clearActive()
                        return@launch
                    }
                    val detail = (result as? ServerResult.Success)?.value ?: return@launch
                    updatePlayable { it.withDetail(detail) }
                    playbackPrefetch.itemShown(session, detail)
                }
                is DetailUiState.Series -> {
                    val seriesId = current.detail.item.id
                    // 剧集和各季的看过、收藏状态也可能变了（标记了整部剧或一季），一起读
                    val (detailResult, seasonsResult, nextUp) = coroutineScope {
                        val detail = async { libraryService.itemDetail(session, seriesId) }
                        val seasons = async { libraryService.seasons(session, seriesId) }
                        val nextUp = async { libraryService.seriesNextUp(session, seriesId) }
                        Triple(detail.await(), seasons.await(), nextUp.await())
                    }
                    if (listOf(detailResult, seasonsResult, nextUp).any { it.isSessionExpired() }) {
                        sessionRepository.clearActive()
                        return@launch
                    }
                    val detail = (detailResult as? ServerResult.Success)?.value
                    val seasons = (seasonsResult as? ServerResult.Success)?.value
                    // 标记成没看过以后可能没有接下来该看的一集，这时主按钮播放第一集，由下面读单集列表时补上
                    val target = (nextUp as? ServerResult.Success)?.value
                    val nextUpFailed = nextUp is ServerResult.Failure
                    _uiState.update { state ->
                        if (state !is DetailUiState.Series) return@update state
                        state.copy(
                            detail = detail ?: state.detail,
                            seasons = seasons ?: state.seasons,
                            playTarget = if (nextUpFailed) state.playTarget else target,
                        )
                    }
                    current.selectedSeasonId?.let { loadEpisodes(seriesId, it, quiet = true) }
                }
                else -> Unit
            }
        }
    }

    /** 换成新读到的详情；原来选的版本还在就保留音轨和字幕的选择。 */
    private fun DetailUiState.Playable.withDetail(detail: ItemDetail): DetailUiState.Playable {
        val index = detail.versions.indexOfFirst { it.id == version?.id }
        if (index >= 0) return copy(detail = detail, versionIndex = index)
        val first = detail.versions.firstOrNull()
        return copy(
            detail = detail,
            versionIndex = 0,
            audioIndex = first?.preferredAudio(trackPreference),
            subtitleIndex = first?.preferredSubtitle(trackPreference),
        )
    }

    private suspend fun loadSeries(session: Session, detail: ItemDetail, preferredSeasonId: String?) {
        // 剧集页的主按钮会播放某一集：先量好网速
        playbackPrefetch.itemShown(session, detail)
        val seriesId = detail.item.id
        val (seasonsResult, nextUpResult) = coroutineScope {
            val seasons = async { libraryService.seasons(session, seriesId) }
            val nextUp = async { libraryService.seriesNextUp(session, seriesId) }
            seasons.await() to nextUp.await()
        }
        if (nextUpResult.isSessionExpired()) {
            sessionRepository.clearActive()
            return
        }
        val seasons = seasonsResult.orFail() ?: return
        val nextUp = (nextUpResult as? ServerResult.Success)?.value
        val selected = preferredSeasonId?.takeIf { id -> seasons.any { it.id == id } }
            ?: nextUp?.seasonId?.takeIf { id -> seasons.any { it.id == id } }
            // 没看过的剧从第一个正片季开始，特别篇（第 0 季）放到后面
            ?: seasons.firstOrNull { (it.seasonNumber ?: 0) > 0 }?.id
            ?: seasons.firstOrNull()?.id
        _uiState.value = DetailUiState.Series(
            detail = detail,
            seasons = seasons,
            selectedSeasonId = selected,
            episodes = if (selected == null) EpisodeList.Loaded(emptyList()) else EpisodeList.Loading,
            playTarget = nextUp,
        )
        if (selected != null) loadEpisodes(seriesId, selected)
    }

    /** [quiet] 为 true 时读取失败保留原来的单集列表。 */
    private fun loadEpisodes(seriesId: String, seasonId: String, quiet: Boolean = false) {
        episodesJob?.cancel()
        episodesJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val result = libraryService.episodes(session, seriesId, seasonId)
            if (result.isSessionExpired()) {
                sessionRepository.clearActive()
                return@launch
            }
            _uiState.update { state ->
                if (state !is DetailUiState.Series || state.selectedSeasonId != seasonId) return@update state
                when (result) {
                    is ServerResult.Success -> state.copy(
                        episodes = EpisodeList.Loaded(result.value),
                        // 没有接下来该看的一集时，主按钮播放最先加载的那一季的第一集
                        playTarget = state.playTarget ?: result.value.firstOrNull(),
                    )
                    is ServerResult.Failure -> if (quiet) state else state.copy(episodes = EpisodeList.Failed)
                }
            }
        }
    }

    /** 成功时返回结果；失败时显示错误（令牌失效则退出登录），返回 null。 */
    private suspend fun <T> ServerResult<T>.orFail(): T? = when (this) {
        is ServerResult.Success -> value
        is ServerResult.Failure -> {
            if (error == ServerError.SESSION_EXPIRED) {
                sessionRepository.clearActive()
            } else {
                _uiState.value = DetailUiState.Error(error)
            }
            null
        }
    }

    private fun ServerResult<*>.isSessionExpired() =
        this is ServerResult.Failure && error == ServerError.SESSION_EXPIRED

    private inline fun updatePlayable(transform: (DetailUiState.Playable) -> DetailUiState.Playable) {
        _uiState.update { if (it is DetailUiState.Playable) transform(it) else it }
    }

    private companion object {
        const val ACTION_FAILED_MILLIS = 3_000L
    }
}
