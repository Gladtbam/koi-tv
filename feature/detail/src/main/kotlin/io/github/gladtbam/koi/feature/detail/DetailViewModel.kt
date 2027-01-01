package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PageLoad
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 详情页。选版本和轨道在 [TrackChoices]，剧集的季和单集在 [SeriesEpisodes]，收藏和看过在 [ItemMarks]。 */
@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
class DetailViewModel @AssistedInject constructor(
    @Assisted private val itemId: String,
    sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    playbackMemory: PlaybackMemoryRepository,
    playbackSettings: PlaybackSettingsRepository,
    @ApplicationScope applicationScope: CoroutineScope,
    playbackEvents: PlaybackEvents,
    userData: UserDataActions,
    private val playbackPrefetch: PlaybackPrefetch,
    relatedTitles: RelatedTitles,
    localSubtitles: LocalSubtitles,
    versionChooser: VersionChooser,
    rewatches: Rewatches,
    trackOrders: TrackOrders,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(itemId: String): DetailViewModel
    }

    private val page = DetailPage(sessionRepository)
    private val tracks = TrackChoices(
        page,
        playbackMemory,
        playbackSettings,
        localSubtitles,
        versionChooser,
        trackOrders,
        viewModelScope,
        applicationScope,
    )
    private val series = SeriesEpisodes(page, libraryService, playbackSettings, rewatches, viewModelScope)
    private val marks = ItemMarks(page, userData, viewModelScope)
    private val relatedLoader = RelatedLoader(libraryService, relatedTitles, viewModelScope)

    val uiState: StateFlow<DetailUiState> = page.state.asStateFlow()

    /** 收藏或标记看过没存上时为 true，几秒后自动变回 false。 */
    val actionFailed: StateFlow<Boolean> = marks.failed

    /** 所属合集和相似条目，详情显示出来以后在后台读。 */
    val related: StateFlow<RelatedItems> = relatedLoader.items

    private val pageLoad = PageLoad(viewModelScope)

    init {
        load()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(page.state) { cause -> pageLoad.refresh { refreshQuietly(cause) } }
        }
        viewModelScope.launch {
            // 从播放页回来：不等服务器就换成播放时选的音轨和字幕，不记录这次观看、连不上服务器时也一样
            page.state.subscriptionCount.map { it > 0 }.distinctUntilChanged().filter { it }.drop(1).collect {
                page.session()?.let { tracks.reselect(it) }
            }
        }
    }

    fun retry() = load()

    fun selectVersion(index: Int) = tracks.selectVersion(index)

    fun selectAudio(index: Int) = tracks.selectAudio(index)

    /** [index] 为 null 表示关闭字幕。 */
    fun selectSubtitle(index: Int?) = tracks.selectSubtitle(index)

    /** “记住的选择”里清除了几样，版本、音轨和字幕照现在还记着的重新选。 */
    fun chooseTracksAgain() {
        viewModelScope.launch { page.session()?.let { tracks.chooseAgain(it) } }
    }

    fun toggleFavorite() = marks.toggleFavorite()

    fun togglePlayed() = marks.togglePlayed()

    fun markPlayedUpTo() = marks.markPlayedUpTo()

    fun setPlayed(itemId: String, played: Boolean) = marks.setPlayed(itemId, played)

    fun selectSeason(seasonId: String) = series.selectSeason(seasonId)

    fun retryEpisodes() = series.retryEpisodes()

    suspend fun startRewatch(): PlaybackRequest? = series.startRewatch()

    fun stopRewatch() = series.stopRewatch()

    /** 按当前选择播放；[fromStart] 为 false 时从上次的位置继续，[recorded] 为 false 时不记录这次观看。 */
    fun playRequest(fromStart: Boolean, recorded: Boolean = true): PlaybackRequest? {
        val state = page.playable ?: return null
        val version = state.version ?: return null
        val resume = state.detail.item.resumePositionMillis.takeUnless { fromStart } ?: 0
        return PlaybackRequest(
            itemId = state.detail.item.id,
            mediaSourceId = version.id,
            startPositionMillis = resume,
            audioStreamIndex = state.audioIndex,
            subtitleStreamIndex = state.subtitleIndex ?: PlaybackRequest.SUBTITLES_OFF,
            recorded = recorded,
        )
    }

    /** 预告片或花絮：直接播放，看过一半的从上次的位置继续。 */
    fun extraPlayRequest(extra: MediaItem): PlaybackRequest =
        PlaybackRequest(itemId = extra.id, startPositionMillis = extra.resumePositionMillis ?: 0)

    /** 剧集主按钮：播放接下来该看的一集，看过一半的从上次的位置继续。音轨和字幕由播放页选。 */
    fun seriesPlayRequest(): PlaybackRequest? {
        val target = page.series?.mainEpisode ?: return null
        return PlaybackRequest(itemId = target.id, startPositionMillis = target.resumePositionMillis ?: 0)
    }

    private fun load() {
        series.cancel()
        page.state.value = DetailUiState.Loading
        pageLoad.load {
            val session = page.session() ?: return@load
            val detail = read(session, itemId) ?: return@load
            when (detail.item.type) {
                MediaType.SERIES -> showSeries(session, detail)
                MediaType.SEASON -> {
                    // 季没有自己的页面，显示所属剧集并选中这一季
                    val seriesId = detail.item.seriesId
                    if (seriesId == null) {
                        page.state.value = DetailUiState.Error(ServerError.UNKNOWN)
                        return@load
                    }
                    showSeries(session, read(session, seriesId) ?: return@load, preferredSeasonId = detail.item.id)
                }
                else -> {
                    tracks.show(session, detail)
                    tracks.chooseVersionAfter(playbackPrefetch.itemShown(session, detail), session, detail)
                }
            }
            page.item?.let { relatedLoader.load(session, it) }
        }
    }

    private suspend fun read(session: Session, itemId: String): ItemDetail? =
        page.valueOrFail(session, libraryService.itemDetail(session, itemId))

    private suspend fun showSeries(session: Session, detail: ItemDetail, preferredSeasonId: String? = null) {
        // 剧集页的主按钮会播放某一集：先量好网速
        playbackPrefetch.itemShown(session, detail)
        series.show(session, detail, preferredSeasonId)
    }

    /**
     * 播放结束后、服务器上有变化时在后台刷新：不显示加载中，保留当前选的版本和季，播放时没换过的话还有音轨、字幕；
     * 读取失败就保留现在的内容。
     */
    private suspend fun refreshQuietly(cause: RefreshCause) {
        val current = page.state.value
        val session = page.session() ?: return
        // 下面几行卡片上的进度和看过标记也可能变了
        page.item?.let { relatedLoader.load(session, it, keepSimilar = cause == RefreshCause.SERVER_CHANGE) }
        when (current) {
            is DetailUiState.Playable -> {
                val result = libraryService.itemDetail(session, current.detail.item.id)
                if (result.isSessionExpired()) {
                    page.expire(session)
                    return
                }
                val detail = (result as? ServerResult.Success)?.value ?: return
                tracks.reselect(session, detail)
                playbackPrefetch.itemShown(session, detail)
            }
            is DetailUiState.Series -> series.refresh(session, current)
            else -> Unit
        }
    }
}
