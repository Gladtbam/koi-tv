package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.AutomaticTracks
import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PageLoad
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
        /** 有文件的季。 */
        val seasons: List<MediaItem>,
        val selectedSeasonId: String?,
        val episodes: EpisodeList,
        /** 接下来该看的一集，没有时是第一集。 */
        val playTarget: MediaItem?,
        /** 没有文件的单集，设置里没打开时是空的。 */
        val missing: MissingEpisodes = MissingEpisodes(),
        /** 没在重看时为 null。 */
        val rewatch: RewatchState? = null,
    ) : DetailUiState {
        /** 可以选的季：[seasons]，加上只有缺失单集的季。 */
        val shownSeasons: List<MediaItem> = missing.seasonsWith(seasons)

        /** 主按钮播放的那一集：在重看时是重看的下一集。 */
        val mainEpisode: MediaItem? = rewatch?.next ?: playTarget

        /** 没在重看时能不能开始重看。 */
        val canRewatch: Boolean = isWatchedOnce(seasons, episodes)

        /**
         * 上面显示谁的简介：焦点在某一集 [episode] 上时是这一集的，没写的用它那一季的；在某一季 [season] 上时是这一季的；
         * 都没有时是整部剧的。
         */
        fun shownOverview(episode: MediaItem?, season: MediaItem?): String? {
            val shownSeason = season ?: episode?.let {
                shownSeasons.takeIf { all -> all.size > 1 }?.firstOrNull { it.id == selectedSeasonId }
            }
            return episode?.overview ?: shownSeason?.overview ?: detail.overview
        }
    }
}

/** 详情页下面的预告片和花絮、所属合集和更多类似。读不到的部分为空，页面上就不显示。 */
data class RelatedItems(
    val extras: List<MediaItem> = emptyList(),
    val collections: List<CollectionRow> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
)

/** 条目所在的一个合集和合集里的其他条目，按年份从早到晚。 */
data class CollectionRow(val collection: MediaItem, val items: List<MediaItem>)

sealed interface EpisodeList {
    data object Loading : EpisodeList
    data object Failed : EpisodeList

    /** [items] 只有能播放的，缺失的集在 [DetailUiState.Series.missing] 里。 */
    data class Loaded(val items: List<MediaItem>) : EpisodeList
}

