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
import io.github.gladtbam.koi.core.model.MediaLibraryService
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

    /** 一次播放的标识，开始、进度和结束报告都带上它。 */
    private val playSessionId = UUID.randomUUID().toString()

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
                Player.STATE_ENDED -> _uiState.value = PlayerUiState.Finished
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
        load()
    }

    fun retry() {
        val old = _playback.value
        val source = source
        val itemId = itemId
        if (old == null || source == null || itemId == null) {
            load()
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

    private fun load() {
        _uiState.value = PlayerUiState.Loading
        viewModelScope.launch {
            val session = sessionRepository.activeSession.first()
            if (session == null) {
                _uiState.value = PlayerUiState.Finished
                return@launch
            }
            when (val result = libraryService.itemDetail(session, request.itemId)) {
                is ServerResult.Success -> start(session, result.value)
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    expireSession()
                } else {
                    _uiState.value = PlayerUiState.Failed(PlayerError.Load(result.error))
                }
            }
        }
    }

    private fun start(session: Session, detail: ItemDetail) {
        val version = detail.versions.firstOrNull { it.id == request.mediaSourceId } ?: detail.versions.firstOrNull()
        if (version == null) {
            _uiState.value = PlayerUiState.Failed(PlayerError.NoMedia)
            return
        }
        this.session = session
        this.version = version
        wantedAudio = request.audioStreamIndex ?: version.initialAudio()
        wantedSubtitle = when (val index = request.subtitleStreamIndex) {
            null -> version.initialSubtitle()
            PlaybackRequest.SUBTITLES_OFF -> null
            else -> index
        }

        val source = playbackService.directPlaySource(session, detail.item.id, version)
        this.source = source
        this.itemId = detail.item.id
        startPlayer(source, detail.item.id, request.startPositionMillis)
        _uiState.value = PlayerUiState.Ready(
            item = detail.item,
            audioOptions = audioOptions(version, trackMatch),
            subtitleOptions = subtitleOptions(version, trackMatch),
        )
        progressJob = viewModelScope.launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                if (started && exoPlayer?.isPlaying == true) report(PlaybackService::reportProgress)
            }
        }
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
        val ready = _uiState.value as? PlayerUiState.Ready
        return PlaybackReport(
            itemId = request.itemId,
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
        if (started && session != null && report != null) {
            applicationScope.launch {
                playbackService.reportStopped(session, report)
                playbackEvents.onPlaybackStopped(request.itemId)
            }
        }
    }

    private companion object {
        /** Jellyfin 网页端也是大约 10 秒报告一次。 */
        const val PROGRESS_INTERVAL_MS = 10_000L
        const val HTTP_UNAUTHORIZED = 401
    }
}
