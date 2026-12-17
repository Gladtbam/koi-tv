package io.github.gladtbam.koi.feature.player

import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.initialAudio
import io.github.gladtbam.koi.core.model.initialSubtitle
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher
import io.github.gladtbam.koi.player.engine.cjkVariant
import io.github.gladtbam.koi.player.engine.mimeType
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import io.github.gladtbam.koi.player.engine.toPlayerTracks
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.media3.common.MediaItem as Media3Item

/**
 * 播放一个条目：从服务器直接拉原文件，按请求选好音轨和字幕，并向服务器报告播放进度。
 * 剧集的一集播完后倒数几秒自动播放下一集，音轨和字幕照着这一集的选。
 *
 * 播放器跟着 ViewModel 走，页面重建时不会中断；退出时在应用级作用域里报告播放结束，
 * 页面已经关闭也能报告完。
 */
@HiltViewModel(assistedFactory = PlayerViewModel.Factory::class)
class PlayerViewModel @AssistedInject constructor(
    @Assisted private val request: PlaybackRequest,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackService: PlaybackService,
    private val playerFactory: KoiPlayerFactory,
    private val playbackEvents: PlaybackEvents,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(request: PlaybackRequest): PlayerViewModel
    }

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _playback = MutableStateFlow<KoiPlayback?>(null)

    /** 开始播放前为 null。 */
    val playback: StateFlow<KoiPlayback?> = _playback.asStateFlow()

    private val exoPlayer: ExoPlayer? get() = _playback.value?.player
    private var session: Session? = null
    private var version: MediaVersion? = null
    private var source: PlaybackSource? = null
    private var itemId: String? = null

    /** 正在播放（或正在加载）的是哪一集、怎么播；还没开始播放就失败时，重试按它重来。 */
    private var target: PlaybackRequest = request
    private var carry: TrackPreference? = null

    /** 一次播放的标识，开始、进度和结束报告都带上它；换到下一集时换一个。 */
    private var playSessionId = UUID.randomUUID().toString()

    /** 这一集之后的一集，开始播放时就去找好；不是剧集或者已经是最后一集时为 null。 */
    private var nextEpisode: MediaItem? = null
    private var nextEpisodeJob: Job? = null
    private var upNextJob: Job? = null

    /** 已经向服务器报告了开始播放。没开始就失败的话，不报告结束，免得把上次的进度清掉。 */
    private var started = false
    private var trackMatch = TrackMatch(emptyMap(), emptyMap())
    private var initialTracksApplied = false
    private var wantedAudio: Int? = null
    private var wantedSubtitle: Int? = null
    private var progressJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)

        override fun onPlaybackStateChanged(playbackState: Int) {
            updateReady { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            when (playbackState) {
                Player.STATE_READY -> if (!started) {
                    started = true
                    report(PlaybackService::reportStart)
                }
                Player.STATE_ENDED -> onEnded()
                Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateReady { it.copy(isPlaying = isPlaying) }
            if (started) report(PlaybackService::reportProgress)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && started) report(PlaybackService::reportProgress)
        }

        override fun onPlayerError(error: PlaybackException) = onPlaybackError(error)
    }

    init {
        load(request, carry = null)
    }

    fun retry() {
        val old = _playback.value
        val source = source
        val itemId = itemId
        if (old == null || source == null || itemId == null) {
            load(target, carry)
            return
        }
        // 不在原来的播放器上重新准备：那样会把整个文件头重读一遍，libass 里的字幕轨道和片源字体
        // 会再加载一份，旧的不释放。换一个新的播放器，从出错的位置接着播
        val position = old.player.currentPosition
        if (initialTracksApplied) {
            (_uiState.value as? PlayerUiState.Ready)?.let {
                wantedAudio = it.selectedAudio
                wantedSubtitle = it.selectedSubtitle
            }
        }
        old.player.removeListener(listener)
        old.release()
        updateReady { it.copy(error = null, isBuffering = true) }
        startPlayer(source, itemId, position)
    }

    fun selectAudio(index: Int) = applyAudio(index)

    /** [index] 为 null 时关闭字幕。 */
    fun selectSubtitle(index: Int?) = applySubtitle(index)

    /** 立即播放下一集，不等倒数。 */
    fun playNext() {
        val next = nextEpisode ?: return
        upNextJob?.cancel()
        upNextJob = null
        val carry = currentTrackPreference()
        // 先放掉这一集的播放器：低端盒子的硬件解码器很少，两个播放器同时占着可能起不来
        releaseCurrent()
        load(PlaybackRequest(itemId = next.id, startPositionMillis = next.resumePositionMillis ?: 0), carry)
    }

    /** [carry] 是上一集用的音轨和字幕，[target] 没有指定时照着选。 */
    private fun load(target: PlaybackRequest, carry: TrackPreference?) {
        this.target = target
        this.carry = carry
        _uiState.value = PlayerUiState.Loading
        viewModelScope.launch {
            val session = sessionRepository.activeSession.first()
            if (session == null) {
                _uiState.value = PlayerUiState.Finished
                return@launch
            }
            when (val result = libraryService.itemDetail(session, target.itemId)) {
                is ServerResult.Success -> start(session, result.value, target, carry)
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    expireSession()
                } else {
                    _uiState.value = PlayerUiState.Failed(PlayerError.Load(result.error))
                }
            }
        }
    }

    private fun start(session: Session, detail: ItemDetail, target: PlaybackRequest, carry: TrackPreference?) {
        val version = detail.versions.firstOrNull { it.id == target.mediaSourceId } ?: detail.versions.firstOrNull()
        if (version == null) {
            _uiState.value = PlayerUiState.Failed(PlayerError.NoMedia)
            return
        }
        this.session = session
        this.version = version
        wantedAudio = target.audioStreamIndex ?: carry?.audioIn(version) ?: version.initialAudio()
        wantedSubtitle = when (val index = target.subtitleStreamIndex) {
            null -> when (val choice = carry?.subtitleIn(version)) {
                SubtitleChoice.Off -> null
                is SubtitleChoice.Track -> choice.index
                SubtitleChoice.Default, null -> version.initialSubtitle()
            }
            PlaybackRequest.SUBTITLES_OFF -> null
            else -> index
        }

        val source = playbackService.directPlaySource(session, detail.item.id, version)
        this.source = source
        this.itemId = detail.item.id
        playSessionId = UUID.randomUUID().toString()
        startPlayer(source, detail.item.id, target.startPositionMillis)
        _uiState.value = PlayerUiState.Ready(
            item = detail.item,
            audioOptions = audioOptions(version, trackMatch),
            subtitleOptions = subtitleOptions(version, trackMatch),
        )
        findNextEpisode(session, detail.item)
        if (progressJob == null) {
            progressJob = viewModelScope.launch {
                while (isActive) {
                    delay(PROGRESS_INTERVAL_MS)
                    if (started && exoPlayer?.isPlaying == true) report(PlaybackService::reportProgress)
                }
            }
        }
    }

    /** 找不到下一集（出错、令牌失效）时当作没有下一集，播完就退出；令牌失效由播放请求去发现。 */
    private fun findNextEpisode(session: Session, item: MediaItem) {
        nextEpisodeJob?.cancel()
        nextEpisode = null
        val seriesId = item.seriesId
        if (item.type != MediaType.EPISODE || seriesId == null) return
        nextEpisodeJob = viewModelScope.launch {
            nextEpisode = (libraryService.nextEpisode(session, seriesId, item.id) as? ServerResult.Success)?.value
        }
    }

    /** 播完了：有下一集就倒数后自动播放，没有就退出。 */
    private fun onEnded() {
        if (_uiState.value !is PlayerUiState.Ready) {
            _uiState.value = PlayerUiState.Finished
            return
        }
        if (upNextJob?.isActive == true) return
        upNextJob = viewModelScope.launch {
            // 片子很短或者服务器慢时，播完了可能还没找到下一集，等它找完
            nextEpisodeJob?.join()
            val next = nextEpisode
            if (next == null) {
                _uiState.value = PlayerUiState.Finished
                return@launch
            }
            for (seconds in UP_NEXT_COUNTDOWN_SECONDS downTo 1) {
                updateReady { it.copy(upNext = UpNext(next, seconds)) }
                delay(1_000)
            }
            playNext()
        }
    }

    /** 这一集最后用的音轨和字幕。 */
    private fun currentTrackPreference(): TrackPreference? {
        val version = version ?: return null
        val ready = _uiState.value as? PlayerUiState.Ready ?: return null
        return TrackPreference(
            audio = version.audioTracks.firstOrNull { it.index == ready.selectedAudio },
            subtitle = version.subtitleTracks.firstOrNull { it.index == ready.selectedSubtitle },
            subtitlesOff = ready.selectedSubtitle == null && version.subtitleTracks.isNotEmpty(),
        )
    }

    /** 新建播放器并开始加载。轨道要等文件头读出来后在 [onTracks] 里按 [wantedAudio] 和 [wantedSubtitle] 选。 */
    private fun startPlayer(source: PlaybackSource, itemId: String, positionMillis: Long) {
        trackMatch = TrackMatch(emptyMap(), emptyMap())
        initialTracksApplied = false
        // ASS 字幕缺字体时的字形在这里定，播放中换字幕不变
        val subtitleVariant = version?.subtitleTracks?.firstOrNull { it.index == wantedSubtitle }?.cjkVariant()
        val playback = playerFactory.create(source.headers, subtitleVariant)
        val player = playback.player
        player.addListener(listener)
        player.setMediaItem(source.toMedia3Item(itemId), positionMillis)
        player.prepare()
        player.playWhenReady = true
        _playback.value = playback
    }

    private fun PlaybackSource.toMedia3Item(itemId: String): Media3Item {
        val subtitles = externalSubtitles.mapNotNull { subtitle ->
            val mimeType = subtitle.mimeType() ?: return@mapNotNull null
            Media3Item.SubtitleConfiguration.Builder(subtitle.url.toUri())
                .setId(TrackMatcher.externalSubtitleId(subtitle.index))
                .setMimeType(mimeType)
                .setLanguage(subtitle.language)
                .setLabel(subtitle.title)
                .build()
        }
        return Media3Item.Builder()
            .setMediaId(itemId)
            .setUri(url)
            .setSubtitleConfigurations(subtitles)
            .build()
    }

    private fun onTracks(tracks: Tracks) {
        val version = version ?: return
        // 还没读出文件里的轨道
        if (tracks.groups.isEmpty()) return
        trackMatch = TrackMatcher.match(version, tracks.toPlayerTracks())
        if (!initialTracksApplied) {
            initialTracksApplied = true
            applyAudio(wantedAudio)
            applySubtitle(wantedSubtitle)
        }
        val before = _uiState.value as? PlayerUiState.Ready
        updateReady {
            it.copy(
                audioOptions = audioOptions(version, trackMatch),
                subtitleOptions = subtitleOptions(version, trackMatch),
                selectedAudio = selectedAudio(trackMatch),
                selectedSubtitle = selectedSubtitle(trackMatch),
            )
        }
        val after = _uiState.value as? PlayerUiState.Ready
        val selectionChanged = before?.selectedAudio != after?.selectedAudio ||
            before?.selectedSubtitle != after?.selectedSubtitle
        if (started && selectionChanged) report(PlaybackService::reportProgress)
    }

    /** 想要的音轨不能播时交给播放器自己选，总比没有声音好。 */
    private fun applyAudio(index: Int?) {
        val player = exoPlayer ?: return
        player.selectAudioTrack(index?.let { trackMatch.audio[it] }?.takeIf { it.supported })
    }

    /** 想要的字幕不能显示时关掉字幕，不让播放器换成别的语言。 */
    private fun applySubtitle(index: Int?) {
        val player = exoPlayer ?: return
        player.selectSubtitleTrack(index?.let { trackMatch.subtitles[it] }?.takeIf { it.supported })
    }

    private fun onPlaybackError(error: PlaybackException) {
        if (error.isUnauthorized()) {
            viewModelScope.launch { expireSession() }
            return
        }
        updateReady {
            it.copy(error = PlayerError.Playback(playbackErrorKind(error.errorCode), error.errorCodeName))
        }
    }

    private fun PlaybackException.isUnauthorized(): Boolean =
        generateSequence<Throwable>(this) { it.cause }
            .any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode == HTTP_UNAUTHORIZED }

    /** 登录失效：删掉会话后退出播放，主页面会回到登录。 */
    private suspend fun expireSession() {
        sessionRepository.clearActive()
        _uiState.value = PlayerUiState.Finished
    }

    private fun currentReport(positionMillis: Long, isPaused: Boolean): PlaybackReport? {
        val version = version ?: return null
        val itemId = itemId ?: return null
        val ready = _uiState.value as? PlayerUiState.Ready
        return PlaybackReport(
            itemId = itemId,
            mediaSourceId = version.id,
            playSessionId = playSessionId,
            positionMillis = positionMillis,
            isPaused = isPaused,
            audioStreamIndex = ready?.selectedAudio,
            subtitleStreamIndex = ready?.selectedSubtitle,
        )
    }

    /** 报告失败不影响播放，不处理。 */
    private fun report(send: suspend PlaybackService.(Session, PlaybackReport) -> ServerResult<Unit>) {
        val player = exoPlayer ?: return
        val session = session ?: return
        val report = currentReport(player.currentPosition, isPaused = !player.isPlaying) ?: return
        viewModelScope.launch { playbackService.send(session, report) }
    }

    private inline fun updateReady(transform: (PlayerUiState.Ready) -> PlayerUiState.Ready) {
        _uiState.update { if (it is PlayerUiState.Ready) transform(it) else it }
    }

    override fun onCleared() {
        progressJob?.cancel()
        releaseCurrent()
    }

    /** 结束这一集：放掉播放器，在应用级作用域里报告播放结束，页面关了也能报告完。 */
    private fun releaseCurrent() {
        val playback = _playback.value ?: return
        val player = playback.player
        // 播完时报告片长，服务器据此标记为已看
        val position = if (player.playbackState == Player.STATE_ENDED && player.duration != C.TIME_UNSET) {
            player.duration
        } else {
            player.currentPosition
        }
        val report = currentReport(position, isPaused = true)
        player.removeListener(listener)
        playback.release()
        _playback.value = null

        val session = session
        val wasStarted = started
        started = false
        if (wasStarted && session != null && report != null) {
            applicationScope.launch {
                playbackService.reportStopped(session, report)
                playbackEvents.onPlaybackStopped(report.itemId)
            }
        }
    }

    private companion object {
        /** Jellyfin 网页端也是大约 10 秒报告一次。 */
        const val PROGRESS_INTERVAL_MS = 10_000L

        /** 一集播完后等这么多秒再播下一集，留时间按返回退出。 */
        const val UP_NEXT_COUNTDOWN_SECONDS = 10
        const val HTTP_UNAUTHORIZED = 401
    }
}
