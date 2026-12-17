package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(itemId: String): DetailViewModel
    }

    private val _uiState = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var episodesJob: Job? = null

    init {
        load()
    }

    fun retry() = load()

    // ---- 可播放的条目 ----

    /** 换版本时音轨和字幕回到这个版本的默认选择，不同版本的轨道序号对不上。 */
    fun selectVersion(index: Int) = updatePlayable { state ->
        val version = state.detail.versions.getOrNull(index) ?: return@updatePlayable state
        state.copy(versionIndex = index, audioIndex = version.initialAudio(), subtitleIndex = version.initialSubtitle())
    }

    fun selectAudio(index: Int) = updatePlayable { it.copy(audioIndex = index) }

    /** [index] 为 null 表示关闭字幕。 */
    fun selectSubtitle(index: Int?) = updatePlayable { it.copy(subtitleIndex = index) }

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
                    _uiState.value = DetailUiState.Playable(
                        detail = detail,
                        versionIndex = 0,
                        audioIndex = version?.initialAudio(),
                        subtitleIndex = version?.initialSubtitle(),
                    )
                }
            }
        }
    }

    private suspend fun loadSeries(session: Session, detail: ItemDetail, preferredSeasonId: String?) {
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

    private fun loadEpisodes(seriesId: String, seasonId: String) {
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
                    is ServerResult.Failure -> state.copy(episodes = EpisodeList.Failed)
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
}

/** 默认音轨：服务器按用户语言偏好选的那条，没有就用文件里标为默认的，再没有就第一条。 */
internal fun MediaVersion.initialAudio(): Int? =
    defaultAudioIndex?.takeIf { index -> audioTracks.any { it.index == index } }
        ?: audioTracks.firstOrNull { it.isDefault }?.index
        ?: audioTracks.firstOrNull()?.index

/** 默认字幕：服务器按用户字幕设置选的那条；服务器说不开就不开。 */
internal fun MediaVersion.initialSubtitle(): Int? =
    defaultSubtitleIndex?.takeIf { index -> subtitleTracks.any { it.index == index } }
