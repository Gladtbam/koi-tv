package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 剧集页的季、单集、接下来该看的一集、重看和缺失的单集。 */
internal class SeriesEpisodes(
    private val page: DetailPage,
    private val libraryService: MediaLibraryService,
    private val playbackSettings: PlaybackSettingsRepository,
    private val rewatches: Rewatches,
    private val scope: CoroutineScope,
) {
    private var episodesJob: Job? = null

    /** 这部剧没有文件的单集，见 [loadMissingEpisodes]。 */
    private var missingEpisodes: List<MissingEpisode> = emptyList()
    private var missingJob: Job? = null

    /** 整页要重新读了：正在读的单集不要了。 */
    fun cancel() {
        episodesJob?.cancel()
    }

    fun selectSeason(seasonId: String) {
        val state = page.series ?: return
        // 已经选中、也没有失败时不用重读；显示正在加载却没有在读（被打断了）时重读
        val stuck = state.episodes is EpisodeList.Loading && episodesJob?.isActive != true
        if (state.selectedSeasonId == seasonId && state.episodes !is EpisodeList.Failed && !stuck) return
        page.state.value = state.copy(selectedSeasonId = seasonId, episodes = EpisodeList.Loading)
        loadEpisodes(state.detail.item.id, seasonId)
    }

    fun retryEpisodes() {
        val state = page.series ?: return
        state.selectedSeasonId?.let { selectSeason(it) }
    }

    /** 开始重看这部剧，返回播放第一集的请求；没读到第一集时为 null。 */
    suspend fun startRewatch(): PlaybackRequest? {
        val seriesId = page.series?.detail?.item?.id ?: return null
        val first = (rewatches.start(seriesId) as? ServerResult.Success)?.value ?: return null
        page.updateSeries { it.copy(rewatch = RewatchState(first)) }
        return PlaybackRequest(itemId = first.id)
    }

    fun stopRewatch() {
        val seriesId = page.series?.detail?.item?.id ?: return
        page.updateSeries { it.copy(rewatch = null) }
        rewatches.stop(seriesId)
    }

    /** 显示刚读到的剧集 [detail]，选中 [preferredSeasonId] 这一季；为 null 时选该看的那一季。 */
    suspend fun show(session: Session, detail: ItemDetail, preferredSeasonId: String?) {
        val seriesId = detail.item.id
        val parts = readSeries(session, seriesId)
        if (parts.nextUp.isSessionExpired()) {
            page.expire(session)
            return
        }
        val seasons = page.valueOrFail(session, parts.seasons) ?: return
        val nextUp = (parts.nextUp as? ServerResult.Success)?.value
        val selected = preferredSeasonId?.takeIf { id -> seasons.any { it.id == id } }
            ?: parts.rewatch?.next?.seasonId?.takeIf { id -> seasons.any { it.id == id } }
            ?: nextUp?.seasonId?.takeIf { id -> seasons.any { it.id == id } }
            // 没看过的剧从第一个正片季开始，特别篇（第 0 季）放到后面
            ?: seasons.firstOrNull { (it.seasonNumber ?: 0) > 0 }?.id
            ?: seasons.firstOrNull()?.id
        page.state.value = DetailUiState.Series(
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

    /** 后台刷新，见 [DetailViewModel.refreshQuietly]。[current] 是刷新前的样子。 */
    suspend fun refresh(session: Session, current: DetailUiState.Series) {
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
            page.expire(session)
            return
        }
        val detail = (detailResult as? ServerResult.Success)?.value
        val seasons = (seasonsResult as? ServerResult.Success)?.value
        // 标记成没看过以后可能没有接下来该看的一集，这时主按钮播放第一集，由下面读单集列表时补上
        val target = (nextUp as? ServerResult.Success)?.value
        val nextUpFailed = nextUp is ServerResult.Failure
        val rewatch = parts.rewatch
        page.state.update { state ->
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
        val refreshed = page.series
        val selected = refreshed?.selectedSeasonId
        when {
            selected == null || selected != current.selectedSeasonId -> Unit
            // 这一季的最后一集刚从服务器删掉，服务器不再列出这一季
            refreshed.shownSeasons.none { it.id == selected } -> refreshed.shownSeasons.firstOrNull()
                ?.let { selectSeason(it.id) }
            else -> loadEpisodes(seriesId, selected)
        }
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
        missingJob = scope.launch {
            missingEpisodes = if (playbackSettings.settings.first().showMissingEpisodes) {
                (libraryService.missingEpisodes(session, seriesId) as? ServerResult.Success)?.value ?: return@launch
            } else {
                emptyList()
            }
            page.updateSeries { it.copy(missing = MissingEpisodes.of(missingEpisodes, it.seasons)) }
            // 一集文件都没有的剧，或者选中的那一季刚才还缺、现在不列了
            val state = page.series ?: return@launch
            if (state.shownSeasons.none {
                    it.id == state.selectedSeasonId
                }
            ) {
                state.shownSeasons.firstOrNull()?.let { selectSeason(it.id) }
            }
        }
    }

    /** 已经列着单集时（后台刷新），读取失败就保留原来的；还在显示正在加载的，换成可以重试的提示。 */
    private fun loadEpisodes(seriesId: String, seasonId: String) {
        episodesJob?.cancel()
        val shown = page.series
        if (shown != null && shown.missing.seasons.any { it.id == seasonId }) {
            // 服务器上没有这一季，只有缺失的单集可列
            page.state.value = shown.copy(episodes = EpisodeList.Loaded(emptyList()))
            return
        }
        episodesJob = scope.launch {
            val session = page.session() ?: return@launch
            val result = libraryService.episodes(session, seriesId, seasonId)
            if (result.isSessionExpired()) {
                page.expire(session)
                return@launch
            }
            page.state.update { state ->
                if (state !is DetailUiState.Series || state.selectedSeasonId != seasonId) return@update state
                when (result) {
                    is ServerResult.Success -> state.copy(
                        episodes = EpisodeList.Loaded(result.value),
                        // 没有接下来该看的一集时，主按钮播放最先加载的那一季的第一集
                        playTarget = state.playTarget ?: result.value.firstOrNull(),
                    )
                    is ServerResult.Failure ->
                        if (state.episodes is EpisodeList.Loaded) state else state.copy(episodes = EpisodeList.Failed)
                }
            }
        }
    }

    private companion object {
        /** 特别篇（第 0 季）排在正片季后面；服务器一般把它放在最前。 */
        fun ServerResult<List<MediaItem>>.specialsLast(): ServerResult<List<MediaItem>> = when (this) {
            is ServerResult.Success -> ServerResult.Success(value.sortedBy { it.seasonNumber == 0 })
            is ServerResult.Failure -> this
        }
    }
}