@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
class DetailViewModel @AssistedInject constructor(
    @Assisted private val itemId: String,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackMemory: PlaybackMemoryRepository,
    private val playbackSettings: PlaybackSettingsRepository,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
    private val playbackEvents: PlaybackEvents,
    private val userData: UserDataActions,
    private val playbackPrefetch: PlaybackPrefetch,
    private val collectionIndex: CollectionIndex,
    private val localSubtitles: LocalSubtitles,
    private val versionChooser: VersionChooser,
    private val rewatches: Rewatches,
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

    private val _related = MutableStateFlow(RelatedItems())

    /** 所属合集和相似条目，详情显示出来以后在后台读。 */
    val related: StateFlow<RelatedItems> = _related.asStateFlow()

    private val pageLoad = PageLoad(viewModelScope)
    private var episodesJob: Job? = null
    private var relatedJob: Job? = null
    private var actionFailedJob: Job? = null

    /** 这部剧没有文件的单集，见 [loadMissingEpisodes]。 */
    private var missingEpisodes: List<MissingEpisode> = emptyList()
    private var missingJob: Job? = null

    /** 这部剧（或这部电影）记下的音轨和字幕，可播放的条目默认照着选。 */
    private var trackPreference: TrackPreference? = null

    /** 设置里的首选语言，没有为这部剧选过时照着选。 */
    private var languages = LanguagePreference()

    /** 从手机传来的字幕里上次用的那条的序号；用的是片子自己的字幕时为 null。 */
    private var localSubtitleIndex: Int? = null

    /** 用户在这一页自己选过版本。 */
    private var versionPicked = false

    init {
        load()
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { cause -> pageLoad.refresh { refreshQuietly(cause) } }
        }
    }

    fun retry() = load()

    // ---- 可播放的条目 ----

    /** 换版本时音轨和字幕重新按偏好选，不同版本的轨道序号对不上。选的版本按剧记下。 */
    fun selectVersion(index: Int) {
        val detail = (_uiState.value as? DetailUiState.Playable)?.detail ?: return
        val version = detail.versions.getOrNull(index) ?: return
        versionPicked = true
        updatePlayable { it.withVersion(it.detail, version) }
        applicationScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            versionChooser.remember(session, detail, version)
        }
    }

    /** 选的音轨按剧记下，以后播放这部剧的其他集也照着选。 */
    fun selectAudio(index: Int) {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        updatePlayable { it.withAudio(index) }
        val track = state.version?.audioTracks?.firstOrNull { it.index == index } ?: return
        val traits = track.traits()
        trackPreference = (trackPreference ?: TrackPreference()).withAudio(traits)
        remember(state) { session, group -> playbackMemory.rememberAudio(session, group, traits) }
    }

    /** [index] 为 null 表示关闭字幕。选的字幕按剧记下。 */
    fun selectSubtitle(index: Int?) {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        updatePlayable { it.copy(subtitleIndex = index) }
        // 从手机传来的字幕只有这一集有，按集记，不改变这部剧其他集用的字幕
        localSubtitleIndex = index?.takeIf(LocalSubtitles::isLocal)
        val localId = localSubtitleIndex?.let(LocalSubtitles::idOf)
        applicationScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            localSubtitles.select(SubtitleItem(session.server.id, state.detail.item.id), localId)
        }
        if (localId != null) return
        val traits = index?.let { i ->
            state.version?.subtitleTracks?.firstOrNull { it.index == i }?.traits() ?: return
        }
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

    /** 按当前选择播放；[fromStart] 为 false 时从上次的位置继续，[recorded] 为 false 时不记录这次观看。 */
    fun playRequest(fromStart: Boolean, recorded: Boolean = true): PlaybackRequest? {
        val state = _uiState.value as? DetailUiState.Playable ?: return null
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

    // ---- 收藏和看过 ----

    /** 收藏或取消收藏这一项（剧集页是整部剧）。先改界面，没存上再改回来。 */
    fun toggleFavorite() {
        val item = currentItem() ?: return
        val favorite = !item.favorite
        updateItem(item.id) { it.copy(favorite = favorite) }
        userData.setFavorite(item.id, favorite) { error ->
            updateItem(item.id) { it.copy(favorite = !favorite) }
            onNotSaved(error)
        }
    }

    /** 电影、单集、视频：标记为看过或没看过，进度一起清掉。 */
    fun togglePlayed() {
        val state = _uiState.value as? DetailUiState.Playable ?: return
        val item = state.detail.item
        val played = !item.played
        updateItem(item.id) { it.copy(played = played, progress = null, resumePositionMillis = null) }
        userData.setPlayed(item.id, played) { error ->
            updateItem(item.id) { item }
            onNotSaved(error)
        }
    }

    /** 单集：这一集和之前的都标记为看过。 */
    fun markPlayedUpTo() {
        val episode = (_uiState.value as? DetailUiState.Playable)?.detail?.item ?: return
        userData.markPlayedUpTo(episode, ::onNotSaved)
    }

    /** 剧集页：把整部剧或某一季 [itemId] 标记为看过或没看过。存下后刷新单集列表和主按钮。 */
    fun setPlayed(itemId: String, played: Boolean) {
        userData.setPlayed(itemId, played, ::onNotSaved)
    }

    /** 没存上时短暂提示；令牌失效时马上会回到登录页，不用提示。 */
    private fun onNotSaved(error: ServerError) {
        if (error == ServerError.SESSION_EXPIRED) return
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
        // 已经选中、也没有失败时不用重读；显示正在加载却没有在读（被打断了）时重读
        val stuck = state.episodes is EpisodeList.Loading && episodesJob?.isActive != true
        if (state.selectedSeasonId == seasonId && state.episodes !is EpisodeList.Failed && !stuck) return
        _uiState.value = state.copy(selectedSeasonId = seasonId, episodes = EpisodeList.Loading)
        loadEpisodes(state.detail.item.id, seasonId)
    }

    fun retryEpisodes() {
        val state = _uiState.value as? DetailUiState.Series ?: return
        state.selectedSeasonId?.let { selectSeason(it) }
    }

    /** 预告片或花絮：直接播放，看过一半的从上次的位置继续。 */
    fun extraPlayRequest(extra: MediaItem): PlaybackRequest =
        PlaybackRequest(itemId = extra.id, startPositionMillis = extra.resumePositionMillis ?: 0)

    /** 剧集主按钮：播放接下来该看的一集，看过一半的从上次的位置继续。音轨和字幕由播放页选。 */
    fun seriesPlayRequest(): PlaybackRequest? {
        val target = (_uiState.value as? DetailUiState.Series)?.mainEpisode ?: return null
        return PlaybackRequest(itemId = target.id, startPositionMillis = target.resumePositionMillis ?: 0)
    }

    /** 开始重看这部剧，返回播放第一集的请求；没读到第一集时为 null。 */
    suspend fun startRewatch(): PlaybackRequest? {
        val seriesId = (_uiState.value as? DetailUiState.Series)?.detail?.item?.id ?: return null
        val first = (rewatches.start(seriesId) as? ServerResult.Success)?.value ?: return null
        updateSeries { it.copy(rewatch = RewatchState(first)) }
        return PlaybackRequest(itemId = first.id)
    }

    fun stopRewatch() {
        val seriesId = (_uiState.value as? DetailUiState.Series)?.detail?.item?.id ?: return
        updateSeries { it.copy(rewatch = null) }
        rewatches.stop(seriesId)
    }

    // ---- 加载 ----

    private fun load() {
        episodesJob?.cancel()
        _uiState.value = DetailUiState.Loading
        pageLoad.load {
            val session = sessionRepository.activeSession.first() ?: return@load
            val detail = libraryService.itemDetail(session, itemId).orFail(session) ?: return@load
            when (detail.item.type) {
                MediaType.SERIES -> loadSeries(session, detail, preferredSeasonId = null)
                MediaType.SEASON -> {
                    // 季没有自己的页面，显示所属剧集并选中这一季
                    val seriesId = detail.item.seriesId
                    if (seriesId == null) {
                        _uiState.value = DetailUiState.Error(ServerError.UNKNOWN)
                        return@load
                    }
                    val series = libraryService.itemDetail(session, seriesId).orFail(session) ?: return@load
                    loadSeries(session, series, preferredSeasonId = detail.item.id)
                }
                else -> {
                    val (shown, localIndex) = detail.withLocalSubtitles(session)
                    localSubtitleIndex = localIndex
                    val version = versionChooser.choose(session, detail)
                    val preference = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
                    trackPreference = preference
                    languages = playbackSettings.settings.first().languages
                    val audioIndex = version?.let(automaticTracks()::audio)
                    _uiState.value = DetailUiState.Playable(
                        detail = shown,
                        versionIndex = detail.versions.indexOf(version).coerceAtLeast(0),
                        audioIndex = audioIndex,
                        subtitleIndex = automaticSubtitle(version, audioIndex),
                    )
                    chooseVersionAfter(playbackPrefetch.itemShown(session, detail), session, detail)
                }
            }
            currentItem()?.let { loadRelated(session, it) }
        }
    }

    /** 网速量好后重新挑一次版本：不够播 4K 时换成能直接播放的 1080p。用户已经自己选了就不动。 */
    private fun chooseVersionAfter(measuring: Job, session: Session, detail: ItemDetail) {
        if (detail.versions.size <= 1) return
        viewModelScope.launch {
            measuring.join()
            val chosen = versionChooser.choose(session, detail)
            if (!versionPicked) {
                updatePlayable { if (it.version?.id == chosen?.id) it else it.withVersion(it.detail, chosen) }
            }
        }
    }

    /**
     * 读所属合集和相似条目，不挡详情页；只有电影、剧集和视频有。读不到的部分保留原来的
     * （第一次读就是空的，页面上不显示）。
     *
     * 合集放在最后：第一次要把账号的全部合集读一遍（见 [CollectionIndex]），不能挡着前面的，也不和它们抢着请求。
     *
     * [keepSimilar] 为 true 时相似的还是现在这几部，只重新读观看状态：服务器把一样像的随机排，每次请求都不一样，
     * 用户可能正看着这一行。
     */
    private fun loadRelated(session: Session, item: MediaItem, keepSimilar: Boolean = false) {
        if (item.type !in RELATED_TYPES) return
        relatedJob?.cancel()
        relatedJob = viewModelScope.launch {
            val shown = _related.value.similar.takeIf { keepSimilar && it.isNotEmpty() }
            val similar = async {
                if (shown == null) {
                    libraryService.similarItems(session, item.id, SIMILAR_LIMIT)
                } else {
                    libraryService.itemsByIds(
                        session,
                        shown.map { it.id },
                    )
                }
            }
            val extras = async { libraryService.extras(session, item.id) }
            val similarItems = (similar.await() as? ServerResult.Success)?.value
            val extraItems = (extras.await() as? ServerResult.Success)?.value
            _related.update { current ->
                current.copy(
                    extras = extraItems ?: current.extras,
                    similar = similarItems?.filter { it.type in OPENABLE_TYPES } ?: current.similar,
                )
            }
            val collections = collectionRows(session, item.id) ?: return@launch
            _related.update { it.copy(collections = collections) }
        }
    }

    /** 每个包含它的合集一行，列出合集里的其他条目；合集的索引读不到时为 null。 */
    private suspend fun collectionRows(session: Session, itemId: String): List<CollectionRow>? {
        val containing = (collectionIndex.collectionsContaining(session, itemId) as? ServerResult.Success)?.value
            ?: return null
        return coroutineScope {
            containing.take(MAX_COLLECTION_ROWS).map { contents ->
                async {
                    val others = contents.itemIds.filter { it != itemId }
                    if (others.isEmpty()) return@async null
                    (libraryService.itemsByIds(session, others) as? ServerResult.Success)?.value
                        ?.filter { it.type in OPENABLE_TYPES }
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { CollectionRow(contents.collection, it) }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * 播放结束后、服务器上有变化时在后台刷新：不显示加载中，保留当前选的版本、音轨、字幕和季；
     * 读取失败就保留现在的内容。
     */
    private suspend fun refreshQuietly(cause: RefreshCause) {
        val current = _uiState.value
        val session = sessionRepository.activeSession.first() ?: return
        // 下面几行卡片上的进度和看过标记也可能变了
        currentItem()?.let { loadRelated(session, it, keepSimilar = cause == RefreshCause.SERVER_CHANGE) }
        when (current) {
            is DetailUiState.Playable -> {
                val result = libraryService.itemDetail(session, current.detail.item.id)
                if (result.isSessionExpired()) {
                    sessionRepository.expire(session.key)
                    return
                }
                val detail = (result as? ServerResult.Success)?.value ?: return
                val (shown, localIndex) = detail.withLocalSubtitles(session)
                // 刚才播放时传了字幕、删了字幕或者换了别的字幕
                val changed = localIndex != localSubtitleIndex
                localSubtitleIndex = localIndex
                val chosen = versionChooser.choose(session, shown)
                updatePlayable { state ->
                    val updated = state.withDetail(shown, chosen)
                    if (!changed) return@updatePlayable updated
                    updated.copy(subtitleIndex = automaticSubtitle(updated.version, updated.audioIndex))
                }
                playbackPrefetch.itemShown(session, detail)
            }
            is DetailUiState.Series -> {
                val seriesId = current.detail.item.id
                // 剧集和各季的看过、收藏状态也可能变了（标记了整部剧或一季），一起读
                val (detailResult, parts) = coroutineScope {
                    val detail = async { libraryService.itemDetail(session, seriesId) }
                    val parts = async { readSeries(session, seriesId) }
                    detail.await() to parts.await()
                }
                val seasonsResult = parts.seasons
                val nextUp = parts.nextUp
                if (listOf(detailResult, seasonsResult, nextUp).any { it.isSessionExpired() }) {
                    sessionRepository.expire(session.key)
                    return
                }
                val detail = (detailResult as? ServerResult.Success)?.value
                val seasons = (seasonsResult as? ServerResult.Success)?.value
                // 标记成没看过以后可能没有接下来该看的一集，这时主按钮播放第一集，由下面读单集列表时补上
                val target = (nextUp as? ServerResult.Success)?.value
                val nextUpFailed = nextUp is ServerResult.Failure
                val rewatch = parts.rewatch
                _uiState.update { state ->
                    if (state !is DetailUiState.Series) return@update state
                    state.copy(
                        detail = detail ?: state.detail,
                        seasons = seasons ?: state.seasons,
                        missing = MissingEpisodes.of(missingEpisodes, seasons ?: state.seasons),
                        // 还在重看，只是这次没读到下一集：留着原来的
                        rewatch = if (rewatch != null && rewatch.next == null) state.rewatch ?: rewatch else rewatch,
                        // 没有接下来该看的一集时先用这一季的第一集，免得主按钮消失一下（焦点会跟着跑掉）
                        playTarget = when {
                            nextUpFailed -> state.playTarget
                            target != null -> target
                            // 正在看的季只有缺失的单集，没有第一集可用
                            state.missing.seasons.any { it.id == state.selectedSeasonId } -> state.playTarget
                            else -> (state.episodes as? EpisodeList.Loaded)?.items?.firstOrNull()
                        },
                    )
                }
                // 刷新期间换了季时，新选的那一季正在读，不打断它
                val refreshed = _uiState.value as? DetailUiState.Series
                val selected = refreshed?.selectedSeasonId
                when {
                    selected == null || selected != current.selectedSeasonId -> Unit
                    // 这一季的最后一集刚从服务器删掉，服务器不再列出这一季
                    refreshed.shownSeasons.none { it.id == selected } -> refreshed.shownSeasons.firstOrNull()
                        ?.let { selectSeason(it.id) }
                    else -> loadEpisodes(seriesId, selected, quiet = true)
                }
                loadMissingEpisodes(session, seriesId)
            }
            else -> Unit
        }
    }

    /** 各个版本里加上从手机传来的字幕，以及上次用的那条的序号。 */
    private suspend fun ItemDetail.withLocalSubtitles(session: Session): Pair<ItemDetail, Int?> {
        val local = localSubtitles.load(SubtitleItem(session.server.id, item.id))
        return copy(versions = versions.map { it.withLocalSubtitles(local.files) }) to local.selected?.trackIndex
    }

    /** 换成新读到的详情；原来选的版本还在就保留音轨和字幕的选择，不在了就换成 [chosen]。 */
    private fun DetailUiState.Playable.withDetail(detail: ItemDetail, chosen: MediaVersion?): DetailUiState.Playable {
        val index = detail.versions.indexOfFirst { it.id == version?.id }
        return if (index >= 0) copy(detail = detail, versionIndex = index) else withVersion(detail, chosen)
    }

    /** 换成 [detail] 里的 [version]，音轨和字幕也跟着重新选。 */
    private fun DetailUiState.Playable.withVersion(detail: ItemDetail, version: MediaVersion?): DetailUiState.Playable {
        val audioIndex = version?.let(automaticTracks()::audio)
        return copy(
            detail = detail,
            versionIndex = detail.versions.indexOfFirst { it.id == version?.id }.coerceAtLeast(0),
            audioIndex = audioIndex,
            subtitleIndex = automaticSubtitle(version, audioIndex),
        )
    }

    /** 换成 [index] 这条音轨。字幕是自动选的就按新的音轨重新选，设置了听得懂的语言时可能要开关；自己选的不动。 */
    private fun DetailUiState.Playable.withAudio(index: Int): DetailUiState.Playable {
        val automatic = subtitleIndex == automaticSubtitle(version, audioIndex)
        return copy(
            audioIndex = index,
            subtitleIndex = if (automatic) automaticSubtitle(version, index) else subtitleIndex,
        )
    }

    private fun automaticTracks() = AutomaticTracks(listOfNotNull(trackPreference), languages, localSubtitleIndex)

    /** 播 [audioIndex] 时自动选的字幕。 */
    private fun automaticSubtitle(version: MediaVersion?, audioIndex: Int?): Int? =
        version?.let { automaticTracks().subtitle(it, audioIndex) }

    private suspend fun loadSeries(session: Session, detail: ItemDetail, preferredSeasonId: String?) {
        // 剧集页的主按钮会播放某一集：先量好网速
        playbackPrefetch.itemShown(session, detail)
        val seriesId = detail.item.id
        val parts = readSeries(session, seriesId)
        if (parts.nextUp.isSessionExpired()) {
            sessionRepository.expire(session.key)
            return
        }
        val seasons = parts.seasons.orFail(session) ?: return
        val nextUp = (parts.nextUp as? ServerResult.Success)?.value
        val selected = preferredSeasonId?.takeIf { id -> seasons.any { it.id == id } }
            ?: parts.rewatch?.next?.seasonId?.takeIf { id -> seasons.any { it.id == id } }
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
            rewatch = parts.rewatch,
        )
        if (selected != null) loadEpisodes(seriesId, selected)
        loadMissingEpisodes(session, seriesId)
    }

    /** 剧集页一起读的几项。 */
    private class SeriesParts(
        val seasons: ServerResult<List<MediaItem>>,
        val nextUp: ServerResult<MediaItem?>,
        val rewatch: RewatchState?,
    )

    private suspend fun readSeries(session: Session, seriesId: String): SeriesParts = coroutineScope {
        val seasons = async { libraryService.seasons(session, seriesId).specialsLast() }
        val nextUp = async { libraryService.seriesNextUp(session, seriesId) }
        val rewatch = async { readRewatch(session, seriesId) }
        SeriesParts(seasons.await(), nextUp.await(), rewatch.await())
    }

    /** 没在重看时为 null。 */
    private suspend fun readRewatch(session: Session, seriesId: String): RewatchState? =
        when (val result = rewatches.next(session, seriesId)) {
            is ServerResult.Success -> result.value?.let(::RewatchState)
            is ServerResult.Failure -> RewatchState(next = null)
        }

    /** 设置里打开了“显示缺失的单集”才读。季多的剧要问好几次，页面先显示，读到了再补上；读不到时用上次读到的。 */
    private fun loadMissingEpisodes(session: Session, seriesId: String) {
        missingJob?.cancel()
        missingJob = viewModelScope.launch {
            missingEpisodes = if (playbackSettings.settings.first().showMissingEpisodes) {
                (libraryService.missingEpisodes(session, seriesId) as? ServerResult.Success)?.value ?: return@launch
            } else {
                emptyList()
            }
            updateSeries { it.copy(missing = MissingEpisodes.of(missingEpisodes, it.seasons)) }
            // 一集文件都没有的剧，或者选中的那一季刚才还缺、现在不列了
            val state = _uiState.value as? DetailUiState.Series ?: return@launch
            if (state.shownSeasons.none {
                    it.id == state.selectedSeasonId
                }
            ) {
                state.shownSeasons.firstOrNull()?.let { selectSeason(it.id) }
            }
        }
    }

    /** [quiet] 为 true 时读取失败保留原来的单集列表。 */
    private fun loadEpisodes(seriesId: String, seasonId: String, quiet: Boolean = false) {
        episodesJob?.cancel()
        val shown = _uiState.value as? DetailUiState.Series
        if (shown != null && shown.missing.seasons.any { it.id == seasonId }) {
            // 服务器上没有这一季，只有缺失的单集可列
            _uiState.value = shown.copy(episodes = EpisodeList.Loaded(emptyList()))
            return
        }
        episodesJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            val result = libraryService.episodes(session, seriesId, seasonId)
            if (result.isSessionExpired()) {
                sessionRepository.expire(session.key)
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
    private suspend fun <T> ServerResult<T>.orFail(session: Session): T? = when (this) {
        is ServerResult.Success -> value
        is ServerResult.Failure -> {
            if (error == ServerError.SESSION_EXPIRED) {
                sessionRepository.expire(session.key)
            } else {
                _uiState.value = DetailUiState.Error(error)
            }
            null
        }
    }

    private fun ServerResult<*>.isSessionExpired() =
        this is ServerResult.Failure && error == ServerError.SESSION_EXPIRED

    private inline fun updateSeries(transform: (DetailUiState.Series) -> DetailUiState.Series) {
        _uiState.update { if (it is DetailUiState.Series) transform(it) else it }
    }

    private inline fun updatePlayable(transform: (DetailUiState.Playable) -> DetailUiState.Playable) {
        _uiState.update { if (it is DetailUiState.Playable) transform(it) else it }
    }

    private companion object {
        const val ACTION_FAILED_MILLIS = 3_000L

        /** 特别篇（第 0 季）排在正片季后面；服务器一般把它放在最前。 */
        fun ServerResult<List<MediaItem>>.specialsLast(): ServerResult<List<MediaItem>> = when (this) {
            is ServerResult.Success -> ServerResult.Success(value.sortedBy { it.seasonNumber == 0 })
            is ServerResult.Failure -> this
        }

        /** 有所属合集和相似条目的类型。单集和季跟着剧集，不单独列。 */
        val RELATED_TYPES = setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.VIDEO)

        /** 能打开详情页的类型；文件夹之类的不放进卡片行。 */
        val OPENABLE_TYPES =
            setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.SEASON, MediaType.EPISODE, MediaType.VIDEO)

        const val SIMILAR_LIMIT = 16

        /** 一部电影同时在好几个合集里时，最多列这么多个。 */
        const val MAX_COLLECTION_ROWS = 3
    }
}
