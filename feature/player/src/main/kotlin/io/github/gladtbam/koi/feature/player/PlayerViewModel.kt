package io.github.gladtbam.koi.feature.player

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.ParallelLoadingSetting
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PlayerKeyHelp
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUploadServer
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackIssue
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.qualityOptions
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.LoadedFont
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import io.github.gladtbam.koi.player.engine.TrackLayout
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher
import io.github.gladtbam.koi.player.engine.decodeFailure
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import io.github.gladtbam.koi.player.engine.toPlayerTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 播放一个条目：设备能解就从服务器直接拉原文件，解不了就请服务器转码，按请求选好音轨和字幕，并向服务器报告播放进度。
 * 转码时字幕不烧进画面，仍由 Koi 渲染。剧集的一集播完后，设置里开着自动播放下一集时直接播下一集，音轨和字幕照着这一集的选。
 * 用户在播放中选的音轨和字幕按剧记下，下次没指定时照着选；调过的字幕延迟按文件记下。
 *
 * 播放器跟着 ViewModel 走，页面重建时不会中断；退出时在应用级作用域里报告播放结束，
 * 页面已经关闭也能报告完。
 */
@HiltViewModel(assistedFactory = PlayerViewModel.Factory::class)
class PlayerViewModel @AssistedInject constructor(
    @Assisted private val request: PlaybackRequest,
    @param:ApplicationContext private val context: Context,
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackService: PlaybackService,
    private val playerFactory: KoiPlayerFactory,
    private val playbackSettings: PlaybackSettingsRepository,
    private val playbackMemory: PlaybackMemoryRepository,
    private val remoteControl: RemoteControl,
    private val playbackPrefetch: PlaybackPrefetch,
    private val fontRules: FontRulesRepository,
    private val localSubtitles: LocalSubtitles,
    private val subtitleUploads: SubtitleUploadServer,
    private val telemetry: Telemetry,
    private val versionChooser: VersionChooser,
    private val collectionIndex: CollectionIndex,
    private val keyHelp: PlayerKeyHelp,
    private val parallelLoading: ParallelLoadingSetting,
    playPlans: PlayPlans.Factory,
    playbackReporting: PlaybackReporting.Factory,
    screenshots: PlayerScreenshots.Factory,
    localNetwork: LocalNetworkAccess,
    syncPlay: SyncPlay,
    castReceiver: CastReceiver,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel(), PlayerActions {

    @AssistedFactory
    interface Factory {
        fun create(request: PlaybackRequest): PlayerViewModel
    }

    /** 界面状态、播放器和正在播的条目，和拆出去的各部分共用。 */
    private val stage = PlayerStage()
    val uiState: StateFlow<PlayerUiState> = stage.ui.asStateFlow()

    /** 开始播放前为 null。 */
    val playback: StateFlow<KoiPlayback?> = stage.playback.asStateFlow()

    /** 播放页遥控器按键对应的操作，设置里改了马上生效。 */
    val keyBindings: StateFlow<KeyBindings> = playbackSettings.settings
        .map { RemoteKeyBindings.resolveAll(it.remoteKeyBindings, it.remoteLongPressBindings) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RemoteKeyBindings.resolveAll(emptyMap(), emptyMap()))

    /** 快退、快进一次走几秒，设置里改了马上生效。 */
    val seekSeconds: StateFlow<SeekSeconds> = playbackSettings.settings
        .map { it.seekSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SeekSeconds())

    private val notices = NoticeBoard(viewModelScope) { notice -> stage.update { it.copy(notice = notice) } }

    /** 手机发来的消息；没有时为 null。 */
    val remoteMessage: StateFlow<RemoteMessage?> = notices.message

    private val display = DisplaySwitching(viewModelScope, ::onDisplaySettled)

    /** 开始播放前要播放页切换的显示模式，见 [DisplayModeRequest]。 */
    val displayModeRequest: StateFlow<DisplayModeRequest?> = display.request

    private val sources = SourceChooser(playerFactory, playbackService)

    private val exoPlayer: ExoPlayer? get() = stage.player

    /** 正在播的条目，见 [PlayerStage.playing]。 */
    private var playing: PlayingItem? by stage::playing
    private var source: PlaybackSource? by stage::source

    private val plans = playPlans.create(stage)

    private val subtitlePage = LanPageController(subtitleUploads, localNetwork, viewModelScope)

    /** 收字幕的局域网网页，只在“从手机添加字幕”面板显示时开着。 */
    val subtitlePageState: StateFlow<LanPageState> = subtitlePage.state

    private val screenshots = screenshots.create(viewModelScope, notify = notices::show)

    /** 存着几张截图。 */
    val screenshotCount: StateFlow<Int> = this.screenshots.count

    /** 给手机看截图的局域网网页，只在“在手机上查看截图”面板显示时开着。 */
    val screenshotPageState: StateFlow<LanPageState> = this.screenshots.pageState

    private val frameSteps = FrameSteps(
        viewModelScope,
        step = { forward -> stage.playback.value?.frames?.step(forward) },
        sync = { stage.playback.value?.frames?.sync() },
    )

    /** 童锁，这次观看内有效，换集也不变。 */
    internal val childLock = ChildLock()

    /** 这次播放让本机的解码器把 HDR 转成 SDR，见 [HdrOutput.SDR_ON_DEVICE]。 */
    private var convertHdr = false

    /** 现在的播放器先用 FFmpeg 软解视频。 */
    private var softwareVideo = false

    /** 正在播放（或正在加载）的是哪一集、怎么播；还没开始播放就失败时，重试按它重来。 */
    private var target: PlaybackRequest = request

    /** 开始播放时从设置读，播放中不变。 */
    private var tuning = PlaybackSettings().toTuning()

    /** 播放中能改、马上生效的：字幕时间、声音、速度、画面比例。 */
    private val live = LiveSettings(
        stage, viewModelScope, applicationScope, playbackSettings, playbackMemory,
        soundOutput = { playerFactory.soundOutput.value },
    )
    override val adjust: LiveAdjustments get() = live

    /** 睡眠定时，这次观看内有效，换集也不变。 */
    private val sleep = SleepCountdown(
        viewModelScope,
        onChange = { timer, seconds -> stage.update { it.copy(sleepTimer = timer, sleepPromptSeconds = seconds) } },
        onTimeUp = ::stopForSleep,
    )

    private var filmParts: FilmParts? by stage::filmParts

    /** 睡眠定时选了“本集结束”，而且正在播的放完就算结束：分段影片要到最后一段。 */
    private val endsHere: Boolean get() = sleep.endsWithEpisode && filmParts?.next(playing?.id.orEmpty()) == null

    private val upNext = UpNext(viewModelScope, libraryService, playbackSettings, collectionIndex::nextMovie)
    private val nextItemPreparer = NextItemPreparer(
        viewModelScope,
        libraryService,
        upNext,
        isTime = {
            // 睡眠定时选了“本集结束”就不会播下一集
            val player = exoPlayer
            player != null && !endsHere &&
                NextEpisodePreload.isTime(player.currentPosition, player.bufferedPosition, player.duration)
        },
        preloadVideo = ::preloadVideo,
    )

    /** 换到别的条目都从这里走，播放队列也在里面。 */
    private val switcher: ItemSwitcher = ItemSwitcher(
        request,
        viewModelScope,
        libraryService,
        upNext,
        object : ItemSwitcher.Host {
            override val filmParts get() = this@PlayerViewModel.filmParts

            override fun groupNext() = this@PlayerViewModel.groupNext()

            override fun groupPrevious() = this@PlayerViewModel.groupPrevious()

            override fun release(watched: Boolean) {
                // 先放掉这一集的播放器：低端盒子的硬件解码器很少，两个播放器同时占着可能起不来
                if (watched) reporting.onSkippedToEnd()
                releaseCurrent()
            }

            override fun load(request: PlaybackRequest) = this@PlayerViewModel.load(request)

            override fun showNotice(notice: PlayerNotice) = notices.show(notice)

            override suspend fun expireSession() = this@PlayerViewModel.expireSession()
        },
    )
    private val queue: PlayQueue get() = switcher.queue

    private val reporting: PlaybackReporting = playbackReporting.create(stage, viewModelScope, switcher, ::playbackPosition)

    private var trackMatch = TrackMatch(emptyMap(), emptyMap())
    private var initialTracksApplied = false
    private var wantedAudio: Int? = null
    private var wantedSubtitle: Int? = null

    /** 想要的第二条字幕，和 [wantedSubtitle] 一样等文件头读出来后再设上。 */
    private var wantedSecondary: Int? = null

    /** 第二条字幕放在哪，开始播放时从设置里读。 */
    private var secondaryPosition = PlaybackSettings().secondarySubtitlePosition

    /** 缺字体时的替代规则，每一集开始播放前读一次，创建播放器时交给 libass。 */
    private var substituteRules = SubstituteRules()

    /** 上一次播放出错的错误代码，重试时又没换成转码就还是显示它。 */
    private var lastErrorCode = PlaybackException.ERROR_CODE_UNSPECIFIED

    /**
     * 正在读条目、选播放方式。新的加载开始时取消旧的：两次加载都走到建播放器那一步时，
     * 先建的那个没人释放，会在后台一直播（比如在本季剧集里很快连选两集）。
     */
    private var loadJob: Job? = null

    /** 接下来要播的视频提前读好的那部分，开始播放时用掉。 */
    private var preloadedVideo: PreloadedVideo? = null

    private val choices = TrackChoices(playbackMemory, localSubtitles, applicationScope)

    private val remoteSubtitles = RemoteSubtitleFetcher(
        viewModelScope,
        playbackService,
        libraryService,
        playbackPrefetch,
        onChange = { search -> stage.update { it.copy(remoteSubtitles = search) } },
        onSessionExpired = { expireSession() },
        onDownloaded = { version, track -> subtitleFiles.useDownloaded(version, track) },
    )

    private val subtitleFiles: SubtitleFiles = SubtitleFiles(
        stage,
        applicationScope,
        localSubtitles,
        remoteSubtitles,
        choices,
        notices,
        object : SubtitleFiles.Host {
            override fun currentAudio() = this@PlayerViewModel.currentAudio()

            override fun currentSubtitle() = this@PlayerViewModel.currentSubtitle()

            override fun currentSecondary() = this@PlayerViewModel.currentSecondary()

            override fun selectNow(subtitle: Int?) {
                wantedSubtitle = subtitle
                applySubtitle(subtitle)
            }

            override fun closeSecondary() {
                wantedSecondary = null
                applySecondary(null)
            }

            override fun rematchTracks() {
                exoPlayer?.let { onTracks(it.currentTracks) }
            }

            override fun switchSource(audio: Int?, subtitle: Int, secondary: Int?, onSuccess: () -> Unit, onFailure: ((ServerError) -> Unit)?) =
                sourceSwitcher.switch(audio, { subtitle }, { secondary }, onSuccess, onFailure = onFailure ?: sourceSwitcher::showError)
        },
    )

    /** 播放中换画质、换解码方式、换要请服务器转的音轨，都从这里走。 */
    private val sourceSwitcher: SourceSwitcher = SourceSwitcher(
        stage,
        viewModelScope,
        applicationScope,
        playbackMemory,
        sources,
        plans,
        choices,
        notices,
        object : SourceSwitcher.Host {
            override val trackMatch get() = this@PlayerViewModel.trackMatch

            override fun currentAudio() = this@PlayerViewModel.currentAudio()

            override fun chosenAudio() = this@PlayerViewModel.chosenAudio()

            override fun currentSubtitle() = this@PlayerViewModel.currentSubtitle()

            override fun currentSecondary() = this@PlayerViewModel.currentSecondary()

            override fun applyAudio(index: Int?) = this@PlayerViewModel.applyAudio(index)

            override suspend fun replacePlayer(choice: SourceChoice.Ready, audioIndex: Int?, subtitle: () -> Int?, secondary: () -> Int?) =
                this@PlayerViewModel.replacePlayer(choice, audioIndex, subtitle, secondary)

            override suspend fun expireSession() = this@PlayerViewModel.expireSession()
        },
    )

    /** 上次提示过的自动画质；接着播下一集时画质没变就不再提示。 */
    private var noticedAutoQuality: StreamQuality? = null

    private var lineSeekJob: Job? = null

    private val extras = ItemExtras(stage, viewModelScope, playbackService, libraryService)

    /** 跳过片头、片尾。 */
    private val skipping = SegmentSkipping(
        stage,
        viewModelScope,
        object : SegmentSkipping.Host {
            override val positionMillis get() = exoPlayer?.currentPosition
            override val durationMillis get() = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET }
            override val following get() = group.following

            override fun seekTo(positionMillis: Long) = this@PlayerViewModel.seekTo(positionMillis)

            override fun skippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit) {
                // 睡眠定时选了“本集结束”：跳过片尾就是这一集看完了。组里的其他人照常接着看
                if (endsHere) {
                    reporting.onSkippedToEnd()
                    stopForSleep()
                    return
                }
                // 组里没有下一项时跳到片尾
                val moved = group.next() ?: return switcher.skippedToEnd(otherwise, onSwitched)
                if (!moved) otherwise()
            }

            override fun undoSkip(request: PlaybackRequest) = switcher.undoSkip(request)
        },
    )

    /** 解不了视频时换一种方式接着播。 */
    private val rescue = DecodeRescue(
        stage,
        viewModelScope,
        applicationScope,
        playbackSettings,
        notices,
        object : DecodeRescue.Host {
            override val isServerStream get() = stage.isServerStream
            override val softwareVideo get() = this@PlayerViewModel.softwareVideo
            override val switching get() = sourceSwitcher.isSwitching
            override val canTranscodeVideo get() = plans.canTranscodeVideo

            override fun currentAudio() = this@PlayerViewModel.currentAudio()

            override fun chosenAudio() = this@PlayerViewModel.chosenAudio()

            override suspend fun softwareDecoding(version: MediaVersion) = sources.softwareDecoding(version)

            override fun switchSource(audioIndex: Int?, onFailure: () -> Unit) = sourceSwitcher.switch(audioIndex) { onFailure() }

            override fun showError(errorCode: Int) = showPlaybackError(errorCode)

            override fun report(kind: PlaybackIssueKind, errorCode: Int?, extra: Map<String, String>) = reportIssue(kind, errorCode, extra)
        },
    )

    private val remoteCommands = RemoteCommands(
        stage,
        actions = this,
        notices,
        object : RemoteCommands.Host {
            override val seekSeconds get() = this@PlayerViewModel.seekSeconds.value
            override val positionMillis get() = exoPlayer?.currentPosition
            override val following get() = group.following

            override fun play(request: PlaybackRequest) = switcher.play(request)

            override fun addToQueue(itemIds: List<String>, next: Boolean) = this@PlayerViewModel.addToQueue(itemIds, next)

            override fun stop() = finishPlayback()
        },
    )

    private val listener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)

        override fun onPlaybackStateChanged(playbackState: Int) {
            stage.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            when (playbackState) {
                Player.STATE_READY -> group.onReady()
                Player.STATE_BUFFERING -> group.onBuffering()
                else -> Unit
            }
            when (playbackState) {
                Player.STATE_READY -> if (reporting.onReady()) {
                    notices.onStarted()
                    skipping.onStarted()
                }
                Player.STATE_ENDED -> onEnded()
                Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
            }
            showPlayPause()
        }

        // 音轨只能直通时播放器会把速度改回 1，界面按实际的速度显示
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            stage.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            pausedAtMillis = if (playWhenReady) null else SystemClock.elapsedRealtime()
            showPlayPause()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            stage.update { it.copy(isPlaying = isPlaying) }
            if (!isPlaying) reporting.onMoved()
            reporting.progress()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !frameSteps.active) reporting.progress()
            // 暂停时自己挑了位置，继续时就从那里开始
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                pausedAtMillis = null
                reporting.onMoved()
            }
        }

        override fun onPlayerError(error: PlaybackException) = onPlaybackError(error)
    }

    /** 什么时候暂停的（开机后的毫秒数）；没暂停，或者暂停后自己跳转过时为 null。 */
    private var pausedAtMillis: Long? = null

    /** 换播放方式之前是暂停的，换好以后也停着，不自己播起来。 */
    private var startPaused = false

    /** 续播时往回退几秒，每次开始播放时从设置里读。 */
    private var resumeRewindSeconds = 0

    /** 告诉系统正在播什么，第一次开始播放时才登记；系统发来的操作和播放页上的走同样的路。 */
    private var mediaSession: SystemMediaSession? = null

    private fun newMediaSession() = SystemMediaSession(
        context,
        object : SystemMediaCommands {
            override fun play() = attended { this@PlayerViewModel.play() }

            override fun pause() = attended { this@PlayerViewModel.pause() }

            override fun seekTo(positionMillis: Long) = attended { this@PlayerViewModel.seekTo(positionMillis) }

            override fun nextEpisode() = attended { playNextEpisode() }

            override fun previousEpisode() = attended { playPreviousEpisode() }

            override fun stop() = attended { finishPlayback() }
        },
    )

    /**
     * 耳机上的键、语音也说明还有人在看：睡眠定时正在提示的话取消掉，再照常执行。童锁开着时不执行：
     * 遥控器上的媒体键、语音键也可能从这里来。手机遥控走 [remoteCommands]，拿着手机的是大人，照常能用。
     */
    private inline fun attended(action: () -> Unit) {
        if (childLock.active.value) {
            childLock.hint()
            return
        }
        dismissSleepPrompt()
        action()
    }

    /** 一起看：在组里、播的是组的那一项时跟着组播放。 */
    private val group = GroupFollower(
        syncPlay = syncPlay,
        scope = viewModelScope,
        player = { exoPlayer },
        load = ::loadFromGroup,
        finish = ::finishPlayback,
        isScreenBlank = { display.holding },
    )

    private val soundLossPause = SoundLossPause(viewModelScope, ::playingPhase, ::pause, { if (group.following) group.leave() }, notices)

    /** 跟着一起看的组、组在等有人缓冲好时为 true。 */
    val groupWaiting: StateFlow<Boolean> = group.waiting

    /** 第一次播放时先暂停、显示按键说明，返回 true。一起看、开着童锁时不停下来，留到下次播放。 */
    override fun openKeyHelp(): Boolean {
        if (keyHelp.seen || group.following || childLock.active.value) return false
        pause()
        return true
    }

    /** 看过按键说明了，接着播放。 */
    override fun closeKeyHelp() {
        keyHelp.seen = true
        play()
    }

    /** 播放中断网、正在重新连接。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val reconnecting: StateFlow<Boolean> = stage.playback
        .flatMapLatest { it?.reconnecting ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    init {
        viewModelScope.launch {
            playbackSettings.settings.map { it.toAdjustments() }.distinctUntilChanged().collect(live::adjust)
        }
        viewModelScope.launch { playerFactory.soundOutput.collect { output -> stage.update { it.copy(soundOutput = output) } } }
        viewModelScope.launch {
            // 出错了要能按“重试”“返回”，播放结束了锁也跟着没了
            stage.ui.collect { state ->
                val stopped = state is PlayerUiState.Failed || state == PlayerUiState.Finished || (state as? PlayerUiState.Ready)?.error != null
                if (stopped) childLock.unlock()
            }
        }
        viewModelScope.launch {
            // 出错时不提示：错误页自己会说
            childLock.active.drop(1).collect { locked ->
                if (!locked && stage.ready?.error == null) notices.show(PlayerNotice.CHILD_LOCK_OFF)
            }
        }
        // 播放结束到页面关掉之间还有一小会儿，这时手机、一起看的组发来的不再接：由应用另开一页来播，
        // 交给马上就没了的这一页，就等于丢了
        val commands = listOf(group.attach(), viewModelScope.launch { remoteControl.playerCommands().collect(remoteCommands::on) })
        viewModelScope.launch {
            stage.ui.first { it == PlayerUiState.Finished }
            commands.forEach { it.cancel() }
        }
        load(request)
        viewModelScope.launch { subtitleUploads.uploads.collect(subtitleFiles::onUploaded) }
        // 手机投来了别的视频：停下让位，照常报告进度。播放器马上放掉，低端盒子的硬件解码器不够两个一起用
        viewModelScope.launch {
            castReceiver.arrivals.collect {
                finishPlayback()
                releaseCurrent()
            }
        }
    }

    // ---- 播放、暂停、跳转：跟着一起看的组时交给组 ----

    override fun play() {
        if (group.play()) return
        val player = exoPlayer ?: return
        closeFrameStep()
        if (display.holding) {
            startPaused = false
            showPlayPause()
            return
        }
        pausedAtMillis?.takeIf { !player.playWhenReady }?.let { pausedAt ->
            ResumeRewind.afterPause(player.currentPosition, SystemClock.elapsedRealtime() - pausedAt, resumeRewindSeconds)
                ?.let(player::seekTo)
        }
        player.play()
    }

    override fun pause() {
        if (group.pause()) return
        if (display.holding) {
            // 正在切换屏幕的显示模式，还没开始播放：记下来，换好以后也停着
            startPaused = true
            showPlayPause()
            return
        }
        exoPlayer?.pause()
    }

    fun onSoundLost(loss: SoundLoss) = soundLossPause.onLost(loss)

    override fun openFrameStep(): Boolean {
        if (exoPlayer == null) return false
        if (group.following) {
            notices.show(PlayerNotice.FRAME_STEP_IN_GROUP)
            return false
        }
        pause()
        frameSteps.open()
        return true
    }

    override fun stepFrame(forward: Boolean, held: Boolean) {
        if (!group.following) frameSteps.step(forward, held)
    }

    override fun closeFrameStep() {
        if (frameSteps.close()) reporting.progress()
    }

    override fun takeScreenshot(source: FrameSource) = screenshots.take(source)

    override fun openScreenshotPage() = screenshots.openPage()

    override fun closeScreenshotPage() = screenshots.closePage()

    override fun lockForChild() {
        if (stage.ready?.error != null) return
        childLock.lock()
        // 暂停着锁上的话，解锁之前谁也播不了。一起看时不带着整个组播放
        if (!group.following && !wantsToPlay()) play()
    }

    /** 缓冲、断网重连时画面虽然停着，按一下也是暂停：不然缓冲好了会自己播起来。 */
    override fun togglePlay() {
        if (exoPlayer == null) return
        if (wantsToPlay()) pause() else play()
    }

    /** 现在是播放（包括正在缓冲，好了就会播）还是暂停。 */
    private fun wantsToPlay(): Boolean {
        val player = exoPlayer ?: return false
        if (display.holding && !group.following) return !startPaused
        return player.playWhenReady && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
    }

    private fun playingPhase(): PlayingPhase =
        playingPhase(exoPlayer, wantsToPlay() || group.waiting.value, failed = stage.ready?.error != null)

    private fun showPlayPause() {
        val wants = wantsToPlay()
        stage.update { it.copy(wantsToPlay = wants) }
    }

    override fun seekTo(positionMillis: Long) {
        switcher.onSeek()
        val target = positionMillis.coerceAtLeast(0)
        if (!group.seekTo(target)) exoPlayer?.seekTo(target)
    }

    /** 离开了播放页，或者要停下：结束播放，播放器放掉时照常报告进度。 */
    fun finishPlayback() {
        // 正在换集、换播放方式的也停下，不然加载好了又会播起来
        switcher.cancel()
        loadJob?.cancel()
        sourceSwitcher.cancel()
        rescue.cancel()
        nextItemPreparer.cancel()
        stage.ui.value = PlayerUiState.Finished
    }

    /** 手机加了要放的：队列变了，跟着改界面、重新准备下一个。 */
    private fun addToQueue(itemIds: List<String>, next: Boolean) {
        switcher.add(itemIds, next)
        // 正在加载时，加载好了自然按新的队列来
        val ready = stage.ready ?: return
        val session = playing?.session ?: return
        stage.update { it.copy(queuedPrevious = queue.hasPrevious, queuedNext = queue.hasNext) }
        mediaSession?.show(ready.item, seekSeconds.value, queue)
        nextItemPreparer.watch(session)
        reporting.progress()
    }

    override fun retry() {
        val old = stage.playback.value
        val source = source
        val playing = playing
        if (old == null || source == null || playing == null) {
            load(target)
            return
        }
        // 设备解不了、服务器当时又请求不到的，重试时再请求一次，不然只会重复同样的错误。
        // 直接播放本来能放、只是断了网或读取出错的，照原样接着播
        val interrupted = playbackErrorKind(lastErrorCode).let { it == PlaybackErrorKind.NETWORK || it == PlaybackErrorKind.READ }
        if (!stage.isServerStream && !interrupted && (playing.decodeFailure != null || playing.transcodeError != null)) {
            playing.forgetTranscodeError()
            stage.update { it.copy(error = null, isBuffering = true) }
            sourceSwitcher.switch(currentAudio()) { showPlaybackError(lastErrorCode) }
            return
        }
        // 不在原来的播放器上重新准备：那样会把整个文件头重读一遍，libass 里的字幕轨道和片源字体
        // 会再加载一份，旧的不释放。换一个新的播放器，从出错的位置接着播
        val position = old.positionMillis
        if (initialTracksApplied) {
            stage.ready?.let {
                wantedAudio = it.selectedAudio
                wantedSubtitle = it.selectedSubtitle
                wantedSecondary = it.selectedSecondarySubtitle
            }
        }
        // 已经下载好的片源字体交给新的播放器，不用再下载一遍
        val carriedFonts = old.loadedFonts()
        if (old.player.isPlaying) reporting.onMoved()
        dispose(old)
        stage.update { it.copy(error = null, isBuffering = true) }
        startPlayer(playing, source, position, carriedFonts)
    }

    override fun selectAudio(index: Int) = sourceSwitcher.selectAudio(index)

    override fun selectQuality(quality: StreamQuality) = sourceSwitcher.selectQuality(quality)

    override fun selectVideoDecoding(decoding: VideoDecoding) = sourceSwitcher.selectDecoding(decoding)

    /** [index] 为 null 时关闭字幕。关掉字幕、或者换成了第二条那条时，第二条也关掉。 */
    override fun selectSubtitle(index: Int?) {
        playing?.let { choices.subtitle(it, index) }
        applySubtitle(index)
        val secondary = stage.ready?.selectedSecondarySubtitle
        if (secondary != null && (index == null || index == secondary)) selectSecondarySubtitle(null)
    }

    /** 同时显示的第二条字幕，[index] 为 null 时只显示一条。按剧记下。 */
    override fun selectSecondarySubtitle(index: Int?) {
        playing?.let { choices.secondarySubtitle(it, index) }
        applySecondary(index)
    }

    /**
     * 设睡眠定时：几分钟后停止播放、退出播放页，或者这一集播完后停止。到时间前先提示，按任意键（[dismissSleepPrompt]）取消。
     * 用的是实际经过的时间，暂停时也在走。
     */
    override fun setSleepTimer(option: SleepTimerOption) = sleep.set(option)

    /** 睡眠定时快到时用户按了键：还有人在看，取消定时。 */
    override fun dismissSleepPrompt() = sleep.dismissPrompt()

    /** 睡眠定时到了：退出播放页，播放器放掉时照常报告进度。也离开一起看的组，不然组换下一集时又会打开播放页。 */
    private fun stopForSleep() {
        sleep.set(SleepTimerOption.OFF)
        group.leave()
        finishPlayback()
    }

    override fun setNightMode(enabled: Boolean) = live.setNightMode(enabled)

    /** 改播放速度，1 是正常速度。跟着一起看的组时不能改，提示一下。 */
    override fun setPlaybackSpeed(speed: Float) {
        if (group.following) {
            notices.show(PlayerNotice.SPEED_LOCKED_IN_GROUP)
            return
        }
        live.setPlaybackSpeed(speed)
    }

    override fun updateSubtitleDelay(transform: (Long) -> Long) = live.updateSubtitleDelay(transform)

    override fun alignSubtitles() {
        exoPlayer?.let { live.alignSubtitles(it.currentPosition) }
    }

    override fun updateAudioDelay(transform: (Long) -> Long) = live.updateAudioDelay(transform)

    /** 让服务器按 [language]（三个字母的代码）在字幕网站上搜这一集的字幕。正在下载时不打断。 */
    override fun searchRemoteSubtitles(language: String) {
        if (stage.ready?.remoteSubtitlesAllowed != true) return
        playing?.let { remoteSubtitles.search(it, language) }
    }

    /** 让服务器下载 [subtitle] 存成外挂字幕，等它出现在条目里，再从当前位置换上它，并按剧记下。 */
    override fun downloadRemoteSubtitle(subtitle: RemoteSubtitle) {
        playing?.let { remoteSubtitles.download(it, subtitle) }
    }

    /** “从手机添加字幕”面板打开时开着网页，收起或离开播放页时关掉。 */
    override fun openSubtitlePage() = subtitlePage.start()

    override fun closeSubtitlePage() = subtitlePage.stop()

    override fun deleteLocalSubtitle(subtitle: LocalSubtitle) = subtitleFiles.delete(subtitle)

    /** 把诊断报告（纯文本）传到服务器的日志里。正在上传时再按不重复上传。 */
    override fun uploadDiagnostics(report: String) {
        val session = playing?.session ?: return
        val ready = stage.ready ?: return
        if (ready.diagnosticsUpload == DiagnosticsUpload.Uploading) return
        stage.update { it.copy(diagnosticsUpload = DiagnosticsUpload.Uploading) }
        viewModelScope.launch {
            val upload = when (val result = playbackService.uploadDiagnostics(session, report)) {
                is ServerResult.Success -> DiagnosticsUpload.Done(result.value)
                is ServerResult.Failure -> DiagnosticsUpload.Failed(result.error)
            }
            stage.update { it.copy(diagnosticsUpload = upload) }
        }
    }

    /** 跟着一起看的组时让组换到下一项（没有时提示），返回 true；不跟着组时返回 false。 */
    private fun groupNext(): Boolean {
        val moved = group.next() ?: return false
        if (!moved) notices.show(PlayerNotice.NO_NEXT)
        return true
    }

    private fun groupPrevious(): Boolean {
        val moved = group.previous() ?: return false
        if (!moved) notices.show(PlayerNotice.NO_PREVIOUS)
        return true
    }

    override fun playNextEpisode() = switcher.next()

    override fun playPreviousEpisode() = switcher.previous()

    /** 一起看的组换成了 [target]。别人的下一集指令可能比这边播完早到，睡眠定时选了“本集结束”时不跟过去。 */
    private fun loadFromGroup(target: PlaybackRequest) {
        val player = exoPlayer
        if (sleep.endsWithEpisode && player != null && target.itemId != playing?.id &&
            SleepTimers.isEpisodeOver(player.currentPosition, player.duration)
        ) {
            stopForSleep()
        } else {
            switcher.play(target)
        }
    }

    private fun load(target: PlaybackRequest) {
        this.target = target
        reporting.recorded = target.recorded
        switcher.onLoading()
        // 一起看时大家都按正常速度播
        if (group.beginLoad(target.itemId)) live.resetSpeed()
        // 换播放方式的都停下，包括还在判断的：[playing] 加载好之前还是上一集，不停的话上一集又会播起来
        loadJob?.cancel()
        sourceSwitcher.cancel()
        rescue.cancel()
        remoteSubtitles.clear()
        nextItemPreparer.cancel()
        skipping.onLoading()
        stage.ui.value = PlayerUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first()
            if (session == null) {
                stage.ui.value = PlayerUiState.Finished
                return@launch
            }
            plans.useAccount(session)
            // 和取条目详情同时量网速，不耽误开始播放；详情页一般已经量好了
            val measuring = async { plans.measureBandwidth(session) }
            // 上一集快播完时读好的，或者刚从详情页过来时详情页读到的，直接用，不再读一次
            val prepared = nextItemPreparer.take(session, target.itemId)
            preloadedVideo = prepared?.video
            val recent = prepared?.detail ?: playbackPrefetch.recentDetail(session, target.itemId)
            when (val result = recent?.let { ServerResult.Success(it) } ?: libraryService.itemDetail(session, target.itemId)) {
                is ServerResult.Success -> {
                    val request = if (target.resume) {
                        target.copy(startPositionMillis = result.value.item.resumePositionMillis ?: 0, resume = false)
                    } else {
                        target
                    }
                    val resumed = findParts(session, result.value, request)
                    if (resumed != request) {
                        measuring.cancel()
                        // 这次的加载到此为止，换成加载那一段
                        load(resumed)
                        return@launch
                    }
                    start(session, filmParts?.present(result.value) ?: result.value, request, measuring.await())
                }
                is ServerResult.Failure -> {
                    measuring.cancel()
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        expireSession(session)
                    } else {
                        onLoadFailed(PlayerError.Load(result.error))
                    }
                }
            }
        }
    }

    /**
     * 这一个加载不了。是播放队列里的就跳过它，开始放后面的时提示；网络断了、服务器正在重启时后面的也加载不了，
     * 停在错误页上，重试时还是这一个。
     */
    private fun onLoadFailed(error: PlayerError) {
        val canSkip = !group.following && !(error is PlayerError.Load && error.error.isTemporary)
        if (canSkip && switcher.skipUnplayable()) return
        switcher.onFailed()
        stage.ui.value = PlayerUiState.Failed(error)
    }

    /**
     * 要播的 [detail] 是分段影片时读好它的每一段。返回实际该播的：接着上次看时，上次可能看到了后面的某一段。
     * 读不到时只放第一段。一起看时照组的播放列表放，不管分段。
     */
    private suspend fun findParts(session: Session, detail: ItemDetail, target: PlaybackRequest): PlaybackRequest {
        if (group.following) {
            filmParts = null
            return target
        }
        if (filmParts?.contains(detail.item.id) == true) return target
        filmParts = null
        if (detail.partCount <= 1) return target
        val others = (libraryService.additionalParts(session, detail.item.id) as? ServerResult.Success)?.value.orEmpty()
        if (others.isEmpty()) return target
        val parts = FilmParts(detail, others)
        filmParts = parts
        return parts.resume(target)
    }

    /** 下一项 [detail] 能直接播放时，提前读它的视频开头。 */
    private suspend fun preloadVideo(session: Session, detail: ItemDetail): PreloadedVideo? {
        val version = versionChooser.choose(session, detail, plans.quality, plans.qualityPicked) ?: return null
        if (!sources.playsDirectly(plans.ahead(session, detail, version))) return null
        val source = playbackService.directPlaySource(session, detail.item.id, version)
        return playerFactory.preload(source.url, session.server.baseUrl, source.headers, version.bitrate)
    }

    private suspend fun start(
        session: Session,
        detail: ItemDetail,
        target: PlaybackRequest,
        bandwidth: Bandwidth?,
    ) {
        val fileVersion = (detail.versions.firstOrNull { it.id == target.mediaSourceId } ?: versionChooser.choose(session, detail, plans.quality, plans.qualityPicked))
            // 详情页带过来的已经加上了传来的字幕，先去掉：下面按服务器的字幕选
            ?.withLocalSubtitles(emptyList())
        if (fileVersion == null) {
            onLoadFailed(PlayerError.NoMedia)
            return
        }
        val subtitleItem = SubtitleItem(session.server.id, detail.item.id)
        val uploaded = localSubtitles.load(subtitleItem)
        subtitleUploads.target = SubtitleUploadServer.Target(subtitleItem, uploadTitle(detail.item))
        val version = fileVersion.withLocalSubtitles(uploaded.files)
        substituteRules = fontRules.rules.first()
        // 刚选的轨道要等存好
        choices.awaitSaved()
        val group = detail.item.trackPreferenceGroup
        val remembered = playbackMemory.trackPreference(session, group)
        val settings = playbackSettings.settings.first()
        val tracks = StartingTracks.choose(target, version, uploaded.selected?.trackIndex, remembered, settings.languages)
        // 同一部剧里换集时，按剧记的这几项照上一集的，不用重新读：刚选的可能还没存完
        val previous = playing?.takeIf { it.group == group }
        val playing = PlayingItem(
            session = session,
            item = detail.item,
            version = version,
            localSubtitles = uploaded,
            automaticSubtitle = tracks.fileSubtitle,
            pictureSize = previous?.pictureSize ?: playbackMemory.pictureSize(session, group),
            videoDecoding = previous?.videoDecoding ?: playbackMemory.videoDecoding(session, group),
            stereoSide = previous?.stereoSide ?: playbackMemory.stereoSide(session, group),
            volumeBoostDb = previous?.volumeBoostDb ?: playbackMemory.volumeBoostDb(session, group),
            subtitleTiming = SubtitleTiming(
                delayMillis = playbackMemory.subtitleDelayMillis(session, detail.item.id, version.id),
                driftPpm = previous?.subtitleTiming?.driftPpm ?: playbackMemory.subtitleDriftPpm(session, group),
            ),
        )
        this.playing = playing
        wantedAudio = tracks.audio
        wantedSubtitle = tracks.subtitle
        wantedSecondary = tracks.secondary
        if (tracks.audioPicked) tracks.audio?.let { choices.audio(playing, it) }
        if (tracks.subtitlePicked) choices.subtitle(playing, tracks.subtitle)

        if (plans.quality == null) plans.quality = settings.defaultQuality
        live.adjust(settings.toAdjustments())
        playing.autoQuality = AutoQuality.choose(version, bandwidth, plans.canTranscodeVideo)
        secondaryPosition = settings.secondarySubtitlePosition
        tuning = settings.toTuning()
        val plan = plans.of(playing, wantedAudio)
        val choice = when (val result = sources.choose(session, playing.id, plan)) {
            is SourceChoice.Ready -> result
            is SourceChoice.Failed -> when (result.error) {
                ServerError.SESSION_EXPIRED -> {
                    expireSession()
                    return
                }
                // 服务器不肯转码时还是试试直接播放，设备的解码器可能比判断的强；真解不了时出错再提示
                else -> {
                    if (result.error == ServerError.TRANSCODE_NOT_ALLOWED && result.fromServer) plans.transcodeDenied(session)
                    playing.transcodeFailed(result)
                    playing.autoQuality = null
                    sources.directAnyway(session, playing.id, plan)
                }
            }
        }
        useSource(choice)
        val chapters = detail.chapters
        val runTime = detail.item.runTimeMillis
        extras.loadThumbnails(session, playing.id, version)
        val displayTarget = DisplaySwitching.targetFor(version, settings, plans.currentQuality)
        val switchDisplay = display.prepare(displayTarget)
        (mediaSession ?: newMediaSession().also { mediaSession = it }).show(detail.item, settings.seekSeconds, queue)
        val startPosition = if (target.exactPosition) {
            target.startPositionMillis
        } else {
            ResumeRewind.startPosition(target.startPositionMillis, settings.resumeRewindSeconds)
        }
        resumeRewindSeconds = settings.resumeRewindSeconds
        val softwareDecoding = sources.softwareDecoding(version)
        startPlayer(playing, choice.source, startPosition)
        val ready = PlayerUiState.Ready(
            item = detail.item,
            recorded = target.recorded,
            overview = detail.overview?.trim()?.ifEmpty { null },
            wantsToPlay = wantsToPlay(),
            audioOptions = audioOptions(version, trackMatch, stage.isServerStream, plans.canSwitchViaServer),
            subtitleOptions = subtitleOptions(version, trackMatch),
            serverStream = choice.serverStream,
            contentFrameRate = displayTarget?.frameRate,
            version = version,
            chapters = chapters,
            localSubtitles = uploaded.files,
            // 先按章节名推断，服务器的片段到了再换
            skipSegments = SkipSegments.resolve(emptyList(), chapters, runTime),
            skipPreferences = settings.skipPreferences,
            pauseInfo = settings.pauseInfo,
            playingClock = settings.playingClock,
            subtitlesInBlackBar = settings.subtitlesInBlackBar,
            pictureBrightnessPercent = settings.pictureBrightnessPercent,
            trickplay = extras.trickplay,
            queuedPrevious = queue.hasPrevious,
            queuedNext = queue.hasNext,
            subtitleTiming = playing.subtitleTiming,
            playbackSpeed = live.playbackSpeed,
            pictureSize = playing.pictureSize,
            videoDecoding = playing.videoDecoding,
            softwareDecoding = softwareDecoding,
            stereoSide = playing.stereoSide,
            volumeBoostDb = playing.volumeBoostDb,
            soundOutput = playerFactory.soundOutput.value,
            sleepTimer = sleep.timer,
            textSubtitleStyle = settings.textSubtitleStyle,
            quality = plans.currentQuality,
            qualityOptions = plans.qualityOptions(version),
            transcodeAllowed = !playing.serverRefused,
            bandwidth = bandwidth?.total,
            autoQuality = playing.autoQuality != null,
            frameRateSwitch = when {
                displayTarget != null -> FrameRateSwitch.Pending
                settings.autoFrameRate -> FrameRateSwitch.UnknownFrameRate
                else -> FrameRateSwitch.Disabled
            },
            remoteSubtitlesAllowed = session.permissions?.remoteSubtitles == true,
        )
        stage.show(ready.withAdjustments(live.adjustments))
        if (switchDisplay) display.begin(displayTarget)
        val lowered = playing.autoQuality
        notices.whenStarted = when {
            queue.hasSkipped -> PlayerNotice.QUEUE_ITEM_SKIPPED
            lowered != null && lowered != noticedAutoQuality -> PlayerNotice.BANDWIDTH_LOWERED
            else -> null
        }
        noticedAutoQuality = lowered
        extras.load(session, detail)
        switcher.onStarted(session, detail.item)
        nextItemPreparer.watch(session)
        reporting.keepReporting()
    }

    /** 屏幕换好了（或者不用换、换不了），可以开始播放。 */
    private fun onDisplaySettled(result: FrameRateSwitch?) {
        showPlayPause()
        if (exoPlayer?.playbackState == Player.STATE_READY) group.onReady()
        if (result != null) stage.update { it.copy(frameRateSwitch = result) }
        // 跟着一起看的组时等组让大家一起开始
        if (!group.following && !startPaused) exoPlayer?.playWhenReady = true
    }

    /** 换成 [choice]。旧的播放器要先放掉，这次播放的标识跟着换：转码时用服务器给的，服务器靠它找到转码任务。 */
    private fun useSource(choice: SourceChoice.Ready) {
        source = choice.source
        convertHdr = choice.convertHdr
        softwareVideo = choice.softwareVideo
        reporting.useSession(choice.source.playSessionId)
    }

    /** 现在显示的字幕；播放器还没读出文件里的轨道时是想要的那条。 */
    private fun currentSubtitle(): Int? =
        if (initialTracksApplied) stage.ready?.selectedSubtitle else wantedSubtitle

    /** 现在播的音轨，同上。 */
    private fun currentAudio(): Int? =
        if (initialTracksApplied) stage.ready?.selectedAudio else wantedAudio

    private fun currentSecondary(): Int? =
        if (initialTracksApplied) stage.ready?.selectedSecondarySubtitle else wantedSecondary

    private fun chosenAudio(): Int? = stage.ready?.selectedAudio ?: wantedAudio

    /** 见 [SourceSwitcher.Host.replacePlayer]。 */
    private suspend fun replacePlayer(choice: SourceChoice.Ready, audioIndex: Int?, subtitle: () -> Int?, secondary: () -> Int?) {
        val playing = playing ?: return
        // 换了画质，视频大小可能跟着变
        val displayTarget = DisplaySwitching.targetFor(playing.version, playbackSettings.settings.first(), plans.currentQuality)
        val paused = !group.following && if (display.holding) startPaused else exoPlayer?.playWhenReady == false
        val position = stage.playback.value?.positionMillis ?: target.startPositionMillis
        // 同一个片子，字体不变：交给新的播放器，不用再下载（重新下载时字体多就要等一两分钟才有字幕）
        val carriedFonts = stage.playback.value?.loadedFonts().orEmpty()
        val newSubtitle = subtitle()
        val newSecondary = secondary()
        releaseCurrent()
        val switchDisplay = display.prepareChange(displayTarget)
        wantedAudio = audioIndex
        wantedSubtitle = newSubtitle
        wantedSecondary = newSecondary
        useSource(choice)
        startPlayer(playing, choice.source, position, carriedFonts, paused)
        if (switchDisplay) display.begin(displayTarget)
    }

    override fun skip(segment: MediaSegment) = skipping.skip(segment)

    /**
     * 跳到上一句或下一句（[next]）字幕。上一句没读到时（刚从中间开始播）后退几秒，一样能重听；
     * 没有下一句时提示。
     */
    override fun seekToSubtitleLine(next: Boolean) {
        val playback = stage.playback.value ?: return
        lineSeekJob?.cancel()
        lineSeekJob = viewModelScope.launch {
            val target = playback.subtitleLinePosition(next)
            if (stage.playback.value !== playback) return@launch
            when {
                target != null -> seekTo(target)
                next -> notices.show(PlayerNotice.NO_SUBTITLE_LINE)
                else -> seekTo((playback.player.currentPosition - REPLAY_FALLBACK_MS).coerceAtLeast(0))
            }
        }
    }

    override fun autoSkip(segment: MediaSegment): Boolean = skipping.autoSkip(segment)

    override fun undoAutoSkip() = skipping.undo()

    override suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap? = extras.thumbnail(thumbnailIndex)

    /**
     * 控制栏下方“本季剧集”里选了一集：跟着一起看的组时让整个组换过去，否则自己换过去，
     * 从那一集上次看到的地方开始。选的是正在播的这一集时不动。有播放队列时，放完选的这一集队列接着放。
     */
    override fun playSeasonEpisode(episode: MediaItem) {
        val current = stage.ready?.item ?: return
        if (episode.id == current.id) return
        val request = PlaybackRequest(itemId = episode.id, startPositionMillis = episode.resumePositionMillis ?: 0)
        if (!group.playItem(request)) switcher.play(episode)
    }

    /** 播完了：设置里开着自动播放、也有下一集（或者合集里的下一部）时马上接着播，否则退出。 */
    private fun onEnded() {
        if (stage.ready == null) {
            stage.ui.value = PlayerUiState.Finished
            return
        }
        // 睡眠定时选了“本集结束”：不播下一集，组里的其他人照常接着看
        if (endsHere) {
            stopForSleep()
            return
        }
        // 跟着一起看的组：组的播放列表还有下一项就让组换过去（每个人都会发，服务器只换一次），没有就退出
        group.next()?.let { moved ->
            if (!moved) stage.ui.value = PlayerUiState.Finished
            return
        }
        switcher.ended { stage.ui.value = PlayerUiState.Finished }
    }

    /** 新建播放器并开始加载。轨道要等文件头读出来后在 [onTracks] 里按 [wantedAudio] 和 [wantedSubtitle] 选。 */
    private fun startPlayer(
        playing: PlayingItem,
        source: PlaybackSource,
        positionMillis: Long,
        carriedFonts: List<LoadedFont> = emptyList(),
        paused: Boolean = false,
    ) {
        startPaused = soundLossPause.startsPaused() || paused
        if (!paused) pausedAtMillis = null
        trackMatch = TrackMatch(emptyMap(), emptyMap())
        initialTracksApplied = false
        // ASS 字幕缺字体时的字形在这里定，播放中换字幕不变
        val subtitleVariant = playing.version.subtitleTracks.firstOrNull { it.index == wantedSubtitle }?.cjkVariant()
        val playback = playerFactory.create(
            tuning = tuning,
            serverUrl = playing.session.server.baseUrl,
            httpHeaders = source.headers,
            subtitleVariant = subtitleVariant,
            fonts = source.fonts,
            carriedFonts = carriedFonts,
            serverId = playing.session.server.id,
            substituteRules = substituteRules,
            convertHdr = convertHdr,
            softwareVideo = softwareVideo,
            preloaded = preloadedVideo,
            loading = playing.loading(source.method, toStorage = tuning.bufferToStorage),
        )
        preloadedVideo = null
        live.applyTo(playback, playing)
        playback.secondarySubtitlePosition = secondaryPosition
        playback.onSoftwareDecodeTooSlow = rescue::onSoftwareTooSlow
        playback.onConnectionsRefused = {
            playing.parallelLoading = false
            applicationScope.launch { parallelLoading.set(playing.session.server, enabled = false) }
            notices.show(PlayerNotice.CONNECTIONS_REFUSED, NoticeBoard.LONG_NOTICE_MS)
        }
        val player = playback.player
        player.addListener(listener)
        player.setMediaItem(source.toMedia3Item(playing.id, playing.localSubtitles.files), positionMillis)
        player.prepare()
        group.onPlayerCreated()
        // 跟着一起看的组时先不播放，缓冲好了等组让大家一起开始
        player.playWhenReady = !display.holding && !group.following && !startPaused
        stage.playback.value = playback
        showPlayPause()
        mediaSession?.player = player
    }

    private fun onTracks(tracks: Tracks) {
        val version = playing?.version ?: return
        // 还没读出文件里的轨道
        if (tracks.groups.isEmpty()) return
        // 设备说解不了文件里的视频：判断时没发现，换成转码；转不了时报错，不能只放声音、没有画面
        if (tracks.hasOnlyUnsupportedVideo()) {
            rescue.onFailure(DecodeFailure(video = true, audio = false), PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
            return
        }
        val layout = if (stage.isServerStream) TrackLayout.ServerStream(source?.audioIndex) else TrackLayout.OriginalFile
        // 第二条字幕也被播放器标成选中，认第一条时去掉它
        val primaryTracks = stage.playback.value?.primaryTracks(tracks) ?: tracks
        trackMatch = TrackMatcher.match(version, primaryTracks.toPlayerTracks(), layout)
        if (!initialTracksApplied) {
            initialTracksApplied = true
            applyAudio(wantedAudio)
            applySubtitle(wantedSubtitle)
            applySecondary(wantedSecondary)
        }
        val before = stage.ready
        stage.update {
            it.copy(
                audioOptions = audioOptions(version, trackMatch, stage.isServerStream, plans.canSwitchViaServer),
                subtitleOptions = subtitleOptions(version, trackMatch),
                selectedAudio = selectedAudio(trackMatch),
                selectedSubtitle = selectedSubtitle(trackMatch),
            )
        }
        val after = stage.ready
        val subtitleChanged = before?.selectedSubtitle != after?.selectedSubtitle
        if (subtitleChanged) live.forgetAlignment()
        if (subtitleChanged || before?.selectedAudio != after?.selectedAudio) reporting.progress()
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

    /** 第二条字幕不能显示时就不显示。 */
    private fun applySecondary(index: Int?) {
        val playback = stage.playback.value ?: return
        val track = index?.let { trackMatch.subtitles[it] }?.takeIf { it.supported }
        playback.selectSecondarySubtitle(track)
        stage.update { it.copy(selectedSecondarySubtitle = if (track != null) index else null) }
    }

    private fun onPlaybackError(error: PlaybackException) {
        if (error.isUnauthorized()) {
            onUnauthorized(error.errorCode)
            return
        }
        val failure = error.decodeFailure()
        if (failure != null) rescue.onFailure(failure, error.errorCode) else showPlaybackError(error.errorCode)
    }

    private fun showPlaybackError(errorCode: Int) {
        lastErrorCode = errorCode
        // 解不了视频时声音可能还在播
        exoPlayer?.takeIf { it.playbackState != Player.STATE_IDLE }?.stop()
        // 网络和读取出错多半是网络或服务器的问题，不报告
        val kind = playbackErrorKind(errorCode)
        if (kind != PlaybackErrorKind.NETWORK && kind != PlaybackErrorKind.READ) {
            reportIssue(PlaybackIssueKind.PLAYBACK_ERROR, errorCode)
        }
        stage.update {
            it.copy(
                isBuffering = false,
                error = PlayerError.Playback(
                    kind = playbackErrorKind(errorCode),
                    codeName = PlaybackException.getErrorCodeName(errorCode),
                    transcodeError = playing?.transcodeError,
                ),
            )
        }
    }

    /**
     * 视频地址返回 401：令牌可能失效了，也可能只是这个地址不让看，或者服务器前面的代理不放行。
     * 再问一次服务器，确实失效才退出账号，否则当作普通的播放错误。
     */
    private fun onUnauthorized(errorCode: Int) {
        val session = playing?.session
        val playback = stage.playback.value
        viewModelScope.launch {
            val account = session?.let { playbackService.account(it) }
            when {
                (account as? ServerResult.Failure)?.error == ServerError.SESSION_EXPIRED -> expireSession(session)
                // 问的这会儿已经换了集或者重试了，出错的那个播放器不在了
                stage.playback.value === playback -> showPlaybackError(errorCode)
            }
        }
    }

    /** 登录失效：删掉会话后退出播放，主页面会回到登录。 */
    private suspend fun expireSession(session: Session? = playing?.session) {
        session?.let { sessionRepository.expire(it.key) }
        stage.ui.value = PlayerUiState.Finished
    }

    private fun playbackPosition(): PlaybackPosition? = stage.playback.value?.let { playback ->
        val player = playback.player
        PlaybackPosition(
            millis = playback.positionMillis,
            durationMillis = player.duration.takeIf { it != C.TIME_UNSET },
            isPlaying = player.isPlaying,
            ended = player.playbackState == Player.STATE_ENDED,
        )
    }

    /** 用户开了错误报告时报告一次播放问题，带上格式和解码情况。在主线程上调用，要在放掉播放器之前。 */
    private fun reportIssue(kind: PlaybackIssueKind, errorCode: Int? = null, extra: Map<String, String> = emptyMap()) {
        if (telemetry.consent.value != TelemetryConsent.ENABLED) return
        val snapshot = stage.playback.value?.diagnostics?.snapshot()
        telemetry.reportPlaybackIssue(
            PlaybackIssue(
                kind = kind,
                method = source.issueMethod(),
                errorCode = errorCode?.let(PlaybackException::getErrorCodeName),
                details = playbackIssueDetails(snapshot, playing?.version) + extra,
            ),
        )
    }

    override fun onCleared() {
        group.onClosed()
        subtitlePage.stop()
        screenshots.closePage()
        releaseCurrent()
        mediaSession?.release()
    }

    /** 记下 [playback] 里找不到、用了替代字体的字体，设置的字幕字体页里可以给它们单独指定替代字体。不记录的播放不记：片名会留在那里。要在放掉播放器之前取。 */
    private fun recordMissingFonts(playback: KoiPlayback) {
        val account = playing?.session?.key ?: return
        val item = stage.readyForCurrentItem?.takeIf { it.recorded }?.item ?: return
        val names = playback.fontSubstitutions().filterNot { it.partial }.map { it.requested }
        if (names.isEmpty()) return
        // 和界面语言无关的写法：记下来以后，换了界面语言也照样显示
        val title = item.seriesName?.let { "$it - ${item.name}" } ?: item.name
        applicationScope.launch { fontRules.recordMissing(account, names, title) }
    }

    /** 放掉 [playback]，先记下它缺的字体、字幕有没有降级。 */
    private fun dispose(playback: KoiPlayback) {
        frameSteps.reset()
        playback.player.removeListener(listener)
        mediaSession?.player = null
        recordMissingFonts(playback)
        if (playback.diagnostics.snapshot().subtitleStruggled()) reportIssue(PlaybackIssueKind.SUBTITLE_DEGRADED)
        playback.release()
    }

    /** 结束这一集：放掉播放器，报告看到了哪里。 */
    private fun releaseCurrent() {
        reporting.finish {
            stage.playback.value?.let(::dispose)
            stage.playback.value = null
        }
    }

    private companion object {
        /** 找不到上一句字幕时后退这么多。 */
        const val REPLAY_FALLBACK_MS = 5_000L
    }
}
