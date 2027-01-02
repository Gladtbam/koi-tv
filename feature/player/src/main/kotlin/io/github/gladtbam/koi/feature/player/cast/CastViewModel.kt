package io.github.gladtbam.koi.feature.player.cast

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.SubtitleChoice
import io.github.gladtbam.koi.core.data.SubtitleKeywords
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.dlna.CastPlayback
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.dlna.CastTarget
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.feature.player.HiddenSubtitles
import io.github.gladtbam.koi.feature.player.NightTime
import io.github.gladtbam.koi.feature.player.NoticeBoard
import io.github.gladtbam.koi.feature.player.PlaybackActions
import io.github.gladtbam.koi.feature.player.PlayerError
import io.github.gladtbam.koi.feature.player.PlayingPhase
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.SoundLoss
import io.github.gladtbam.koi.feature.player.SoundLossPause
import io.github.gladtbam.koi.feature.player.SystemMediaCommands
import io.github.gladtbam.koi.feature.player.SystemMediaSession
import io.github.gladtbam.koi.feature.player.audioOptions
import io.github.gladtbam.koi.feature.player.hasOnlyUnsupportedVideo
import io.github.gladtbam.koi.feature.player.playbackErrorKind
import io.github.gladtbam.koi.feature.player.playingPhase
import io.github.gladtbam.koi.feature.player.subtitleOptions
import io.github.gladtbam.koi.feature.player.toAdjustments
import io.github.gladtbam.koi.feature.player.toTuning
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.decodeFailure
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import io.github.gladtbam.koi.player.engine.toPlayerTracks
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 播放手机投来的视频。没有服务器上的条目，也就没有进度报告、转码和换集，所以不走 PlayerViewModel 那一套，
 * 直接用同一个播放引擎；播什么、怎么播按 [CastReceiver] 给的 [CastTarget] 来，实际情况报告回去给手机看。
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class CastViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    receiver: CastReceiver,
    remoteControl: RemoteControl,
    syncPlay: SyncPlay,
    private val playerFactory: KoiPlayerFactory,
    private val playbackSettings: PlaybackSettingsRepository,
    private val fontRules: FontRulesRepository,
    private val trackOrders: TrackOrders,
) : ViewModel(),
    PlaybackActions {

    private val _uiState = MutableStateFlow(CastUiState())
    val uiState: StateFlow<CastUiState> = _uiState.asStateFlow()

    private val _playback = MutableStateFlow<KoiPlayback?>(null)
    val playback: StateFlow<KoiPlayback?> = _playback.asStateFlow()

    /** 断网了，正在重新连接。 */
    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    val reconnecting: StateFlow<Boolean> = _playback
        .flatMapLatest { it?.reconnecting ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    private val night = NightTime(playbackSettings)

    val settings: StateFlow<PlaybackSettings> = night.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackSettings())

    private val screen = receiver.attach()

    private val notices =
        NoticeBoard(viewModelScope) { notice -> _uiState.update { it.copy(headphonesLost = notice != null) } }

    private val soundLossPause = SoundLossPause(viewModelScope, ::playingPhase, ::pause, leaveGroup = {}, notices)

    /** 已经照着做的那一份；手机停了投屏后为 null。 */
    private var applied: CastTarget? = null

    /** 播放器从哪里开始；没指定时为 null，直播从最新的地方开始。 */
    private var startPosition: Long? = null

    /** 按 HLS 读，见 [CastFormat]。 */
    private var hls = false
    private var formatSwitched = false

    /** 设备的解码器出过错，改用 FFmpeg。 */
    private var softwareVideo = false

    /** 这个播放器已经放出过画面。 */
    private var started = false
    private var tracksApplied = false
    private var audioTracks = emptyList<PlayerTrack>()
    private var subtitleTracks = emptyList<PlayerTrack>()

    /** 首选的音轨和字幕语言，每次开始播放时从设置里读。 */
    private var startingSettings = PlaybackSettings()

    /** 自己播完的，不是手机停的。 */
    private var ended = false
    private var loadJob: Job? = null
    private var finishJob: Job? = null
    private var mediaSession: SystemMediaSession? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!events.containsAny(*REPORTED_EVENTS)) return
            if (player.playbackState == Player.STATE_READY) started = true
            _uiState.update {
                it.copy(
                    isPlaying = player.isPlaying,
                    wantsToPlay = player.playWhenReady,
                    isBuffering = player.playbackState == Player.STATE_BUFFERING,
                )
            }
            report(player)
        }

        override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)

        override fun onPlayerError(error: PlaybackException) = onError(error)
    }

    init {
        viewModelScope.launch {
            night.settings.map { it.toAdjustments() }.distinctUntilChanged().collect { adjustments ->
                _playback.value?.adjust(adjustments)
                _uiState.update { it.copy(nightMode = adjustments.nightMode) }
            }
        }
        viewModelScope.launch { screen.target.collect(::onTarget) }
        // 播放别的了：先放掉这边的播放器，低端盒子的硬件解码器不够两个一起用
        viewModelScope.launch {
            merge(remoteControl.playRequests, syncPlay.playRequests).collect { leave() }
        }
    }

    // ---- 手机的指令 ----

    private fun onTarget(target: CastTarget?) {
        val previous = applied
        when {
            _uiState.value.finished -> Unit
            target == null -> onStopped()
            target.castId != previous?.castId -> load(target)
            else -> {
                applied = target
                if (target.media !== previous.media) _uiState.update { it.copy(title = target.media.title) }
                if (target.revision != previous.revision) follow(target, seeked = target.seek?.id != previous.seek?.id)
            }
        }
    }

    /** 手机暂停、播放或者跳转了。 */
    private fun follow(target: CastTarget, seeked: Boolean) {
        val position = target.seek?.positionMillis
        val player = _playback.value?.player
        // 播放器还在准备，或者没打开要换一种方式重来时，照新的位置开始
        if (seeked) startPosition = position
        if (player == null) return
        if (seeked && position != null) player.seekTo(position)
        player.playWhenReady = target.playing
        // 没有变化时播放器不会通知，也要让手机知道已经处理到这一次了
        report(player)
    }

    private fun load(target: CastTarget) {
        finishJob?.cancel()
        releasePlayer()
        applied = target
        startPosition = target.seek?.positionMillis
        hls = CastFormat.isHls(target.media.url, target.media.mimeType)
        formatSwitched = false
        softwareVideo = false
        ended = false
        _uiState.update {
            CastUiState(title = target.media.title, wantsToPlay = target.playing, nightMode = it.nightMode)
        }
        start()
    }

    private fun onStopped() {
        // 出错时停在错误提示上，可以重试
        if (_uiState.value.error != null) return
        if (applied == null) {
            // 打开得太晚，手机已经停了
            leave()
            return
        }
        applied = null
        releasePlayer()
        _uiState.update { CastUiState(title = it.title, nightMode = it.nightMode) }
        // 手机换一集时常常先停止再投新的，自动接着播下一集时要等它去要地址：等一等再退出，免得页面关了又开
        finishJob = viewModelScope.launch {
            delay(if (ended) NEXT_WAIT_MS else STOP_WAIT_MS)
            leave()
        }
    }

    // ---- 播放器 ----

    private fun start() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val settings = night.applied(playbackSettings.settings.first())
            val substituteRules = fontRules.rules.first()
            val target = applied ?: return@launch
            startingSettings = settings
            // 不给服务器地址和登录请求头：投来的地址和登录的服务器没有关系。
            // 刷新率、分辨率也不跟着片源切换：那要在开始播放前知道片源的，投来的只有一个地址
            val playback = playerFactory.create(
                tuning = settings.toTuning(),
                substituteRules = substituteRules,
                convertHdr = playerFactory.device.convertsUnknownHdr(settings.hdrVideo),
                softwareVideo = softwareVideo,
                networkOnly = true,
            )
            playback.adjust(settings.toAdjustments())
            started = false
            tracksApplied = false
            val player = playback.player
            player.addListener(listener)
            val item = Media3Item.Builder().setUri(target.media.url).setMimeType(CastFormat.mimeType(hls)).build()
            player.setMediaItem(item, startPosition ?: C.TIME_UNSET)
            player.playWhenReady = !soundLossPause.startsPaused() && target.playing
            player.prepare()
            _playback.value = playback
            val session = mediaSession ?: newMediaSession().also { mediaSession = it }
            val title = target.media.title ?: context.getString(R.string.player_cast)
            session.show(MediaItem(id = "cast", type = MediaType.VIDEO, name = title), settings.seekSeconds)
            session.player = player
        }
    }

    /** 换一种方式从现在的位置重新打开。 */
    private fun restart() {
        _playback.value?.player?.let { if (started) startPosition = it.currentPosition }
        releasePlayer()
        _uiState.update { it.copy(isPlaying = false, isBuffering = true) }
        start()
    }

    private fun releasePlayer() {
        loadJob?.cancel()
        val playback = _playback.value ?: return
        _playback.value = null
        mediaSession?.player = null
        playback.player.removeListener(listener)
        playback.release()
        audioTracks = emptyList()
        subtitleTracks = emptyList()
    }

    private fun report(player: Player) {
        val target = applied ?: return
        when (player.playbackState) {
            // 出错或者还没开始，出错时在 onError 里报告
            Player.STATE_IDLE -> Unit
            Player.STATE_ENDED -> {
                ended = true
                screen.ended(target)
            }
            else -> screen.report(
                target,
                CastPlayback(
                    // 别的应用在出声时播放器会先停着
                    playing = player.playWhenReady &&
                        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                    buffering = player.playbackState == Player.STATE_BUFFERING,
                    positionMillis = player.currentPosition.coerceAtLeast(0),
                    durationMillis = player.duration.takeIf { it != C.TIME_UNSET && !player.isCurrentMediaItemLive },
                ),
            )
        }
    }

    private fun onTracks(tracks: Tracks) {
        val playback = _playback.value ?: return
        // 还没读出文件里的轨道
        if (tracks.groups.isEmpty()) return
        if (tracks.hasOnlyUnsupportedVideo()) return fail(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
        val all = playback.primaryTracks(tracks).toPlayerTracks()
        audioTracks = all.filter { it.type == PlayerTrack.Type.AUDIO }
        subtitleTracks = all.filter { it.type == PlayerTrack.Type.TEXT }
        val order = trackOrders.of(startingSettings.languages)
        _uiState.update { state ->
            state.copy(
                audioOptions = order.audioOptions(audioTracks),
                subtitleOptions = order.subtitleOptions(subtitleTracks),
                selectedAudio = audioTracks.indexOfFirst { it.selected }.takeIf { it >= 0 },
                selectedSubtitle = subtitleTracks.indexOfFirst { it.selected }.takeIf { it >= 0 },
            )
        }
        if (!tracksApplied) {
            tracksApplied = true
            applyLanguages()
        }
    }

    /** 按设置里的首选语言选音轨和字幕，没有设的由播放器按文件里标的默认选。 */
    private fun applyLanguages() {
        val state = _uiState.value
        val version = MediaVersion(
            id = "",
            name = "",
            container = null,
            sizeBytes = null,
            bitrate = null,
            video = null,
            // 列表按常用语言排过（TrackOrder），自动选时要用文件里的顺序
            audioTracks = state.audioOptions.filter { it.available }.map { it.track }.sortedBy { it.index },
            subtitleTracks = state.subtitleOptions.filter { it.available }.map { it.track }.sortedBy { it.index },
            defaultAudioIndex = null,
            defaultSubtitleIndex = null,
        )
        val audio = startingSettings.languages.audioIn(version)?.also(::selectAudio)
        val keywords = SubtitleKeywords(startingSettings.subtitleKeywords)
        when (val subtitle = startingSettings.languages.subtitleIn(version, audio ?: state.selectedAudio, keywords)) {
            // 文件里标的默认那条，同一种语言里有更合关键词的就换
            SubtitleChoice.Default -> {
                val current = state.selectedSubtitle ?: return
                val better = keywords.betterThan(current, version)
                if (better != current) selectSubtitle(better)
            }
            SubtitleChoice.Off -> selectSubtitle(null)
            is SubtitleChoice.Track -> selectSubtitle(subtitle.index)
        }
    }

    private fun onError(error: PlaybackException) {
        val player = _playback.value?.player ?: return
        when {
            // 直播暂停太久，暂停的地方已经没有了：从最新的地方接着播
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                player.seekToDefaultPosition()
                player.prepare()
            }
            !started && !formatSwitched && CastFormat.guessedWrong(hls, error.errorCode) -> {
                formatSwitched = true
                hls = !hls
                restart()
            }
            !softwareVideo && error.decodeFailure()?.video == true -> {
                softwareVideo = true
                restart()
            }
            else -> fail(error.errorCode)
        }
    }

    private fun fail(errorCode: Int) {
        val target = applied ?: return
        // 解不了视频时声音可能还在播
        _playback.value?.player?.let { if (it.playbackState != Player.STATE_IDLE) it.stop() }
        _uiState.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                error = PlayerError.Playback(
                    playbackErrorKind(errorCode),
                    PlaybackException.getErrorCodeName(errorCode),
                ),
            )
        }
        screen.failed(target)
    }

    // ---- 遥控器和系统的操作；播放器变了以后由 listener 告诉手机 ----

    override fun play() {
        _playback.value?.player?.play()
    }

    override fun pause() {
        _playback.value?.player?.pause()
    }

    fun onSoundLost(loss: SoundLoss) = soundLossPause.onLost(loss)

    private fun playingPhase(): PlayingPhase {
        val player = _playback.value?.player
        return playingPhase(
            player,
            wantsToPlay = player != null && player.playWhenReady && player.playbackState != Player.STATE_ENDED,
            failed = _uiState.value.error != null,
        )
    }

    override fun togglePlay() {
        val player = _playback.value?.player ?: return
        if (player.playWhenReady) player.pause() else player.play()
    }

    override fun seekTo(positionMillis: Long) = _playback.value?.player?.seekTo(positionMillis.coerceAtLeast(0)) ?: Unit
    override fun seekNear(positionMillis: Long) =
        _playback.value?.let { seekTo(it.nearbyPosition(positionMillis)) } ?: Unit

    private val hidden = HiddenSubtitles()

    override fun toggleSubtitles() = hidden.next(_uiState.value).also(::selectSubtitle)

    override val chosenAudio: Int? get() = _uiState.value.selectedAudio

    override fun selectAudio(index: Int) {
        val track = audioTracks.getOrNull(index)?.takeIf { it.supported } ?: return
        _playback.value?.player?.selectAudioTrack(track)
    }

    override fun selectSubtitle(index: Int?) {
        val track = index?.let { subtitleTracks.getOrNull(it)?.takeIf { track -> track.supported } ?: return }
        if (index == null) _uiState.value.shownSubtitle?.let { hidden.hide(it) }
        _playback.value?.player?.selectSubtitleTrack(track)
    }

    override fun setNightMode(enabled: Boolean) {
        if (night.setNightMode(enabled)) return
        viewModelScope.launch { playbackSettings.update { it.copy(nightMode = enabled) } }
    }

    override fun retry() {
        if (!screen.retry()) leave()
    }

    private fun newMediaSession() = SystemMediaSession(
        context,
        object : SystemMediaCommands {
            override fun play() = this@CastViewModel.play()

            override fun pause() = this@CastViewModel.pause()

            override fun seekTo(positionMillis: Long) = this@CastViewModel.seekTo(positionMillis)

            override fun nextEpisode() = Unit

            override fun previousEpisode() = Unit

            override fun stop() = leave()
        },
    )

    /** 离开播放页：放掉播放器，手机上变成停止。可以多次调用。 */
    fun leave() {
        if (_uiState.value.finished) return
        _uiState.update { it.copy(finished = true, isPlaying = false) }
        finishJob?.cancel()
        // 先告诉手机停在哪里
        screen.close(applied)
        applied = null
        releasePlayer()
        mediaSession?.release()
        mediaSession = null
    }

    override fun onCleared() = leave()

    private companion object {
        /** 手机停止后等这么久再退出，见 [onStopped]。 */
        const val STOP_WAIT_MS = 1_500L

        /** 播完后等手机投下一个。 */
        const val NEXT_WAIT_MS = 4_000L

        /** 发生这些时手机要知道新的状态或位置；其余时候手机按时间自己推算。 */
        val REPORTED_EVENTS = intArrayOf(
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_PLAY_WHEN_READY_CHANGED,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
            Player.EVENT_POSITION_DISCONTINUITY,
            Player.EVENT_TIMELINE_CHANGED,
        )
    }
}
