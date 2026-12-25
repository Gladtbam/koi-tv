package io.github.gladtbam.koi.feature.player

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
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
import io.github.gladtbam.koi.core.data.BandwidthEstimator
import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PlayerKeyHelp
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.TranscodePermission
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.data.closestIn
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.preferredAudio
import io.github.gladtbam.koi.core.data.preferredSubtitle
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.secondarySubtitleIn
import io.github.gladtbam.koi.core.data.subtitles.ItemSubtitles
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUpload
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUploadServer
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MAX_QUEUE_SIZE
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaybackIssue
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.VolumeBoost
import io.github.gladtbam.koi.core.model.allowsServerStream
import io.github.gladtbam.koi.core.model.initialAudio
import io.github.gladtbam.koi.core.model.initialSubtitle
import io.github.gladtbam.koi.core.model.isWatchedThrough
import io.github.gladtbam.koi.core.model.qualityOptions
import io.github.gladtbam.koi.core.model.toPlaybackRequest
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.LoadedFont
import io.github.gladtbam.koi.player.engine.PlaybackTuning
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import io.github.gladtbam.koi.player.engine.TrackLayout
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher
import io.github.gladtbam.koi.player.engine.decodeFailure
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import io.github.gladtbam.koi.player.engine.toPlayerTracks
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
    private val stoppedReports: StoppedReports,
    private val rewatches: Rewatches,
    private val playerFactory: KoiPlayerFactory,
    private val playbackSettings: PlaybackSettingsRepository,
    private val playbackMemory: PlaybackMemoryRepository,
    private val remoteControl: RemoteControl,
    private val bandwidthEstimator: BandwidthEstimator,
    private val transcodePermission: TranscodePermission,
    private val playbackPrefetch: PlaybackPrefetch,
    private val fontRules: FontRulesRepository,
    private val localSubtitles: LocalSubtitles,
    private val subtitleUploads: SubtitleUploadServer,
    private val telemetry: Telemetry,
    private val versionChooser: VersionChooser,
    private val collectionIndex: CollectionIndex,
    private val keyHelp: PlayerKeyHelp,
    screenshots: PlayerScreenshots.Factory,
    syncPlay: SyncPlay,
    castReceiver: CastReceiver,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel(), PlayerActions {

    @AssistedFactory
    interface Factory {
        fun create(request: PlaybackRequest): PlayerViewModel
    }

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    /**
     * 最近一次播放中的界面状态。一集播完时界面先变成 [PlayerUiState.Finished]，之后才放掉播放器、报告播放结束，
     * 那时还要知道放的是哪一集、用的哪条音轨和字幕。
     */
    private var lastReady: PlayerUiState.Ready? = null

    private val _playback = MutableStateFlow<KoiPlayback?>(null)

    /** 开始播放前为 null。 */
    val playback: StateFlow<KoiPlayback?> = _playback.asStateFlow()

    /** 播放页遥控器按键对应的操作，设置里改了马上生效。 */
    val keyBindings: StateFlow<KeyBindings> = playbackSettings.settings
        .map { RemoteKeyBindings.resolveAll(it.remoteKeyBindings, it.remoteLongPressBindings) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RemoteKeyBindings.resolveAll(emptyMap(), emptyMap()))

    /** 快退、快进一次走几秒，设置里改了马上生效。 */
    val seekSeconds: StateFlow<SeekSeconds> = playbackSettings.settings
        .map { it.seekSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SeekSeconds())

    private val _remoteMessage = MutableStateFlow<RemoteMessage?>(null)

    /** 手机发来的消息；没有时为 null。 */
    val remoteMessage: StateFlow<RemoteMessage?> = _remoteMessage.asStateFlow()
    private var remoteMessageJob: Job? = null

    private val _displayModeRequest = MutableStateFlow<DisplayModeRequest?>(null)

    /** 开始播放前要播放页切换的显示模式，见 [DisplayModeRequest]。 */
    val displayModeRequest: StateFlow<DisplayModeRequest?> = _displayModeRequest.asStateFlow()

    /** 等屏幕切换刷新率时先不开始播放，播放器照样加载。 */
    private var holdForDisplay = false
    private var displayModeJob: Job? = null

    /** 上次请播放页换显示模式时要的；没换过，或者已经换回播放前的时为 null。 */
    private var displayTarget: DisplayTarget? = null

    private val sources = SourceChooser(playerFactory, playbackService)

    private val exoPlayer: ExoPlayer? get() = _playback.value?.player

    /** 正在播的条目；还没开始播放时为 null。换一集时加载好了才整个换掉，加载期间还是上一集的。 */
    private var playing: PlayingItem? = null
    private var source: PlaybackSource? = null

    private val subtitlePage = LanPageController(subtitleUploads, viewModelScope)

    /** 收字幕的局域网网页，只在“从手机添加字幕”面板显示时开着。 */
    val subtitlePageState: StateFlow<LanPageState> = subtitlePage.state

    private val screenshots = screenshots.create(viewModelScope, notify = { showNotice(it) })

    /** 存着几张截图。 */
    val screenshotCount: StateFlow<Int> = this.screenshots.count

    /** 给手机看截图的局域网网页，只在“在手机上查看截图”面板显示时开着。 */
    val screenshotPageState: StateFlow<LanPageState> = this.screenshots.pageState

    private val frameSteps = FrameSteps(
        viewModelScope,
        step = { forward -> _playback.value?.frames?.step(forward) },
        sync = { _playback.value?.frames?.sync() },
    )

    /** 童锁，这次观看内有效，换集也不变。 */
    internal val childLock = ChildLock()

    /** 这次播放让本机的解码器把 HDR 转成 SDR，见 [HdrOutput.SDR_ON_DEVICE]。 */
    private var convertHdr = false

    /** 现在的播放器先用 FFmpeg 软解视频。 */
    private var softwareVideo = false

    /** 正在播放（或正在加载）的是哪一集、怎么播；还没开始播放就失败时，重试按它重来。 */
    private var target: PlaybackRequest = request

    /** 手机发来的播放队列；平时只有正在播的这一个，见 [PlayQueue]。跟着一起看的组时按组的播放列表放，这里也只有一个。 */
    private var queue = PlayQueue.of(request)

    /** 服务器已经知道的队列，见 [PlaybackReport.queue]。 */
    @Volatile
    private var reportedQueue: List<QueuedItem>? = null

    /** 自动跳过片尾换到了下一项之前的队列，撤销时换回来。 */
    private var queueBeforeSkip: PlayQueue? = null

    /**
     * 播放速度，这次观看内一直用：自动播下一集、换画质、改由服务器转码时照样设上；退出播放页后回到 1。
     * 跟着一起看的组时固定为 1。
     */
    private var playbackSpeed = 1f

    /** 夜间模式，跟着设置走：音轨面板里切换时改的也是设置，改了马上生效。 */
    private var nightMode = false

    /** 哪些音频直通、多声道要不要转成杜比数字输出，开始播放时从设置读。 */
    private var passthrough = AudioPassthrough()
    private var dolbyDigital = false
    private var tuning = PlaybackTuning()

    /** 对白增强，和夜间模式一样跟着设置走。 */
    private var dialogueBoost = DialogueBoost.OFF
    private var subtitleLook = SubtitleLook()

    /** 声音相对画面的延迟，对所有视频都一样。第一次加载时从设置读，之后以这里为准，见 [updateAudioDelay]。 */
    private var audioDelayMillis: Long? = null
    private var audioDelaySaveJob: Job? = null

    /** 睡眠定时，这次观看内有效，换集也不变。 */
    private val sleep = SleepCountdown(
        viewModelScope,
        onChange = { timer, seconds -> updateReady { it.copy(sleepTimer = timer, sleepPromptSeconds = seconds) } },
        onTimeUp = ::finishPlayback,
    )

    /** 一次播放的标识，开始、进度和结束报告都带上它；换到下一集时换一个。 */
    private var playSessionId = UUID.randomUUID().toString()

    /** 正在播分段影片（CD1、CD2……）时，它的每一段。 */
    private var filmParts: FilmParts? = null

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

    /** 播完后等找下一集、决定播下一集还是退出。 */
    private var endedJob: Job? = null

    /** 按频道键切换剧集；切换中再按不重复找。 */
    private var episodeSwitchJob: Job? = null

    /** 读这一季的每一集，给控制栏下方的“本季剧集”用。 */
    private var seasonEpisodesJob: Job? = null
    private var noticeJob: Job? = null

    /** 已经向服务器报告了开始播放。没开始就失败的话，不报告结束，免得把上次的进度清掉。 */
    private var started = false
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
    private var progressJob: Job? = null

    /** 上一次播放出错的错误代码，重试时又没换成转码就还是显示它。 */
    private var lastErrorCode = PlaybackException.ERROR_CODE_UNSPECIFIED

    private var qualityJob: Job? = null

    /** 正在查 FFmpeg 能不能软解，见 [trySoftwareDecoding]。 */
    private var softwareCheckJob: Job? = null

    /** [switchJob] 只是在换音轨。 */
    private var switchingAudio = false

    /** 正在换播放方式（换成转码、转码时换音轨）。 */
    private var switchJob: Job? = null

    /** 传给 [switchSource] 的内容。[onlyQuality]：只是为了换画质，没有别的要换。 */
    private class SwitchRequest(
        val audioIndex: Int?,
        val subtitle: () -> Int?,
        val secondary: () -> Int?,
        val onSuccess: () -> Unit,
        val onFailure: (ServerError) -> Unit,
        var onlyQuality: Boolean = false,
    )

    private var switchRequest: SwitchRequest? = null

    /**
     * 还没换好的那一次（只换画质的不算）。这时又换了音轨、画质，要连同它一起重新换，不能把它丢了：
     * 它可能是解码出错后改由服务器转码，换不成时还要改用软解。
     */
    private val pendingSwitch: SwitchRequest?
        get() = switchRequest?.takeIf { switchJob?.isActive == true && !it.onlyQuality }

    /**
     * 正在读条目、选播放方式。新的加载开始时取消旧的：两次加载都走到建播放器那一步时，
     * 先建的那个没人释放，会在后台一直播（比如在本季剧集里很快连选两集）。
     */
    private var loadJob: Job? = null

    /** 接下来要播的视频提前读好的那部分，开始播放时用掉。 */
    private var preloadedVideo: PreloadedVideo? = null

    private val choices = TrackChoices(playbackMemory, localSubtitles, applicationScope)

    private val progressReports = ProgressReports(applicationScope)

    private val remoteSubtitles = RemoteSubtitleFetcher(
        viewModelScope,
        playbackService,
        libraryService,
        playbackPrefetch,
        onChange = { search -> updateReady { it.copy(remoteSubtitles = search) } },
        onSessionExpired = { expireSession() },
        onDownloaded = ::switchToDownloadedSubtitle,
    )

    /** 选的画质；开始播放第一集时取设置里的默认画质，之后自动播放的下一集照样用。 */
    private var quality: StreamQuality? = null

    /**
     * 账号让服务器转封装、转码的权限，请服务器之前按 [allowsServerStream] 判断。不能转码视频时不给选画质，
     * 设置里的默认画质和按网速降画质也不用。登录时就读好存在会话里（[Session.permissions]）；
     * 还没读到时为 null，当作都允许，真不允许时服务器会拒绝。
     */
    private var permissions: PlaybackPermissions? = null

    /** 能不能让服务器转码视频；null 表示还没读到，当作能。 */
    private val canTranscodeVideo: Boolean? get() = permissions?.videoTranscoding

    /**
     * 直接播放时，设备解不了的音轨和外挂音轨能不能请服务器转：视频正在本地解码，只要原样复制，
     * 三项权限有一项就行；请求过、服务器拒绝过的不再试。
     */
    private val canSwitchViaServer: Boolean
        get() = playing?.serverRefused != true && permissions.allowsServerStream(reencodeVideo = false)

    /** 播放中在“画质”里手动选过：之后不再按网速自动调整，自动播放的下一集也一样。 */
    private var qualityPicked = false

    /** 上次提示过的自动画质；接着播下一集时画质没变就不再提示。 */
    private var noticedAutoQuality: StreamQuality? = null

    /** 真正开始播放时再显示的提示：转码起步要等一会儿，加载时就显示的话没等画面出来就消失了。 */
    private var noticeWhenStarted: PlayerNotice? = null

    /** 自动跳过片尾换到了下一集：下一集开始播放时再显示怎么撤销。 */
    private var autoSkippedWhenStarted: AutoSkipped? = null
    private var autoSkippedJob: Job? = null
    private var lineSeekJob: Job? = null

    private val currentQuality: StreamQuality
        get() = if (canTranscodeVideo == false) StreamQuality.AUTO else QualityChoice(quality, playing?.autoQuality).current

    private fun qualityOptions(version: MediaVersion): List<StreamQuality> =
        if (canTranscodeVideo == false) emptyList() else version.qualityOptions()

    /** 这一集的拖动预览缩略图；服务器没生成时为 null。 */
    private var thumbnails: TrickplayThumbnails? = null
    private var thumbnailsJob: Job? = null
    private var segmentsJob: Job? = null

    private val isServerStream: Boolean get() = source?.method?.let { it != PlayMethod.DIRECT_PLAY } == true

    private val listener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) = onTracks(tracks)

        override fun onPlaybackStateChanged(playbackState: Int) {
            updateReady { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            when (playbackState) {
                Player.STATE_READY -> group.onReady()
                Player.STATE_BUFFERING -> group.onBuffering()
                else -> Unit
            }
            when (playbackState) {
                Player.STATE_READY -> if (!started) {
                    started = true
                    report(PlaybackService::reportStart)
                    noticeWhenStarted?.let {
                        noticeWhenStarted = null
                        showNotice(it, LONG_NOTICE_MS)
                    }
                    autoSkippedWhenStarted?.let(::showAutoSkipped)
                    autoSkippedWhenStarted = null
                }
                Player.STATE_ENDED -> onEnded()
                Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
            }
            showPlayPause()
        }

        // 音轨只能直通时播放器会把速度改回 1，界面按实际的速度显示
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            updateReady { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            pausedAtMillis = if (playWhenReady) null else SystemClock.elapsedRealtime()
            showPlayPause()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateReady { it.copy(isPlaying = isPlaying) }
            if (!isPlaying) movedAtMillis = System.currentTimeMillis()
            if (started) report(PlaybackService::reportProgress)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && started && !frameSteps.active) report(PlaybackService::reportProgress)
            // 暂停时自己挑了位置，继续时就从那里开始
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                pausedAtMillis = null
                movedAtMillis = System.currentTimeMillis()
            }
        }

        override fun onPlayerError(error: PlaybackException) = onPlaybackError(error)
    }

    /** 什么时候暂停的（开机后的毫秒数）；没暂停，或者暂停后自己跳转过时为 null。 */
    private var pausedAtMillis: Long? = null

    /** 停着的时候，播放位置是什么时候停在这里的（电视的时钟）；断网停住也算。 */
    private var movedAtMillis: Long? = null

    /** 跳过片尾后马上换集或者退出：位置还在片尾前面，但这一集算看完了。 */
    private var skippedToEnd = false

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
     * 遥控器上的媒体键、语音键也可能从这里来。手机遥控走 [onRemoteCommand]，拿着手机的是大人，照常能用。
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
    )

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
    val reconnecting: StateFlow<Boolean> = _playback
        .flatMapLatest { it?.reconnecting ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    init {
        viewModelScope.launch {
            playbackSettings.settings.map { it.nightMode }.distinctUntilChanged().collect { enabled ->
                nightMode = enabled
                _playback.value?.nightMode = enabled
                updateReady { it.copy(nightMode = enabled) }
            }
        }
        viewModelScope.launch {
            playbackSettings.settings.map { it.dialogueBoost }.distinctUntilChanged().collect { level ->
                dialogueBoost = level
                _playback.value?.dialogueBoost = level
                updateReady { it.copy(dialogueBoost = level) }
            }
        }
        viewModelScope.launch {
            playbackSettings.settings.map { it.subtitleLook }.distinctUntilChanged().collect { look ->
                subtitleLook = look
                _playback.value?.subtitleLook = look
                updateReady { it.copy(subtitleLook = look) }
            }
        }
        viewModelScope.launch {
            // 出错了要能按“重试”“返回”，播放结束了锁也跟着没了
            _uiState.collect { state ->
                val stopped = state is PlayerUiState.Failed || state == PlayerUiState.Finished || (state as? PlayerUiState.Ready)?.error != null
                if (stopped) childLock.unlock()
            }
        }
        viewModelScope.launch {
            // 出错时不提示：错误页自己会说
            childLock.active.drop(1).collect { locked ->
                if (!locked && (_uiState.value as? PlayerUiState.Ready)?.error == null) showNotice(PlayerNotice.CHILD_LOCK_OFF)
            }
        }
        group.attach()
        load(request)
        viewModelScope.launch { remoteControl.playerCommands().collect(::onRemoteCommand) }
        viewModelScope.launch { subtitleUploads.uploads.collect(::onSubtitlesUploaded) }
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
        if (holdForDisplay) {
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
        if (holdForDisplay) {
            // 正在切换屏幕的显示模式，还没开始播放：记下来，换好以后也停着
            startPaused = true
            showPlayPause()
            return
        }
        exoPlayer?.pause()
    }

    override fun openFrameStep(): Boolean {
        if (exoPlayer == null) return false
        if (group.following) {
            showNotice(PlayerNotice.FRAME_STEP_IN_GROUP)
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
        if (frameSteps.close() && started) report(PlaybackService::reportProgress)
    }

    override fun takeScreenshot(source: FrameSource) = screenshots.take(source)

    override fun openScreenshotPage() = screenshots.openPage()

    override fun closeScreenshotPage() = screenshots.closePage()

    override fun lockForChild() {
        if ((_uiState.value as? PlayerUiState.Ready)?.error != null) return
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
        if (holdForDisplay && !group.following) return !startPaused
        return player.playWhenReady && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
    }

    private fun showPlayPause() {
        val wants = wantsToPlay()
        updateReady { it.copy(wantsToPlay = wants) }
    }

    override fun seekTo(positionMillis: Long) {
        val target = positionMillis.coerceAtLeast(0)
        if (!group.seekTo(target)) exoPlayer?.seekTo(target)
    }

    /** 结束播放，退出播放页；播放器放掉时照常报告进度。 */
    private fun finishPlayback() {
        // 正在换集、换播放方式的也停下，不然加载好了又会播起来
        listOf(endedJob, episodeSwitchJob, loadJob, qualityJob, softwareCheckJob, switchJob).forEach { it?.cancel() }
        nextItemPreparer.cancel()
        _uiState.value = PlayerUiState.Finished
    }

    /** 手机遥控：播放别的、暂停、跳转、换集、换音轨和字幕、停止，以及显示消息。 */
    private fun onRemoteCommand(command: RemoteCommand) {
        if (command !is RemoteCommand.DisplayMessage) dismissSleepPrompt()
        val ready = _uiState.value as? PlayerUiState.Ready
        when (command) {
            is RemoteCommand.Play -> when (command.mode) {
                PlayMode.NOW -> command.toPlaybackRequest().let { playRequest(it, PlayQueue.of(it)) }
                PlayMode.NEXT, PlayMode.LAST -> addToQueue(command)
            }
            is RemoteCommand.Playstate -> onRemotePlaystate(command)
            is RemoteCommand.SetAudioStream ->
                if (ready?.audioOptions?.any { it.track.index == command.index } == true) selectAudio(command.index)
            is RemoteCommand.SetSubtitleStream -> when {
                command.index == PlaybackRequest.SUBTITLES_OFF -> selectSubtitle(null)
                ready?.subtitleOptions?.any { it.track.index == command.index } == true -> selectSubtitle(command.index)
            }
            is RemoteCommand.DisplayMessage -> showRemoteMessage(command)
        }
    }

    /** 手机上点了“接下来播放”或“加到播放队列”：正在播的不动，放完它（或者放完整个队列）再放。 */
    private fun addToQueue(command: RemoteCommand.Play) {
        if (group.following) {
            showNotice(PlayerNotice.QUEUE_LOCKED_IN_GROUP)
            return
        }
        val itemIds = command.itemIds.take(MAX_QUEUE_SIZE)
        val next = command.mode == PlayMode.NEXT
        fun PlayQueue.added() = if (next) addNext(itemIds) else addLast(itemIds)
        queue = queue.added()
        // 撤销自动跳过时换回原来的队列，刚加的也要在里面
        queueBeforeSkip = queueBeforeSkip?.added()
        showNotice(if (next) PlayerNotice.QUEUED_NEXT else PlayerNotice.QUEUED_LAST)
        // 正在加载时，加载好了自然按新的队列来
        val ready = _uiState.value as? PlayerUiState.Ready ?: return
        val session = playing?.session ?: return
        updateReady { it.copy(queuedPrevious = queue.hasPrevious, queuedNext = queue.hasNext) }
        mediaSession?.show(ready.item, seekSeconds.value, queue)
        findNext(session, ready.item)
        if (started) report(PlaybackService::reportProgress)
    }

    /** 找好 [item] 放完以后放什么，快放完时提前读。 */
    private fun findNext(session: Session, item: MediaItem) {
        upNext.find(session, item, filmParts?.next(item.id), queue.upcoming)
        nextItemPreparer.watch(session)
    }

    private fun onRemotePlaystate(command: RemoteCommand.Playstate) {
        if (command.action == PlaystateAction.STOP) {
            finishPlayback()
            return
        }
        val player = exoPlayer ?: return
        if (_uiState.value !is PlayerUiState.Ready) return
        val position = player.currentPosition
        when (command.action) {
            PlaystateAction.PAUSE -> pause()
            PlaystateAction.UNPAUSE -> play()
            PlaystateAction.PLAY_PAUSE -> togglePlay()
            PlaystateAction.SEEK -> command.seekPositionMillis?.let(::seekTo)
            PlaystateAction.SEEK_RELATIVE -> command.seekPositionMillis?.let { seekTo(position + it) }
            PlaystateAction.REWIND -> seekTo(position - seekSeconds.value.backMillis)
            PlaystateAction.FAST_FORWARD -> seekTo(position + seekSeconds.value.forwardMillis)
            PlaystateAction.NEXT_TRACK -> playNextEpisode()
            PlaystateAction.PREVIOUS_TRACK -> playPreviousEpisode()
            PlaystateAction.STOP -> Unit
        }
    }

    private fun showRemoteMessage(command: RemoteCommand.DisplayMessage) {
        remoteMessageJob?.cancel()
        val duration = (command.timeoutMillis ?: REMOTE_MESSAGE_MS).coerceIn(REMOTE_MESSAGE_MIN_MS, REMOTE_MESSAGE_MAX_MS)
        _remoteMessage.value = RemoteMessage(command.header?.takeIf { it.isNotBlank() }, command.text)
        remoteMessageJob = viewModelScope.launch {
            delay(duration)
            _remoteMessage.value = null
        }
    }

    override fun retry() {
        val old = _playback.value
        val source = source
        val playing = playing
        if (old == null || source == null || playing == null) {
            load(target)
            return
        }
        // 设备解不了、服务器当时又请求不到的，重试时再请求一次，不然只会重复同样的错误。
        // 直接播放本来能放、只是断了网或读取出错的，照原样接着播
        val interrupted = playbackErrorKind(lastErrorCode).let { it == PlaybackErrorKind.NETWORK || it == PlaybackErrorKind.READ }
        if (!isServerStream && !interrupted && (playing.decodeFailure != null || playing.transcodeError != null)) {
            playing.transcodeError = null
            updateReady { it.copy(error = null, isBuffering = true) }
            switchSource(currentAudio()) { showPlaybackError(lastErrorCode) }
            return
        }
        // 不在原来的播放器上重新准备：那样会把整个文件头重读一遍，libass 里的字幕轨道和片源字体
        // 会再加载一份，旧的不释放。换一个新的播放器，从出错的位置接着播
        val position = old.positionMillis
        if (initialTracksApplied) {
            (_uiState.value as? PlayerUiState.Ready)?.let {
                wantedAudio = it.selectedAudio
                wantedSubtitle = it.selectedSubtitle
                wantedSecondary = it.selectedSecondarySubtitle
            }
        }
        // 已经下载好的片源字体交给新的播放器，不用再下载一遍
        val carriedFonts = old.loadedFonts()
        dispose(old)
        updateReady { it.copy(error = null, isBuffering = true) }
        startPlayer(playing, source, position, carriedFonts)
    }

    /**
     * 文件里能播的音轨直接切换；直接播放时设备解不了的、外挂的音轨，以及转码时换音轨，
     * 都要请服务器重新转，从当前位置换一个播放器接着播。
     */
    override fun selectAudio(index: Int) {
        val playing = playing ?: return
        choices.audio(playing, index)
        val playable = !isServerStream && trackMatch.audio[index]?.supported == true
        val switching = switchJob?.isActive == true || qualityJob?.isActive == true
        when {
            // 正在换画质、换解码方式：连同新选的音轨一起重新换
            switching && !switchingAudio -> {
                val pending = pendingSwitch
                if (pending == null) switchSource(index)
                else switchSource(index, pending.subtitle, pending.secondary, pending.onSuccess, pending.onFailure)
            }
            playable -> {
                cancelSwitch()
                applyAudio(index)
            }
            // 换别的音轨还没换好，又选回正在播的这条
            index == selectedAudio(trackMatch) -> cancelSwitch()
            index.forServer() != null && !playing.serverRefused -> {
                switchSource(index)
                switchingAudio = true
            }
        }
    }

    /** 不换了，接着用现在的播放器。 */
    private fun cancelSwitch() {
        qualityJob?.cancel()
        if (switchJob?.isActive != true) return
        switchJob?.cancel()
        updateReady { it.copy(isBuffering = exoPlayer?.playbackState == Player.STATE_BUFFERING) }
    }

    /**
     * 换画质，从当前位置接着播。原来直接播放、换了以后也不超过上限时不用换播放器；
     * 服务器不肯转码时退回原来的画质并提示。
     */
    override fun selectQuality(quality: StreamQuality) {
        val playing = playing ?: return
        val previous = currentQuality
        // 上一次还没换好时，退回去要退到真正在播的画质
        val switchingFrom = playing.qualityBeforeSwitch
        val before = switchingFrom ?: QualityChoice(this.quality, playing.autoQuality)
        // 手动选了就不再按网速自动调整
        qualityPicked = true
        playing.autoQuality = null
        noticeWhenStarted = null
        this.quality = quality
        updateReady { it.copy(quality = quality, autoQuality = false) }
        if (quality == previous) return
        val pending = pendingSwitch
        if (switchingFrom?.current == quality && pending == null) {
            // 还没换好又选回来
            cancelSwitch()
            playing.qualityBeforeSwitch = null
            return
        }
        val audio = if (pending != null) pending.audioIndex.forServer()
        else ((_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio).forServer()
        cancelSwitch()
        playing.qualityBeforeSwitch = before
        qualityJob = viewModelScope.launch {
            if (!isServerStream && playing.decodeFailure == null && pending == null && sources.playsDirectly(plan(playing, audio))) {
                playing.qualityBeforeSwitch = null
                return@launch
            }
            if (this@PlayerViewModel.playing !== playing) return@launch
            if (pending != null) {
                switchSource(audio, pending.subtitle, pending.secondary, pending.onSuccess, pending.onFailure)
            } else {
                switchSource(audio)
                switchRequest?.onlyQuality = true
            }
        }
    }

    /** [index] 为 null 时关闭字幕。关掉字幕、或者换成了第二条那条时，第二条也关掉。 */
    override fun selectSubtitle(index: Int?) {
        playing?.let { choices.subtitle(it, index) }
        applySubtitle(index)
        val secondary = (_uiState.value as? PlayerUiState.Ready)?.selectedSecondarySubtitle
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

    /** 睡眠定时选了“本集结束”，这一集播完了：退出播放页，播放器放掉时照常报告进度。不接着播下一集。 */
    private fun stopForSleep() {
        sleep.set(SleepTimerOption.OFF)
        finishPlayback()
    }

    /** 改字幕大小和亮度，记进设置，以后播放都按它。 */
    override fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook) {
        viewModelScope.launch { playbackSettings.update { it.copy(subtitleLook = transform(it.subtitleLook)) } }
    }

    /** 改对白增强的档位，记进设置，以后播放都按它。 */
    override fun setDialogueBoost(level: DialogueBoost) {
        viewModelScope.launch { playbackSettings.update { it.copy(dialogueBoost = level) } }
    }

    /** 开关夜间模式，记进设置，以后播放都按它。 */
    override fun setNightMode(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.update { it.copy(nightMode = enabled) } }
    }

    /** 改播放速度，1 是正常速度。跟着一起看的组时不能改，提示一下。 */
    override fun setPlaybackSpeed(speed: Float) {
        if (group.following) {
            showNotice(PlayerNotice.SPEED_LOCKED_IN_GROUP)
            return
        }
        playbackSpeed = speed
        _playback.value?.playbackSpeed = speed
        updateReady { it.copy(playbackSpeed = speed) }
    }

    /**
     * 在当前的字幕延迟上改：正数让字幕晚出现，负数让字幕早出现，最多前后各 [MAX_SUBTITLE_DELAY_MS]。
     * 按住方向键时按键来得比界面刷新快，所以由这里按最新的值算，不用界面上显示的。
     * 马上生效，停下来一会儿后记下，下次播放这个文件照样用。
     */
    override fun updateSubtitleDelay(transform: (Long) -> Long) {
        val playing = playing ?: return
        val value = transform(playing.subtitleDelayMillis).coerceIn(-MAX_SUBTITLE_DELAY_MS, MAX_SUBTITLE_DELAY_MS)
        if (value == playing.subtitleDelayMillis) return
        playing.subtitleDelayMillis = value
        _playback.value?.subtitleDelayMillis = value
        updateReady { it.copy(subtitleDelayMillis = value) }
        // 连按调整时只在最后存一次；放在应用级作用域里，马上退出播放也能存上
        playing.subtitleDelaySaveJob?.cancel()
        playing.subtitleDelaySaveJob = applicationScope.launch {
            delay(DELAY_SAVE_DELAY_MS)
            playbackMemory.rememberSubtitleDelay(playing.session, playing.id, playing.version.id, value)
        }
    }

    /**
     * 在当前的音画同步上改：正数让声音晚出现，负数让声音早出现，最多前后各 [PlaybackSettings.MAX_AUDIO_DELAY_MILLIS]。
     * 马上生效，停下来一会儿后存进设置，以后所有视频都用它。
     */
    override fun updateAudioDelay(transform: (Long) -> Long) {
        val value = transform(audioDelayMillis ?: 0).coerceIn(-PlaybackSettings.MAX_AUDIO_DELAY_MILLIS, PlaybackSettings.MAX_AUDIO_DELAY_MILLIS)
        if (value == audioDelayMillis) return
        audioDelayMillis = value
        _playback.value?.audioDelayMillis = value
        updateReady { it.copy(audioDelayMillis = value) }
        audioDelaySaveJob?.cancel()
        audioDelaySaveJob = applicationScope.launch {
            delay(DELAY_SAVE_DELAY_MS)
            playbackSettings.update { it.copy(audioDelayMillis = value) }
        }
    }

    /** 换画面比例，马上生效，这部剧以后都用它。 */
    override fun setPictureSize(size: PictureSize) {
        val playing = playing ?: return
        if (size == playing.pictureSize) return
        playing.pictureSize = size
        updateReady { it.copy(pictureSize = size) }
        applicationScope.launch { playbackMemory.rememberPictureSize(playing.session, playing.group, size) }
    }

    /**
     * 换视频解码方式，从当前位置重新加载，这部剧以后都用它。
     * 之前解码出错、软解跟不上而改用服务器的，换了方式就重新试一次。服务器不肯转码时退回原来的方式。
     */
    override fun selectVideoDecoding(decoding: VideoDecoding) {
        val playing = playing ?: return
        if (decoding == playing.videoDecoding) return
        val previous = playing.videoDecoding
        val previousFailure = playing.decodeFailure
        val previousFallback = playing.softwareFallback
        playing.videoDecoding = decoding
        playing.decodeFailure = null
        playing.softwareFallback = false
        noticeWhenStarted = null
        updateReady { it.copy(videoDecoding = decoding) }
        switchSource(
            currentAudio(),
            onSuccess = { applicationScope.launch { playbackMemory.rememberVideoDecoding(playing.session, playing.group, decoding) } },
            onFailure = { error ->
                playing.videoDecoding = previous
                playing.decodeFailure = previousFailure
                playing.softwareFallback = previousFallback
                updateReady { it.copy(videoDecoding = previous) }
                showTranscodeError(error)
            },
        )
    }

    /** 音量调高或调低几档，马上生效，这部剧以后都用它。 */
    override fun stepVolumeBoost(steps: Int) {
        playing?.let { setVolumeBoost(VolumeBoost.stepped(it.volumeBoostDb, steps)) }
    }

    override fun setVolumeBoost(db: Int) {
        val playing = playing ?: return
        if (db == playing.volumeBoostDb) return
        playing.volumeBoostDb = db
        _playback.value?.volumeBoostDb = db
        updateReady { it.copy(volumeBoostDb = db) }
        applicationScope.launch { playbackMemory.rememberVolumeBoost(playing.session, playing.group, db) }
    }

    /** 让服务器按 [language]（三个字母的代码）在字幕网站上搜这一集的字幕。正在下载时不打断。 */
    override fun searchRemoteSubtitles(language: String) {
        if ((_uiState.value as? PlayerUiState.Ready)?.remoteSubtitlesAllowed != true) return
        playing?.let { remoteSubtitles.search(it, language) }
    }

    /** 让服务器下载 [subtitle] 存成外挂字幕，等它出现在条目里，再从当前位置换上它，并按剧记下。 */
    override fun downloadRemoteSubtitle(subtitle: RemoteSubtitle) {
        playing?.let { remoteSubtitles.download(it, subtitle) }
    }

    /**
     * 换成多了新字幕的 [updated]，从当前位置换一个播放器接着播，字幕选 [track]。
     * 序号可能变了：音轨和第二条字幕按特征在新的版本里重新找。
     */
    private fun switchToDownloadedSubtitle(updated: MediaVersion, track: SubtitleTrack) {
        val playing = playing ?: return
        val old = playing.version
        val audio = currentAudio()
        val newAudio = audio?.let { index -> old.audioTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.audioTracks)?.index ?: audio
        val newSecondary = currentSecondary()
            ?.let { index -> old.subtitleTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.subtitleTracks.filter { it.index != track.index })?.index
        playing.version = updated
        updateReady { it.copy(version = updated) }
        switchSource(
            audioIndex = newAudio,
            subtitle = { track.index },
            secondary = { newSecondary },
            onSuccess = {
                choices.subtitle(playing, track.index)
                remoteSubtitles.clear()
                showNotice(PlayerNotice.SUBTITLE_DOWNLOADED)
            },
            onFailure = { error ->
                playing.version = old
                updateReady { it.copy(version = old) }
                remoteSubtitles.switchFailed(error)
            },
        )
    }

    /** “从手机添加字幕”面板打开时开着网页，收起或离开播放页时关掉。 */
    override fun openSubtitlePage() = subtitlePage.start()

    override fun closeSubtitlePage() = subtitlePage.stop()

    /** 收到了传来的字幕：从当前位置换上最后一条。传给别的集的（刚换了集）只存着。 */
    private suspend fun onSubtitlesUploaded(upload: SubtitleUpload) {
        val added = upload.added.lastOrNull() ?: return
        val playing = playing ?: return
        val old = playing.version
        // 正在换集时 [playing] 还是上一集，不能把它又播起来
        fun isShowing() = _uiState.value is PlayerUiState.Ready && this.playing === playing && playing.version === old
        if (!isShowing() || upload.item != SubtitleItem(playing.session.server.id, playing.id)) return
        val files = localSubtitles.load(upload.item)
        if (!isShowing()) return
        val audio = currentAudio()
        // 同名的换成了新的一条，序号也换了
        val secondary = currentSecondary()?.takeIf { index -> !LocalSubtitles.isLocal(index) || files.files.any { it.trackIndex == index } }
        useLocalSubtitles(playing, files)
        switchSource(audioIndex = audio, subtitle = { added.trackIndex }, secondary = { secondary }, onSuccess = { showNotice(PlayerNotice.SUBTITLE_ADDED) })
    }

    /** 删掉一条传来的字幕。正在用它时换成这一集自动选的字幕。 */
    override fun deleteLocalSubtitle(subtitle: LocalSubtitle) {
        val playing = playing ?: return
        val item = SubtitleItem(playing.session.server.id, playing.id)
        val index = subtitle.trackIndex
        val usedAsPrimary = currentSubtitle() == index
        val primary = if (usedAsPrimary) playing.automaticSubtitle else currentSubtitle()
        // 主字幕换成了第二条那条、或者没有主字幕了，第二条也关掉
        currentSecondary()?.let { secondary ->
            if (secondary == index || primary == null || primary == secondary) {
                wantedSecondary = null
                applySecondary(null)
            }
        }
        if (usedAsPrimary) {
            wantedSubtitle = primary
            applySubtitle(primary)
        }
        useLocalSubtitles(playing, ItemSubtitles(playing.localSubtitles.files - subtitle, selectedId = null))
        // 播放器里还有这条轨道，按新的版本重新对应后就不列出来了
        exoPlayer?.let { onTracks(it.currentTracks) }
        applicationScope.launch { localSubtitles.delete(item, subtitle.id) }
    }

    private fun useLocalSubtitles(playing: PlayingItem, subtitles: ItemSubtitles) {
        playing.useLocalSubtitles(subtitles)
        updateReady { it.copy(version = playing.version, localSubtitles = subtitles.files) }
    }

    /** 把诊断报告（纯文本）传到服务器的日志里。正在上传时再按不重复上传。 */
    override fun uploadDiagnostics(report: String) {
        val session = playing?.session ?: return
        val ready = _uiState.value as? PlayerUiState.Ready ?: return
        if (ready.diagnosticsUpload == DiagnosticsUpload.Uploading) return
        updateReady { it.copy(diagnosticsUpload = DiagnosticsUpload.Uploading) }
        viewModelScope.launch {
            val upload = when (val result = playbackService.uploadDiagnostics(session, report)) {
                is ServerResult.Success -> DiagnosticsUpload.Done(result.value)
                is ServerResult.Failure -> DiagnosticsUpload.Failed(result.error)
            }
            updateReady { it.copy(diagnosticsUpload = upload) }
        }
    }

    /** 跟着一起看的组时让组换到下一项（没有时提示），返回 true；不跟着组时返回 false。 */
    private fun groupNext(): Boolean {
        val moved = group.next() ?: return false
        if (!moved) showNotice(PlayerNotice.NO_NEXT)
        return true
    }

    /** 遥控器的频道 +：播放下一集，有播放队列时是队列的下一个。还在找下一集时等它找完；没有时提示。不是剧集、也没有队列时什么都不做。 */
    override fun playNextEpisode() {
        if (groupNext()) return
        val playing = playing ?: return
        val part = filmParts?.next(playing.id)
        if (part != null) {
            startItem(part)
            return
        }
        if ((currentEpisode() == null && queue.items.size == 1) || episodeSwitchJob?.isActive == true) return
        episodeSwitchJob = viewModelScope.launch {
            val next = upNext.await()
            // 等的时候已经换成别的了（比如一起看的组换了一项），这次按键作废
            if (this@PlayerViewModel.playing !== playing) return@launch
            when {
                next != null -> startNext(next)
                upNext.failed -> showNotice(PlayerNotice.LOOKUP_FAILED)
                else -> showNotice(PlayerNotice.NO_NEXT)
            }
        }
    }

    /**
     * 遥控器的频道 −：播放上一集，顺序和下一集一样（跨季），有播放队列时是队列的上一个。已经是第一集时提示。
     * 不是剧集、也没有队列时什么都不做。
     */
    override fun playPreviousEpisode() {
        group.previous()?.let { moved ->
            if (!moved) showNotice(PlayerNotice.NO_PREVIOUS)
            return
        }
        val playing = playing ?: return
        val part = filmParts?.previous(playing.id)
        if (part != null) {
            startItem(part)
            return
        }
        queue.previous()?.let {
            episodeSwitchJob?.cancel()
            playRequest(it.request, it)
            return
        }
        val current = currentEpisode()
        if (current == null) {
            if (queue.items.size > 1) showNotice(PlayerNotice.NO_PREVIOUS)
            return
        }
        val (episode, seriesId) = current
        if (episodeSwitchJob?.isActive == true) return
        episodeSwitchJob = viewModelScope.launch {
            val result = libraryService.previousEpisode(playing.session, seriesId, episode.part?.filmId ?: episode.id)
            if (this@PlayerViewModel.playing !== playing) return@launch
            when (result) {
                is ServerResult.Success ->
                    result.value?.let { startItem(it, queue.visit(it.id, before = true)) } ?: showNotice(PlayerNotice.NO_PREVIOUS)
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    expireSession()
                } else {
                    showNotice(PlayerNotice.LOOKUP_FAILED)
                }
            }
        }
    }

    /** 正在播的单集和它所属的剧；不是剧集时为 null。 */
    private fun currentEpisode(): Pair<MediaItem, String>? {
        val item = (_uiState.value as? PlayerUiState.Ready)?.item ?: return null
        val seriesId = item.seriesId
        return if (item.type == MediaType.EPISODE && seriesId != null) item to seriesId else null
    }

    /** 换成播 [item]，从它上次看到的地方开始。[queue] 是换了以后的队列；分段影片换一段时不变。 */
    private fun startItem(item: MediaItem, queue: PlayQueue = this.queue) =
        playRequest(PlaybackRequest(itemId = item.id, startPositionMillis = item.resumePositionMillis ?: 0), queue)

    /** 接着放 [next]。 */
    private fun startNext(next: NextItem) = playRequest(
        next.request,
        when (next.kind) {
            NextKind.PART -> queue
            NextKind.QUEUE -> queue.next() ?: queue
            // 队列放完了，之后和没有队列时一样
            NextKind.EPISODE, NextKind.MOVIE -> PlayQueue.single(next.id)
        },
    )

    /** 一起看的组换成了 [target]。别人的下一集指令可能比这边播完早到，睡眠定时选了“本集结束”时不跟过去。 */
    private fun loadFromGroup(target: PlaybackRequest) {
        val player = exoPlayer
        if (sleep.endsWithEpisode && player != null && target.itemId != playing?.id &&
            SleepTimers.isEpisodeOver(player.currentPosition, player.duration)
        ) {
            stopForSleep()
        } else {
            playRequest(target, PlayQueue.single(target.itemId))
        }
    }

    /** 换成播 [target]，它是 [queue] 里正在播的那一个。 */
    private fun playRequest(target: PlaybackRequest, queue: PlayQueue) {
        endedJob?.cancel()
        endedJob = null
        // 先放掉这一集的播放器：低端盒子的硬件解码器很少，两个播放器同时占着可能起不来
        releaseCurrent()
        // 上一个的结束报告里要的还是原来的位置，放掉以后再换
        this.queue = queue
        load(target)
    }

    private fun showNotice(notice: PlayerNotice, durationMillis: Long = NOTICE_MS) {
        noticeJob?.cancel()
        updateReady { it.copy(notice = notice) }
        noticeJob = viewModelScope.launch {
            delay(durationMillis)
            updateReady { it.copy(notice = null) }
        }
    }

    private fun load(target: PlaybackRequest) {
        this.target = target
        // 一起看时大家都按正常速度播
        if (group.beginLoad(target.itemId)) playbackSpeed = 1f
        // 换播放方式的都停下，包括还在判断的：[playing] 加载好之前还是上一集，不停的话上一集又会播起来
        listOf(qualityJob, softwareCheckJob, switchJob, loadJob).forEach { it?.cancel() }
        remoteSubtitles.clear()
        nextItemPreparer.cancel()
        autoSkippedJob?.cancel()
        autoSkippedWhenStarted = null
        _uiState.value = PlayerUiState.Loading
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first()
            if (session == null) {
                _uiState.value = PlayerUiState.Finished
                return@launch
            }
            // 登录时读好的；播放中服务器连流都不肯给过时，就算会话里还没记下也不再试
            permissions = permissions.takeIf { it == PlaybackPermissions.NONE } ?: session.permissions
            // 和取条目详情同时量网速，不耽误开始播放；详情页一般已经量好了
            val measuring = async { measureBandwidth(session) }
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
        val next = queue.takeUnless { group.following || (error is PlayerError.Load && error.error.isTemporary) }?.skip()
        if (next == null) {
            _uiState.value = PlayerUiState.Failed(error)
        } else {
            queue = next
            load(next.request)
        }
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
        val version = versionChooser.choose(session, detail, quality, qualityPicked) ?: return null
        if (!playsDirectly(session, detail, version)) return null
        val source = playbackService.directPlaySource(session, detail.item.id, version)
        return playerFactory.preload(source.url, session.server.baseUrl, source.headers, version.bitrate)
    }

    /** 播 [version] 时会不会直接播放原文件，照 [start] 的规则。 */
    private suspend fun playsDirectly(session: Session, detail: ItemDetail, version: MediaVersion): Boolean {
        val settings = playbackSettings.settings.first()
        val remembered = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
        val audio = version.preferredAudio(listOfNotNull(remembered), settings.languages)
        val lowered = AutoQuality.choose(version, measureBandwidth(session, whilePlaying = true), canTranscodeVideo)
        return sources.playsDirectly(
            PlayPlan(
                version = version,
                audioIndex = audio,
                quality = if (canTranscodeVideo == false) StreamQuality.AUTO else lowered ?: quality ?: settings.defaultQuality,
                decoding = playbackMemory.videoDecoding(session, detail.item.trackPreferenceGroup),
                hdrMode = settings.hdrVideo,
                permissions = permissions,
            ),
        )
    }

    /** 服务器不肯给这个账号转出来的流：之后都直接播放，也记进会话，下次不用再试。 */
    private fun transcodeDenied(session: Session) {
        permissions = PlaybackPermissions.NONE
        applicationScope.launch { transcodePermission.denied(session) }
    }

    /** 到服务器的网速，条件见 [AutoQuality.shouldMeasure]。正在播放时（[whilePlaying]）只用量过的：再去量会和播放抢网速。 */
    private suspend fun measureBandwidth(session: Session, whilePlaying: Boolean = false): Long? {
        val settings = playbackSettings.settings.first()
        if (!AutoQuality.shouldMeasure(settings, quality, qualityPicked, canTranscodeVideo)) return null
        return if (whilePlaying) bandwidthEstimator.recent(session) else bandwidthEstimator.estimate(session)
    }

    private suspend fun start(
        session: Session,
        detail: ItemDetail,
        target: PlaybackRequest,
        bandwidth: Long?,
    ) {
        val fileVersion = (detail.versions.firstOrNull { it.id == target.mediaSourceId } ?: versionChooser.choose(session, detail, quality, qualityPicked))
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
        // 没指定的轨道依次按：为这部剧选过的（刚选的要等存好）、设置里的首选语言、服务器的默认选择
        choices.awaitSaved()
        val group = detail.item.trackPreferenceGroup
        val remembered = playbackMemory.trackPreference(session, group)
        val settings = playbackSettings.settings.first()
        val automaticAudio = version.preferredAudio(listOfNotNull(remembered), settings.languages)
        val audioIndex = target.audioStreamIndex ?: automaticAudio
        // 字幕跟着这次要播的音轨选。播放中换音轨不再重新选，用户没动过的字幕不会自己开关
        val fileSubtitle = fileVersion.preferredSubtitle(listOfNotNull(remembered), settings.languages, audioIndex)
        // 为这一集传过字幕、上次也用着它时接着用；只对这一集有效，不影响别的集
        val automaticSubtitle = uploaded.selected?.trackIndex ?: fileSubtitle
        // 同一部剧里换集时，按剧记的这几项照上一集的，不用重新读：刚选的可能还没存完
        val previous = playing?.takeIf { it.group == group }
        val playing = PlayingItem(
            session = session,
            item = detail.item,
            version = version,
            localSubtitles = uploaded,
            automaticSubtitle = fileSubtitle,
            pictureSize = previous?.pictureSize ?: playbackMemory.pictureSize(session, group),
            videoDecoding = previous?.videoDecoding ?: playbackMemory.videoDecoding(session, group),
            volumeBoostDb = previous?.volumeBoostDb ?: playbackMemory.volumeBoostDb(session, group),
            subtitleDelayMillis = playbackMemory.subtitleDelayMillis(session, detail.item.id, version.id),
        )
        this.playing = playing
        wantedAudio = audioIndex
        wantedSubtitle = when (val index = target.subtitleStreamIndex) {
            null -> automaticSubtitle
            PlaybackRequest.SUBTITLES_OFF -> null
            else -> index
        }
        wantedSecondary = remembered?.secondarySubtitleIn(fileVersion, wantedSubtitle)
        // 手机上点播时总会带着轨道。既不是 Koi 会选的、也不是服务器默认的，才是用户特意选的，接下来几集也照着选
        wantedAudio?.let { if (it != automaticAudio && it != version.initialAudio()) choices.audio(playing, it) }
        if (wantedSubtitle != automaticSubtitle && wantedSubtitle != version.initialSubtitle()) choices.subtitle(playing, wantedSubtitle)

        if (quality == null) quality = settings.defaultQuality
        if (audioDelayMillis == null) audioDelayMillis = settings.audioDelayMillis
        playing.autoQuality = AutoQuality.choose(version, bandwidth, canTranscodeVideo)
        secondaryPosition = settings.secondarySubtitlePosition
        passthrough = settings.audioPassthrough
        dolbyDigital = settings.dolbyDigitalOutput
        tuning = PlaybackTuning(settings.subtitleResolution, settings.bufferSize, settings.pcmChannels)
        val plan = plan(playing, wantedAudio)
        val choice = when (val result = sources.choose(session, playing.id, plan)) {
            is SourceChoice.Ready -> result
            is SourceChoice.Failed -> when (result.error) {
                ServerError.SESSION_EXPIRED -> {
                    expireSession()
                    return
                }
                // 服务器不肯转码时还是试试直接播放，设备的解码器可能比判断的强；真解不了时出错再提示
                else -> {
                    if (result.error == ServerError.TRANSCODE_NOT_ALLOWED && result.fromServer) transcodeDenied(session)
                    playing.transcodeError = result.error
                    playing.autoQuality = null
                    sources.directAnyway(session, playing.id, plan)
                }
            }
        }
        useSource(choice)
        val chapters = detail.chapters
        val runTime = detail.item.runTimeMillis
        loadThumbnails(session, playing.id, version)
        val displayTarget = displayTarget(version, settings)
        // 上一个片子换过显示模式时，这一个不用换也要换回播放前的
        val switchDisplay = displayTarget != null || this.displayTarget != null
        displayModeJob?.cancel()
        holdForDisplay = switchDisplay
        (mediaSession ?: newMediaSession().also { mediaSession = it }).show(detail.item, settings.seekSeconds, queue)
        val startPosition = if (target.exactPosition) {
            target.startPositionMillis
        } else {
            ResumeRewind.startPosition(target.startPositionMillis, settings.resumeRewindSeconds)
        }
        resumeRewindSeconds = settings.resumeRewindSeconds
        val softwareDecoding = sources.softwareDecoding(version)
        startPlayer(playing, choice.source, startPosition)
        _uiState.value = PlayerUiState.Ready(
            item = detail.item,
            overview = detail.overview?.trim()?.ifEmpty { null },
            wantsToPlay = wantsToPlay(),
            audioOptions = audioOptions(version, trackMatch, isServerStream, canSwitchViaServer),
            subtitleOptions = subtitleOptions(version, trackMatch),
            serverStream = serverStreamInfo(choice),
            contentFrameRate = displayTarget?.frameRate,
            version = version,
            chapters = chapters,
            localSubtitles = uploaded.files,
            // 先按章节名推断，服务器的片段到了再换
            skipSegments = SkipSegments.resolve(emptyList(), chapters, runTime),
            skipPreferences = settings.skipPreferences,
            pauseInfo = settings.pauseInfo,
            subtitlesInBlackBar = settings.subtitlesInBlackBar,
            trickplay = thumbnails?.info,
            queuedPrevious = queue.hasPrevious,
            queuedNext = queue.hasNext,
            subtitleDelayMillis = playing.subtitleDelayMillis,
            playbackSpeed = playbackSpeed,
            pictureSize = playing.pictureSize,
            videoDecoding = playing.videoDecoding,
            softwareDecoding = softwareDecoding,
            volumeBoostDb = playing.volumeBoostDb,
            nightMode = nightMode,
            dialogueBoost = dialogueBoost,
            subtitleLook = subtitleLook,
            audioDelayMillis = audioDelayMillis ?: 0,
            sleepTimer = sleep.timer,
            textSubtitleStyle = settings.textSubtitleStyle,
            quality = currentQuality,
            qualityOptions = qualityOptions(version),
            transcodeAllowed = !playing.serverRefused,
            bandwidth = bandwidth,
            autoQuality = playing.autoQuality != null,
            frameRateSwitch = when {
                displayTarget != null -> FrameRateSwitch.Pending
                settings.autoFrameRate -> FrameRateSwitch.UnknownFrameRate
                else -> FrameRateSwitch.Disabled
            },
            remoteSubtitlesAllowed = session.permissions?.remoteSubtitles == true,
        )
        lastReady = _uiState.value as PlayerUiState.Ready
        if (switchDisplay) switchDisplayMode(displayTarget)
        val lowered = playing.autoQuality
        noticeWhenStarted = when {
            queue.hasSkipped -> PlayerNotice.QUEUE_ITEM_SKIPPED
            lowered != null && lowered != noticedAutoQuality -> PlayerNotice.BANDWIDTH_LOWERED
            else -> null
        }
        queue = queue.started()
        noticedAutoQuality = lowered
        loadSegments(session, detail, chapters, runTime)
        findNext(session, detail.item)
        loadSeasonEpisodes(session, detail.item)
        if (progressJob == null) {
            progressJob = viewModelScope.launch {
                while (isActive) {
                    delay(PROGRESS_INTERVAL_MS)
                    if (started && exoPlayer?.isPlaying == true) report(PlaybackService::reportProgress)
                }
            }
        }
    }

    /** 按现在的画质播 [version] 要什么样的显示模式；设置里都关着、或者服务器没给视频信息时为 null。 */
    private fun displayTarget(version: MediaVersion, settings: PlaybackSettings): DisplayTarget? {
        // 选了较低的画质时，服务器转出来的画面不超过它的上限
        val size = version.video?.takeIf { settings.matchResolution }
        val target = DisplayTarget(
            frameRate = version.video?.frameRate?.takeIf { settings.autoFrameRate && it in RefreshRateMatcher.FRAME_RATE_RANGE },
            width = size?.width?.let { minOf(it, currentQuality.maxWidth ?: it) },
            height = size?.height?.let { minOf(it, currentQuality.maxHeight ?: it) },
        )
        return target.takeIf { it.frameRate != null || it.width != null }
    }

    /**
     * 请播放页把屏幕换成适合 [target] 的显示模式（为 null 时换回播放前的），换好（或者不用换、换不了）再开始播放。
     * 换的时候电视要黑屏一两秒，这期间播放器照样加载，不会白等。播放页一直没回应时也照常开始。
     */
    private fun switchDisplayMode(target: DisplayTarget?) {
        val request = DisplayModeRequest(target)
        displayTarget = target
        displayModeJob?.cancel()
        displayModeJob = viewModelScope.launch {
            _displayModeRequest.value = request
            val result = withTimeoutOrNull(DISPLAY_MODE_TIMEOUT_MS) { request.result.await() }
                ?: FrameRateSwitch.NotApplied(refreshRate = null)
            holdForDisplay = false
            showPlayPause()
            if (target != null) updateReady { it.copy(frameRateSwitch = result) }
            // 跟着一起看的组时等组让大家一起开始
            if (!group.following && !startPaused) exoPlayer?.playWhenReady = true
        }
    }

    /** 按现在选的画质、解码方式播 [playing]，见 [SourceChooser]。 */
    private suspend fun plan(playing: PlayingItem, audioIndex: Int?) = PlayPlan(
        version = playing.version,
        audioIndex = audioIndex,
        quality = currentQuality,
        loweredForBandwidth = playing.autoQuality != null,
        decoding = if (playing.softwareFallback) VideoDecoding.SOFTWARE else playing.videoDecoding,
        hdrMode = playbackSettings.settings.first().hdrVideo,
        permissions = permissions,
        serverRefused = playing.serverRefused,
        failure = playing.decodeFailure,
    )

    /** 换成 [choice]。旧的播放器要先放掉，这次播放的标识跟着换：转码时用服务器给的，服务器靠它找到转码任务。 */
    private fun useSource(choice: SourceChoice.Ready) {
        source = choice.source
        convertHdr = choice.convertHdr
        softwareVideo = choice.softwareVideo
        playSessionId = choice.source.playSessionId ?: UUID.randomUUID().toString()
    }

    private fun serverStreamInfo(choice: SourceChoice.Ready): ServerStreamInfo? =
        choice.reason?.let { ServerStreamInfo(choice.source.remux, it) }

    /** 现在显示的字幕；播放器还没读出文件里的轨道时是想要的那条。 */
    private fun currentSubtitle(): Int? =
        if (initialTracksApplied) (_uiState.value as? PlayerUiState.Ready)?.selectedSubtitle else wantedSubtitle

    /** 现在播的音轨，同上。 */
    private fun currentAudio(): Int? =
        if (initialTracksApplied) (_uiState.value as? PlayerUiState.Ready)?.selectedAudio else wantedAudio

    private fun currentSecondary(): Int? =
        if (initialTracksApplied) (_uiState.value as? PlayerUiState.Ready)?.selectedSecondarySubtitle else wantedSecondary

    /**
     * 从当前位置换一种方式接着播，音轨换成 [audioIndex]、字幕换成 [subtitle] 和 [secondary]（默认不变）：
     * 重新判断能不能直接播放，不能就请服务器转码。拿到新地址再换播放器，调用 [onSuccess]；
     * 请求失败时旧的播放器不动，画质退回原来的，调用 [onFailure]。
     * 请求要等一会儿，这期间旧的播放器还在播、字幕也可能换了，位置和字幕都在换的那一刻才取。
     */
    private fun switchSource(
        audioIndex: Int?,
        subtitle: () -> Int? = ::currentSubtitle,
        secondary: () -> Int? = ::currentSecondary,
        onSuccess: () -> Unit = {},
        onFailure: (ServerError) -> Unit = ::showTranscodeError,
    ) {
        val playing = playing ?: return
        val version = playing.version
        updateReady { it.copy(isBuffering = true) }
        qualityJob?.cancel()
        switchJob?.cancel()
        switchingAudio = false
        switchRequest = SwitchRequest(audioIndex, subtitle, secondary, onSuccess, onFailure)
        switchJob = viewModelScope.launch {
            when (val result = sources.choose(playing.session, playing.id, plan(playing, audioIndex.forServer()))) {
                is SourceChoice.Ready -> {
                    // 换了画质，视频大小可能跟着变
                    val display = displayTarget(version, playbackSettings.settings.first())
                    val paused = !group.following && if (holdForDisplay) startPaused else exoPlayer?.playWhenReady == false
                    val position = _playback.value?.positionMillis ?: target.startPositionMillis
                    // 同一个片子，字体不变：交给新的播放器，不用再下载（重新下载时字体多就要等一两分钟才有字幕）
                    val carriedFonts = _playback.value?.loadedFonts().orEmpty()
                    val newSubtitle = subtitle()
                    val newSecondary = secondary()
                    playing.qualityBeforeSwitch = null
                    if (result.reason != null) playing.transcodeError = null
                    releaseCurrent()
                    if (display != displayTarget) holdForDisplay = true
                    wantedAudio = audioIndex.forServer()
                    wantedSubtitle = newSubtitle
                    wantedSecondary = newSecondary
                    useSource(result)
                    startPlayer(playing, result.source, position, carriedFonts, paused)
                    updateReady { it.copy(error = null, serverStream = serverStreamInfo(result)) }
                    if (display != displayTarget) switchDisplayMode(display)
                    onSuccess()
                }
                is SourceChoice.Failed -> {
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        expireSession()
                    } else {
                        playing.transcodeError = result.error
                        if (result.error == ServerError.TRANSCODE_NOT_ALLOWED && result.fromServer) transcodeDenied(playing.session)
                        playing.qualityBeforeSwitch?.let { before ->
                            quality = before.quality
                            playing.autoQuality = before.auto
                        }
                        playing.qualityBeforeSwitch = null
                        updateReady {
                            it.copy(
                                isBuffering = exoPlayer?.playbackState == Player.STATE_BUFFERING,
                                quality = currentQuality,
                                autoQuality = playing.autoQuality != null,
                                audioOptions = audioOptions(version, trackMatch, isServerStream, canSwitchViaServer),
                                qualityOptions = qualityOptions(version),
                                transcodeAllowed = !playing.serverRefused,
                            )
                        }
                        onFailure(result.error)
                    }
                }
            }
        }
    }

    /** 换画质、换音轨失败：原来的播放器还在播，只提示一下，不挡住画面。 */
    private fun showTranscodeError(error: ServerError) {
        updateReady { it.copy(switchError = error) }
        showNotice(PlayerNotice.SWITCH_FAILED)
    }

    /** 服务器标了片段就换成服务器的；取不到时继续用章节名推断的。详情里已经带着时不再问服务器。 */
    private fun loadSegments(session: Session, detail: ItemDetail, chapters: List<Chapter>, runTime: Long?) {
        segmentsJob?.cancel()
        segmentsJob = viewModelScope.launch {
            val server = detail.segments
                ?: (playbackService.mediaSegments(session, detail.item.id) as? ServerResult.Success)?.value.orEmpty()
            if (server.isNotEmpty()) updateReady { it.copy(skipSegments = SkipSegments.resolve(server, chapters, runTime)) }
        }
    }

    /**
     * 跳过 [segment]：跳到它结束的地方。片段一直到片尾时（片尾曲、预告），设置里开着自动播放下一集、
     * 也有下一集时直接播下一集，否则跳到片尾，当作播完了。
     */
    override fun skip(segment: MediaSegment) = skip(segment, undo = null)

    /** 紧接着 [chosen] 的片段设成自动跳过时一起跳。[undo] 是自动跳过时用来撤销的位置：换到了下一集时，等下一集开始播放再接着提示怎么撤销。 */
    private fun skip(chosen: MediaSegment, undo: AutoSkipped?) {
        val player = exoPlayer ?: return
        val ready = _uiState.value as? PlayerUiState.Ready ?: return
        val segment = SkipSegments.withFollowing(chosen, ready.skipSegments, ready.skipPreferences)
        val duration = player.duration.takeIf { it != C.TIME_UNSET }
        if (duration == null || segment.endMillis < duration - SKIP_TO_END_TOLERANCE_MS) {
            seekTo(segment.endMillis)
            return
        }
        // 睡眠定时选了“本集结束”：跳过片尾就是这一集看完了。组里的其他人照常接着看
        if (endsHere) {
            skippedToEnd = true
            stopForSleep()
            return
        }
        if (groupNext()) return
        val playing = playing
        viewModelScope.launch {
            val next = upNext.awaitAutoPlay()
            if (this@PlayerViewModel.playing !== playing) return@launch
            if (next != null) {
                skippedToEnd = true
                queueBeforeSkip = queue
                // 等的时候可能跟上了一起看的组
                if (!groupNext()) startNext(next)
                autoSkippedWhenStarted = undo
            } else {
                seekTo(duration)
            }
        }
    }

    /**
     * 跳到上一句或下一句（[next]）字幕。上一句没读到时（刚从中间开始播）后退几秒，一样能重听；
     * 没有下一句时提示。
     */
    override fun seekToSubtitleLine(next: Boolean) {
        val playback = _playback.value ?: return
        lineSeekJob?.cancel()
        lineSeekJob = viewModelScope.launch {
            val target = playback.subtitleLinePosition(next)
            if (_playback.value !== playback) return@launch
            when {
                target != null -> seekTo(target)
                next -> showNotice(PlayerNotice.NO_SUBTITLE_LINE)
                else -> seekTo((playback.player.currentPosition - REPLAY_FALLBACK_MS).coerceAtLeast(0))
            }
        }
    }

    /**
     * 按设置自动跳过 [segment]。跟着一起看的组时返回 false，改成提示：跳转是整个组一起的，
     * 不能因为一个人的设置带着大家跳。
     */
    override fun autoSkip(segment: MediaSegment): Boolean {
        val ready = _uiState.value as? PlayerUiState.Ready ?: return false
        val player = exoPlayer ?: return false
        if (group.following) return false
        val skipped = AutoSkipped(segment.type, ready.item.id, player.currentPosition)
        showAutoSkipped(skipped)
        skip(segment, undo = skipped)
        return true
    }

    private fun showAutoSkipped(skipped: AutoSkipped) {
        autoSkippedJob?.cancel()
        updateReady { it.copy(autoSkipped = skipped) }
        autoSkippedJob = viewModelScope.launch {
            delay(LONG_NOTICE_MS)
            updateReady { it.copy(autoSkipped = null) }
        }
    }

    /** 撤销刚才的自动跳过，回到跳过前的位置；已经换到下一集时换回来。 */
    override fun undoAutoSkip() {
        val skipped = (_uiState.value as? PlayerUiState.Ready)?.autoSkipped ?: return
        autoSkippedJob?.cancel()
        updateReady { it.copy(autoSkipped = null) }
        if (skipped.itemId == playing?.id) {
            seekTo(skipped.positionMillis)
        } else {
            playRequest(
                PlaybackRequest(itemId = skipped.itemId, startPositionMillis = skipped.positionMillis, exactPosition = true),
                queueBeforeSkip ?: queue,
            )
        }
    }

    /** 准备拖动预览的缩略图。详情里没带着时另外问服务器，问到了再显示，不耽误开始播放。 */
    private fun loadThumbnails(session: Session, itemId: String, version: MediaVersion) {
        fun use(options: List<TrickplayInfo>) {
            thumbnails = TrickplayGrid.choose(options)?.let { info ->
                TrickplayThumbnails(info, viewModelScope) { index ->
                    (playbackService.trickplayTile(session, itemId, version.id, info.width, index) as? ServerResult.Success)?.value
                }
            }
        }
        thumbnailsJob?.cancel()
        use(version.trickplay.orEmpty())
        if (version.trickplay != null) return
        thumbnailsJob = viewModelScope.launch {
            use((playbackService.trickplay(session, itemId) as? ServerResult.Success)?.value.orEmpty())
            updateReady { if (it.item.id == itemId) it.copy(trickplay = thumbnails?.info) else it }
        }
    }

    /** 第 [thumbnailIndex] 张拖动预览缩略图；没有或者取不到时为 null。 */
    override suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap? = thumbnails?.thumbnail(thumbnailIndex)

    /** 读不到（出错、令牌失效）时控制栏下方没有“本季剧集”那一排，不提示。 */
    private fun loadSeasonEpisodes(session: Session, item: MediaItem) {
        seasonEpisodesJob?.cancel()
        val seriesId = item.seriesId
        val seasonId = item.seasonId
        if (item.type != MediaType.EPISODE || seriesId == null || seasonId == null) return
        seasonEpisodesJob = viewModelScope.launch {
            val episodes = (libraryService.episodes(session, seriesId, seasonId) as? ServerResult.Success)?.value
                ?: return@launch
            updateReady { if (it.item.id == item.id) it.copy(seasonEpisodes = episodes) else it }
        }
    }

    /**
     * 控制栏下方“本季剧集”里选了一集：跟着一起看的组时让整个组换过去，否则自己换过去，
     * 从那一集上次看到的地方开始。选的是正在播的这一集时不动。有播放队列时，放完选的这一集队列接着放。
     */
    override fun playSeasonEpisode(episode: MediaItem) {
        val current = (_uiState.value as? PlayerUiState.Ready)?.item ?: return
        if (episode.id == current.id) return
        val request = PlaybackRequest(itemId = episode.id, startPositionMillis = episode.resumePositionMillis ?: 0)
        if (group.playItem(request)) return
        startItem(episode, queue.visit(episode.id))
    }

    /** 播完了：设置里开着自动播放、也有下一集（或者合集里的下一部）时马上接着播，否则退出。 */
    private fun onEnded() {
        if (_uiState.value !is PlayerUiState.Ready) {
            _uiState.value = PlayerUiState.Finished
            return
        }
        // 睡眠定时选了“本集结束”：不播下一集，组里的其他人照常接着看
        if (endsHere) {
            stopForSleep()
            return
        }
        // 跟着一起看的组：组的播放列表还有下一项就让组换过去（每个人都会发，服务器只换一次），没有就退出
        group.next()?.let { moved ->
            if (!moved) _uiState.value = PlayerUiState.Finished
            return
        }
        if (endedJob?.isActive == true) return
        endedJob = viewModelScope.launch {
            val next = upNext.awaitAutoPlay()
            if (next != null) startNext(next) else _uiState.value = PlayerUiState.Finished
        }
    }

    /** 新建播放器并开始加载。轨道要等文件头读出来后在 [onTracks] 里按 [wantedAudio] 和 [wantedSubtitle] 选。 */
    private fun startPlayer(
        playing: PlayingItem,
        source: PlaybackSource,
        positionMillis: Long,
        carriedFonts: List<LoadedFont> = emptyList(),
        paused: Boolean = false,
    ) {
        startPaused = paused
        if (!paused) pausedAtMillis = null
        trackMatch = TrackMatch(emptyMap(), emptyMap())
        initialTracksApplied = false
        // ASS 字幕缺字体时的字形在这里定，播放中换字幕不变
        val subtitleVariant = playing.version.subtitleTracks.firstOrNull { it.index == wantedSubtitle }?.cjkVariant()
        val playback = playerFactory.create(
            serverUrl = playing.session.server.baseUrl,
            httpHeaders = source.headers,
            subtitleVariant = subtitleVariant,
            fonts = source.fonts,
            carriedFonts = carriedFonts,
            serverId = playing.session.server.id,
            substituteRules = substituteRules,
            convertHdr = convertHdr,
            softwareVideo = softwareVideo,
            passthrough = passthrough,
            dolbyDigital = dolbyDigital,
            tuning = tuning,
            preloaded = preloadedVideo,
        )
        preloadedVideo = null
        playback.subtitleDelayMillis = playing.subtitleDelayMillis
        playback.playbackSpeed = playbackSpeed
        playback.nightMode = nightMode
        playback.dialogueBoost = dialogueBoost
        playback.volumeBoostDb = playing.volumeBoostDb
        playback.subtitleLook = subtitleLook
        playback.audioDelayMillis = audioDelayMillis ?: 0
        playback.secondarySubtitlePosition = secondaryPosition
        playback.onSoftwareDecodeTooSlow = ::onSoftwareDecodeTooSlow
        val player = playback.player
        player.addListener(listener)
        player.setMediaItem(source.toMedia3Item(playing.id, playing.localSubtitles.files), positionMillis)
        player.prepare()
        group.onPlayerCreated()
        // 跟着一起看的组时先不播放，缓冲好了等组让大家一起开始
        player.playWhenReady = !holdForDisplay && !group.following && !startPaused
        _playback.value = playback
        showPlayPause()
        mediaSession?.player = player
    }

    private fun onTracks(tracks: Tracks) {
        val version = playing?.version ?: return
        // 还没读出文件里的轨道
        if (tracks.groups.isEmpty()) return
        // 设备说解不了文件里的视频：判断时没发现，换成转码；转不了时报错，不能只放声音、没有画面
        if (tracks.hasOnlyUnsupportedVideo()) {
            onDecodeFailure(DecodeFailure(video = true, audio = false), PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
            return
        }
        val layout = if (isServerStream) TrackLayout.ServerStream(source?.audioIndex) else TrackLayout.OriginalFile
        // 第二条字幕也被播放器标成选中，认第一条时去掉它
        val primaryTracks = _playback.value?.primaryTracks(tracks) ?: tracks
        trackMatch = TrackMatcher.match(version, primaryTracks.toPlayerTracks(), layout)
        if (!initialTracksApplied) {
            initialTracksApplied = true
            applyAudio(wantedAudio)
            applySubtitle(wantedSubtitle)
            applySecondary(wantedSecondary)
        }
        val before = _uiState.value as? PlayerUiState.Ready
        updateReady {
            it.copy(
                audioOptions = audioOptions(version, trackMatch, isServerStream, canSwitchViaServer),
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

    /** 第二条字幕不能显示时就不显示。 */
    private fun applySecondary(index: Int?) {
        val playback = _playback.value ?: return
        val track = index?.let { trackMatch.subtitles[it] }?.takeIf { it.supported }
        playback.selectSecondarySubtitle(track)
        updateReady { it.copy(selectedSecondarySubtitle = if (track != null) index else null) }
    }

    private fun onPlaybackError(error: PlaybackException) {
        if (error.isUnauthorized()) {
            onUnauthorized(error.errorCode)
            return
        }
        val failure = error.decodeFailure()
        if (failure != null) onDecodeFailure(failure, error.errorCode) else showPlaybackError(error.errorCode)
    }

    /** 解码出错：直接播放时先请服务器转码，转不了再用 FFmpeg 软解试一次，都不行才报错。 */
    private fun onDecodeFailure(failure: DecodeFailure, errorCode: Int) {
        val playing = playing ?: return
        when {
            // 已经在换了
            switchJob?.isActive == true && (playing.decodeFailure != null || playing.softwareFallback) -> Unit
            isServerStream -> showPlaybackError(errorCode)
            playing.decodeFailure == null && !playing.serverRefused -> fallBackToTranscode(playing, failure, errorCode)
            else -> trySoftwareDecoding(playing, failure, errorCode)
        }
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
        updateReady {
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
     * FFmpeg 软解视频跟不上：记下这类视频，以后直接交给服务器。账号能转码视频时从当前位置改由服务器转码，
     * 请求不到或不能转码时接着在本机播，提示一次可能卡顿。
     */
    private fun onSoftwareDecodeTooSlow(key: String) {
        applicationScope.launch { playbackSettings.update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + key) } }
        reportIssue(PlaybackIssueKind.SOFTWARE_DECODE_TOO_SLOW)
        val playing = playing ?: return
        if (canTranscodeVideo == false || playing.decodeFailure != null || playing.serverRefused) {
            noticeSlowDecoding(playing)
            return
        }
        playing.decodeFailure = DecodeFailure(video = true, audio = false, tooSlow = true)
        noticeWhenStarted = PlayerNotice.SLOW_DECODING_TRANSCODED
        val audio = (_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio
        switchSource(audio) {
            // 原来的播放器还在播，不报错
            playing.decodeFailure = null
            noticeWhenStarted = null
            noticeSlowDecoding(playing)
        }
    }

    private fun noticeSlowDecoding(playing: PlayingItem) {
        if (playing.slowDecodingNoticed) return
        playing.slowDecodingNoticed = true
        showNotice(PlayerNotice.SLOW_DECODING, LONG_NOTICE_MS)
    }

    /** 直接播放解码出错：从出错的位置换成转码接着播。转码也请求不到时试 FFmpeg 软解。 */
    private fun fallBackToTranscode(playing: PlayingItem, failure: DecodeFailure, errorCode: Int) {
        reportIssue(
            PlaybackIssueKind.DECODE_FALLBACK,
            errorCode,
            mapOf("failure.video" to failure.video.toString(), "failure.audio" to failure.audio.toString()),
        )
        playing.decodeFailure = failure
        val audio = (_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio
        switchSource(audio) { trySoftwareDecoding(playing, failure, errorCode) }
    }

    /** 服务器帮不上忙：视频是设备的解码器出错、FFmpeg 能解的，从出错的位置改用软解，否则报错。 */
    private fun trySoftwareDecoding(playing: PlayingItem, failure: DecodeFailure, errorCode: Int) {
        if (!failure.video || softwareVideo || playing.softwareFallback) {
            showPlaybackError(errorCode)
            return
        }
        playing.softwareFallback = true
        softwareCheckJob = viewModelScope.launch {
            val ability = sources.softwareDecoding(playing.version)
            if (this@PlayerViewModel.playing !== playing) return@launch
            if (ability == DecodingAbility.UNSUPPORTED) {
                showPlaybackError(errorCode)
                return@launch
            }
            playing.decodeFailure = null
            switchSource(currentAudio()) { showPlaybackError(errorCode) }
        }
    }

    /**
     * 视频地址返回 401：令牌可能失效了，也可能只是这个地址不让看，或者服务器前面的代理不放行。
     * 再问一次服务器，确实失效才退出账号，否则当作普通的播放错误。
     */
    private fun onUnauthorized(errorCode: Int) {
        val session = playing?.session
        val playback = _playback.value
        viewModelScope.launch {
            val account = session?.let { playbackService.account(it) }
            when {
                (account as? ServerResult.Failure)?.error == ServerError.SESSION_EXPIRED -> expireSession(session)
                // 问的这会儿已经换了集或者重试了，出错的那个播放器不在了
                _playback.value === playback -> showPlaybackError(errorCode)
            }
        }
    }

    /** 登录失效：删掉会话后退出播放，主页面会回到登录。 */
    private suspend fun expireSession(session: Session? = playing?.session) {
        session?.let { sessionRepository.expire(it.key) }
        _uiState.value = PlayerUiState.Finished
    }

    private fun currentReport(positionMillis: Long, isPaused: Boolean): PlaybackReport? {
        val playing = playing ?: return null
        val ready = readyForCurrentItem()
        val durationMillis = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET }
        return PlaybackReport(
            itemId = playing.id,
            mediaSourceId = playing.version.id,
            playSessionId = playSessionId,
            positionMillis = filmParts?.reportedPosition(playing.id, positionMillis, durationMillis) ?: positionMillis,
            isPaused = isPaused,
            audioStreamIndex = ready?.selectedAudio.forServer(),
            subtitleStreamIndex = ready?.selectedSubtitle.forServer(),
            playMethod = source?.method ?: PlayMethod.DIRECT_PLAY,
            queuedItem = queue.current,
        )
    }

    /** 报告失败不影响播放，不处理。 */
    private fun report(send: suspend PlaybackService.(Session, PlaybackReport) -> ServerResult<Unit>) {
        val playback = _playback.value ?: return
        val session = playing?.session ?: return
        val report = currentReport(playback.positionMillis, isPaused = !playback.player.isPlaying) ?: return
        // 队列可能很长，变了才带上。等着发的那条可能被更新的进度顶掉，报成了才算服务器知道了
        val items = queue.items
        val changed = report.copy(queue = items.takeIf { it !== reportedQueue })
        progressReports.send {
            val sent = playbackService.send(session, changed) is ServerResult.Success
            // 已经换成别的了就不记：每个开始播放时都重新带上队列
            if (sent && _playback.value === playback) reportedQueue = items
        }
    }

    private inline fun updateReady(transform: (PlayerUiState.Ready) -> PlayerUiState.Ready) {
        _uiState.update { if (it is PlayerUiState.Ready) transform(it) else it }
        (_uiState.value as? PlayerUiState.Ready)?.let { lastReady = it }
    }

    /** 正在播放的这一集的界面状态；已经变成 Finished 时用播完前的那个。 */
    private fun readyForCurrentItem(): PlayerUiState.Ready? =
        _uiState.value as? PlayerUiState.Ready ?: lastReady?.takeIf { it.item.id == playing?.id }

    /** 用户开了错误报告时报告一次播放问题，带上格式和解码情况。在主线程上调用，要在放掉播放器之前。 */
    private fun reportIssue(kind: PlaybackIssueKind, errorCode: Int? = null, extra: Map<String, String> = emptyMap()) {
        if (telemetry.consent.value != TelemetryConsent.ENABLED) return
        val snapshot = _playback.value?.diagnostics?.snapshot()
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
        progressJob?.cancel()
        switchJob?.cancel()
        releaseCurrent()
        mediaSession?.release()
    }

    /** 记下 [playback] 里找不到、用了替代字体的字体，设置的字幕字体页里可以给它们单独指定替代字体。要在放掉播放器之前取。 */
    private fun recordMissingFonts(playback: KoiPlayback) {
        val account = playing?.session?.key ?: return
        val item = readyForCurrentItem()?.item ?: return
        val names = playback.fontSubstitutions().filterNot { it.partial }.map { it.requested }
        if (names.isEmpty()) return
        // 和界面语言无关的写法：记下来以后，换了界面语言也照样显示
        val title = item.seriesName?.let { "$it - ${item.name}" } ?: item.name
        applicationScope.launch { fontRules.recordMissing(account, names, title) }
    }

    /** 放掉 [playback]，先记下它缺的字体、字幕有没有降级。 */
    private fun dispose(playback: KoiPlayback) {
        frameSteps.reset()
        if (playback.player.isPlaying) movedAtMillis = System.currentTimeMillis()
        playback.player.removeListener(listener)
        mediaSession?.player = null
        recordMissingFonts(playback)
        if (playback.diagnostics.snapshot().subtitleStruggled()) reportIssue(PlaybackIssueKind.SUBTITLE_DEGRADED)
        playback.release()
    }

    /** 结束这一集：放掉播放器，在应用级作用域里报告播放结束，页面关了也能报告完。 */
    private fun releaseCurrent() {
        val playback = _playback.value ?: return
        val player = playback.player
        // 播完、跳过片尾时报告片长，服务器据此标记为已看
        val finished = player.playbackState == Player.STATE_ENDED || skippedToEnd
        if (skippedToEnd) movedAtMillis = System.currentTimeMillis()
        skippedToEnd = false
        val position = if (finished && player.duration != C.TIME_UNSET) {
            player.duration
        } else {
            playback.positionMillis
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET }
        val report = currentReport(position, isPaused = true)
        val item = readyForCurrentItem()?.item
        val parentIds = item?.let { setOfNotNull(it.seasonId, it.seriesId, it.part?.filmId) }.orEmpty()
        val filmCompleted = report?.let { filmParts?.completion(it, duration) }
        // 分成几段的单集，看完最后一段才算看完
        val watchedThrough = (finished || isWatchedThrough(position, item?.runTimeMillis ?: duration)) && filmParts?.next(playing?.id.orEmpty()) == null
        dispose(playback)
        _playback.value = null
        val movedAt = movedAtMillis ?: System.currentTimeMillis()
        movedAtMillis = null

        val session = playing?.session
        val wasStarted = started
        started = false
        reportedQueue = null
        val unfinished = progressReports.finish()
        if (wasStarted && session != null && report != null) {
            // 报告结束时服务器也会停掉这次播放的转码
            applicationScope.launch {
                // 报告完各页面就会刷新，重看到哪一集要先记下
                item?.let { rewatches.played(session, it, watchedThrough) }
                stoppedReports.report(session, report, movedAt, parentIds, unfinished)
                filmCompleted?.let { stoppedReports.report(session, it, movedAt) }
            }
        } else if (session != null && isServerStream) {
            // 还没开始播放就退出或换掉了，服务器不知道这次播放结束，单独让它停掉转码
            val playSessionId = playSessionId
            applicationScope.launch { playbackService.stopTranscode(session, playSessionId) }
        }
    }

    private companion object {
        /** Jellyfin 网页端也是大约 10 秒报告一次。 */
        const val PROGRESS_INTERVAL_MS = 10_000L

        /** 播放页切换刷新率最多等这么久（等系统换好约 5 秒，再等电视出画面）。 */
        const val DISPLAY_MODE_TIMEOUT_MS = 8_000L

        /** 顶部提示显示这么久。 */
        const val NOTICE_MS = 3_000L

        /** 字多的提示多显示一会儿。 */
        const val LONG_NOTICE_MS = 6_000L

        /** 手机发来的消息显示多久：没说时用默认的，太短太长都限制一下。 */
        const val REMOTE_MESSAGE_MS = 5_000L
        const val REMOTE_MESSAGE_MIN_MS = 2_000L
        const val REMOTE_MESSAGE_MAX_MS = 30_000L

        /** 片段结束离片尾不到这么久时，跳过它就等于播完。 */
        const val SKIP_TO_END_TOLERANCE_MS = 5_000L

        /** 找不到上一句字幕时后退这么多。 */
        const val REPLAY_FALLBACK_MS = 5_000L

        /** 字幕延迟最多前后各调这么多；再多多半是字幕对应的不是这个版本。 */
        const val MAX_SUBTITLE_DELAY_MS = 60_000L

        /** 停止调整字幕时间、音画同步这么久后才存下。 */
        const val DELAY_SAVE_DELAY_MS = 1_000L
    }
}
