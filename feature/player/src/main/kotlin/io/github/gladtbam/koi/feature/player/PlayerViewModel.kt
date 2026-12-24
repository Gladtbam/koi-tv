package io.github.gladtbam.koi.feature.player

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.HttpDataSource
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
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.TranscodePermission
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.data.closestIn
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
import io.github.gladtbam.koi.core.model.ItemDetail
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
import io.github.gladtbam.koi.core.model.qualityOptions
import io.github.gladtbam.koi.core.model.toPlaybackRequest
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodeOptions
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.LoadedFont
import io.github.gladtbam.koi.player.engine.PreloadedVideo
import io.github.gladtbam.koi.player.engine.TrackLayout
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher
import io.github.gladtbam.koi.player.engine.TranscodeReason
import io.github.gladtbam.koi.player.engine.decodeFailure
import io.github.gladtbam.koi.player.engine.mimeType
import io.github.gladtbam.koi.player.engine.selectAudioTrack
import io.github.gladtbam.koi.player.engine.selectSubtitleTrack
import io.github.gladtbam.koi.player.engine.toPlayerTracks
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    syncPlay: SyncPlay,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel() {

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

    private val exoPlayer: ExoPlayer? get() = _playback.value?.player
    private var session: Session? = null
    private var version: MediaVersion? = null
    private var source: PlaybackSource? = null

    /** 从手机传来的、这一集能用的字幕，已经加在 [version] 的字幕里。 */
    private var itemSubtitles = ItemSubtitles.EMPTY

    /** 没有为这一集单独选过时会用的字幕：删掉正在用的那条传来的字幕后换成它。 */
    private var automaticSubtitle: Int? = null

    private val subtitlePage = LanPageController(subtitleUploads, viewModelScope)

    /** 收字幕的局域网网页，只在“从手机添加字幕”面板显示时开着。 */
    val subtitlePageState: StateFlow<LanPageState> = subtitlePage.state

    /** 这次播放让本机的解码器把 HDR 转成 SDR，见 [HdrOutput.SDR_ON_DEVICE]。 */
    private var convertHdr = false

    /** 现在的播放器先用 FFmpeg 软解视频。 */
    private var softwareVideo = false
    private var itemId: String? = null

    /** 正在播放（或正在加载）的是哪一集、怎么播；还没开始播放就失败时，重试按它重来。 */
    private var target: PlaybackRequest = request

    /** 记音轨和字幕的偏好用的分组，见 [trackPreferenceGroup]。 */
    private var preferenceGroup: String? = null

    /**
     * 播放速度，这次观看内一直用：自动播下一集、换画质、改由服务器转码时照样设上；退出播放页后回到 1。
     * 跟着一起看的组时固定为 1。
     */
    private var playbackSpeed = 1f

    /** 画面比例，按剧记住，换集时重新读。 */
    private var pictureSize = PictureSize.ORIGINAL

    /** 视频由谁解码，按剧记住，见 [selectVideoDecoding]。 */
    private var videoDecoding = VideoDecoding.AUTO

    /** 音量增强的分贝数，按剧记住，见 [setVolumeBoost]。 */
    private var volumeBoostDb = 0

    /** 夜间模式，跟着设置走：音轨面板里切换时改的也是设置，改了马上生效。 */
    private var nightMode = false

    /** 哪些音频直通、多声道要不要转成杜比数字输出，开始播放时从设置读。 */
    private var passthrough = AudioPassthrough()
    private var dolbyDigital = false

    /** 对白增强，和夜间模式一样跟着设置走。 */
    private var dialogueBoost = DialogueBoost.OFF
    private var subtitleLook = SubtitleLook()

    /** 声音相对画面的延迟，对所有视频都一样。第一次加载时从设置读，之后以这里为准，见 [updateAudioDelay]。 */
    private var audioDelayMillis: Long? = null
    private var audioDelaySaveJob: Job? = null

    /** 睡眠定时，这次观看内有效，换集也不变；到时间前 [SleepTimers.PROMPT_SECONDS] 秒提示。 */
    private var sleepTimer: SleepTimer? = null
    private var sleepJob: Job? = null

    /** 这个文件的字幕延迟，换播放器（转码、换音轨）时照样设上。 */
    private var subtitleDelayMillis = 0L
    private var delaySaveJob: Job? = null

    /** 一次播放的标识，开始、进度和结束报告都带上它；换到下一集时换一个。 */
    private var playSessionId = UUID.randomUUID().toString()

    /**
     * 接下来放的那一项，开始播放时就去找好：剧集是下一集；电影是同一合集里的下一部，设置里打开了连播才找。
     * 没有时为 null。
     */
    private var nextItem: MediaItem? = null
    private var nextItemJob: Job? = null
    /** 播完后等找下一集、决定播下一集还是退出。 */
    private var endedJob: Job? = null

    /** 找下一集时服务器出错；按频道键时据此提示，不说成已经是最后一集。 */
    private var nextItemFailed = false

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

    /** 直接播放时解码出错，换成转码；这一集之后都转码，出错的那一路不再原样转发。 */
    private var decodeFailure: DecodeFailure? = null

    /** 这个片子已经提示过本机解码吃力。 */
    private var slowDecodingNoticed = false

    /** 上一次请服务器转码失败的原因，直接播放出错时一起提示。 */
    private var transcodeError: ServerError? = null

    /** 服务器明确不给转这个片子，不再请求。网络断了、超时这类一时的问题不算，下次照样请求。 */
    private val serverRefused: Boolean get() = transcodeError?.isTemporary == false

    /** 硬解出过错，服务器又帮不上忙：这一集改用 FFmpeg 软解，见 [trySoftwareDecoding]。 */
    private var softwareFallback = false

    /** 上一次播放出错的错误代码，重试时又没换成转码就还是显示它。 */
    private var lastErrorCode = PlaybackException.ERROR_CODE_UNSPECIFIED

    /** 换画质还没换好之前的画质：没换成，或者没换好又去换别的时，退回到它。 */
    private class QualityChoice(val quality: StreamQuality?, val auto: StreamQuality?) {
        val current: StreamQuality get() = auto ?: quality ?: StreamQuality.AUTO
    }

    private var qualityBeforeSwitch: QualityChoice? = null
    private var qualityJob: Job? = null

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

    /** 提前读好的下一集，见 [prepareNextItem]。 */
    private class PreparedItem(val session: Session, val detail: ItemDetail, val video: PreloadedVideo?, val atMillis: Long)

    private var prepared: PreparedItem? = null
    private var prepareJob: Job? = null

    /** 接下来要播的视频提前读好的那部分，开始播放时用掉。 */
    private var preloadedVideo: PreloadedVideo? = null

    /** 正在存刚选的音轨、字幕；换集时要等它存好再读。 */
    private var rememberJob: Job? = null

    /** 在线搜索、下载字幕；换一集时取消。 */
    private var remoteSubtitleJob: Job? = null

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
        get() = !serverRefused && permissions.allowsServerStream(reencodeVideo = false)

    /** 播放中在“画质”里手动选过：之后不再按网速自动调整，自动播放的下一集也一样。 */
    private var qualityPicked = false

    /** 开始播放这一集前量的网速（每秒比特）；没量或者没量出来时为 null。 */
    private var bandwidth: Long? = null

    /** 网速不够播放原文件时按网速选的画质，代替原画；网速够或者没量时为 null。 */
    private var autoQuality: StreamQuality? = null

    /** 上次提示过的自动画质；接着播下一集时画质没变就不再提示。 */
    private var noticedAutoQuality: StreamQuality? = null

    /** 真正开始播放时再显示的提示：转码起步要等一会儿，加载时就显示的话没等画面出来就消失了。 */
    private var noticeWhenStarted: PlayerNotice? = null

    /** 自动跳过片尾换到了下一集：下一集开始播放时再显示怎么撤销。 */
    private var autoSkippedWhenStarted: AutoSkipped? = null
    private var autoSkippedJob: Job? = null
    private var lineSeekJob: Job? = null

    private val currentQuality: StreamQuality
        get() = if (canTranscodeVideo == false) StreamQuality.AUTO else autoQuality ?: quality ?: StreamQuality.AUTO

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
            if (reason == Player.DISCONTINUITY_REASON_SEEK && started) report(PlaybackService::reportProgress)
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

            override fun stop() = finishPlayback()
        },
    )

    /** 耳机上的键、语音、手机遥控也说明还有人在看：睡眠定时正在提示的话取消掉，再照常执行。 */
    private inline fun attended(action: () -> Unit) {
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

    /** 第一次播放时先暂停、显示按键说明，返回 true。一起看时不停下来，留到下次播放。 */
    fun openKeyHelp(): Boolean {
        if (keyHelp.seen || group.following) return false
        pause()
        return true
    }

    /** 看过按键说明了，接着播放。 */
    fun closeKeyHelp() {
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
        group.attach()
        load(request)
        viewModelScope.launch { remoteControl.playerCommands().collect(::onRemoteCommand) }
        viewModelScope.launch { subtitleUploads.uploads.collect(::onSubtitlesUploaded) }
    }

    // ---- 播放、暂停、跳转：跟着一起看的组时交给组 ----

    /** 播放页的播放、暂停、跳转都经过这里。 */
    internal val transport: PlayerTransport = object : PlayerTransport {
        override fun play() = this@PlayerViewModel.play()

        override fun pause() = this@PlayerViewModel.pause()

        override fun togglePlay() = this@PlayerViewModel.togglePlay()

        override fun seekTo(positionMillis: Long) = this@PlayerViewModel.seekTo(positionMillis)
    }

    fun play() {
        if (group.play()) return
        val player = exoPlayer ?: return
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

    fun pause() {
        if (group.pause()) return
        if (holdForDisplay) {
            // 正在切换屏幕的显示模式，还没开始播放：记下来，换好以后也停着
            startPaused = true
            showPlayPause()
            return
        }
        exoPlayer?.pause()
    }

    /** 缓冲、断网重连时画面虽然停着，按一下也是暂停：不然缓冲好了会自己播起来。 */
    fun togglePlay() {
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

    fun seekTo(positionMillis: Long) {
        val target = positionMillis.coerceAtLeast(0)
        if (!group.seekTo(target)) exoPlayer?.seekTo(target)
    }

    /** 结束播放，退出播放页；播放器放掉时照常报告进度。 */
    private fun finishPlayback() {
        // 正在换集、换播放方式的也停下，不然加载好了又会播起来
        listOf(endedJob, episodeSwitchJob, loadJob, switchJob, prepareJob).forEach { it?.cancel() }
        _uiState.value = PlayerUiState.Finished
    }

    /** 手机遥控：播放别的、暂停、跳转、换集、换音轨和字幕、停止，以及显示消息。 */
    private fun onRemoteCommand(command: RemoteCommand) {
        if (command !is RemoteCommand.DisplayMessage) dismissSleepPrompt()
        val ready = _uiState.value as? PlayerUiState.Ready
        when (command) {
            is RemoteCommand.Play -> when (command.mode) {
                PlayMode.NOW -> playRequest(command.toPlaybackRequest())
                PlayMode.NEXT, PlayMode.LAST -> showNotice(PlayerNotice.QUEUE_UNSUPPORTED)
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

    fun retry() {
        val old = _playback.value
        val source = source
        val itemId = itemId
        if (old == null || source == null || itemId == null) {
            load(target)
            return
        }
        // 设备解不了、服务器当时又请求不到的，重试时再请求一次，不然只会重复同样的错误。
        // 直接播放本来能放、只是断了网或读取出错的，照原样接着播
        val interrupted = playbackErrorKind(lastErrorCode).let { it == PlaybackErrorKind.NETWORK || it == PlaybackErrorKind.READ }
        if (!isServerStream && !interrupted && (decodeFailure != null || transcodeError != null)) {
            transcodeError = null
            updateReady { it.copy(error = null, isBuffering = true) }
            switchSource(currentAudio()) { showPlaybackError(lastErrorCode) }
            return
        }
        // 不在原来的播放器上重新准备：那样会把整个文件头重读一遍，libass 里的字幕轨道和片源字体
        // 会再加载一份，旧的不释放。换一个新的播放器，从出错的位置接着播
        val position = old.player.currentPosition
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
        startPlayer(source, itemId, position, carriedFonts)
    }

    /**
     * 文件里能播的音轨直接切换；直接播放时设备解不了的、外挂的音轨，以及转码时换音轨，
     * 都要请服务器重新转，从当前位置换一个播放器接着播。
     */
    fun selectAudio(index: Int) {
        rememberAudio(index)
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
            index.forServer() != null && !serverRefused -> {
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
    fun selectQuality(quality: StreamQuality) {
        val version = version ?: return
        val previous = currentQuality
        // 上一次还没换好时，退回去要退到真正在播的画质
        val switchingFrom = qualityBeforeSwitch
        val before = switchingFrom ?: QualityChoice(this.quality, autoQuality)
        // 手动选了就不再按网速自动调整
        qualityPicked = true
        autoQuality = null
        noticeWhenStarted = null
        this.quality = quality
        updateReady { it.copy(quality = quality, autoQuality = false) }
        if (quality == previous) return
        val pending = pendingSwitch
        if (switchingFrom?.current == quality && pending == null) {
            // 还没换好又选回来
            cancelSwitch()
            qualityBeforeSwitch = null
            return
        }
        val audio = if (pending != null) pending.audioIndex.forServer()
        else ((_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio).forServer()
        val forItem = itemId
        cancelSwitch()
        qualityBeforeSwitch = before
        qualityJob = viewModelScope.launch {
            if (!isServerStream && decodeFailure == null && pending == null) {
                val reason = withContext(Dispatchers.Default) { playerFactory.directPlayReason(version, audio, quality) }
                if (reason == null) {
                    qualityBeforeSwitch = null
                    return@launch
                }
            }
            if (itemId != forItem) return@launch
            if (pending != null) {
                switchSource(audio, pending.subtitle, pending.secondary, pending.onSuccess, pending.onFailure)
            } else {
                switchSource(audio)
                switchRequest?.onlyQuality = true
            }
        }
    }

    /** [index] 为 null 时关闭字幕。关掉字幕、或者换成了第二条那条时，第二条也关掉。 */
    fun selectSubtitle(index: Int?) {
        itemId?.let { rememberSubtitle(it, index) }
        applySubtitle(index)
        val secondary = (_uiState.value as? PlayerUiState.Ready)?.selectedSecondarySubtitle
        if (secondary != null && (index == null || index == secondary)) selectSecondarySubtitle(null)
    }

    /** 同时显示的第二条字幕，[index] 为 null 时只显示一条。按剧记下。 */
    fun selectSecondarySubtitle(index: Int?) {
        rememberSecondarySubtitle(index)
        applySecondary(index)
    }

    /**
     * 设睡眠定时：几分钟后停止播放、退出播放页，或者这一集播完后停止。到时间前先提示，按任意键（[dismissSleepPrompt]）取消。
     * 用的是实际经过的时间，暂停时也在走。
     */
    fun setSleepTimer(option: SleepTimerOption) {
        sleepJob?.cancel()
        sleepJob = null
        val minutes = option.minutes
        sleepTimer = when {
            option == SleepTimerOption.END_OF_EPISODE -> SleepTimer.EndOfEpisode
            minutes != null -> SleepTimer.At(minutes, System.currentTimeMillis() + minutes * SleepTimers.MINUTE_MS)
            else -> null
        }
        updateReady { it.copy(sleepTimer = sleepTimer, sleepPromptSeconds = null) }
        if (minutes == null) return
        sleepJob = viewModelScope.launch {
            delay(minutes * SleepTimers.MINUTE_MS - SleepTimers.PROMPT_SECONDS * 1_000L)
            for (seconds in SleepTimers.PROMPT_SECONDS downTo 1) {
                updateReady { it.copy(sleepPromptSeconds = seconds) }
                delay(1_000)
            }
            stopForSleep()
        }
    }

    /** 睡眠定时快到时用户按了键：还有人在看，取消定时。 */
    fun dismissSleepPrompt() {
        if ((_uiState.value as? PlayerUiState.Ready)?.sleepPromptSeconds == null) return
        setSleepTimer(SleepTimerOption.OFF)
    }

    /** 睡眠定时到了：退出播放页，播放器放掉时照常报告进度。不接着播下一集。 */
    private fun stopForSleep() {
        sleepTimer = null
        sleepJob = null
        finishPlayback()
    }

    /** 改字幕大小和亮度，记进设置，以后播放都按它。 */
    fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook) {
        viewModelScope.launch { playbackSettings.update { it.copy(subtitleLook = transform(it.subtitleLook)) } }
    }

    /** 改对白增强的档位，记进设置，以后播放都按它。 */
    fun setDialogueBoost(level: DialogueBoost) {
        viewModelScope.launch { playbackSettings.update { it.copy(dialogueBoost = level) } }
    }

    /** 开关夜间模式，记进设置，以后播放都按它。 */
    fun setNightMode(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.update { it.copy(nightMode = enabled) } }
    }

    /** 改播放速度，1 是正常速度。跟着一起看的组时不能改，提示一下。 */
    fun setPlaybackSpeed(speed: Float) {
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
    fun updateSubtitleDelay(transform: (Long) -> Long) {
        val value = transform(subtitleDelayMillis).coerceIn(-MAX_SUBTITLE_DELAY_MS, MAX_SUBTITLE_DELAY_MS)
        if (value == subtitleDelayMillis) return
        subtitleDelayMillis = value
        _playback.value?.subtitleDelayMillis = value
        updateReady { it.copy(subtitleDelayMillis = value) }
        val session = session ?: return
        val itemId = itemId ?: return
        val versionId = version?.id ?: return
        // 连按调整时只在最后存一次；放在应用级作用域里，马上退出播放也能存上
        delaySaveJob?.cancel()
        delaySaveJob = applicationScope.launch {
            delay(DELAY_SAVE_DELAY_MS)
            playbackMemory.rememberSubtitleDelay(session, itemId, versionId, value)
        }
    }

    /**
     * 在当前的音画同步上改：正数让声音晚出现，负数让声音早出现，最多前后各 [PlaybackSettings.MAX_AUDIO_DELAY_MILLIS]。
     * 马上生效，停下来一会儿后存进设置，以后所有视频都用它。
     */
    fun updateAudioDelay(transform: (Long) -> Long) {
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
    fun setPictureSize(size: PictureSize) {
        if (size == pictureSize) return
        pictureSize = size
        updateReady { it.copy(pictureSize = size) }
        val session = session ?: return
        val group = preferenceGroup ?: return
        applicationScope.launch { playbackMemory.rememberPictureSize(session, group, size) }
    }

    /**
     * 换视频解码方式，从当前位置重新加载，这部剧以后都用它。
     * 之前解码出错、软解跟不上而改用服务器的，换了方式就重新试一次。服务器不肯转码时退回原来的方式。
     */
    fun selectVideoDecoding(decoding: VideoDecoding) {
        if (decoding == videoDecoding) return
        val previous = videoDecoding
        val previousFailure = decodeFailure
        val previousFallback = softwareFallback
        videoDecoding = decoding
        decodeFailure = null
        softwareFallback = false
        noticeWhenStarted = null
        updateReady { it.copy(videoDecoding = decoding) }
        switchSource(
            currentAudio(),
            onSuccess = {
                val session = session
                val group = preferenceGroup
                if (session != null && group != null) {
                    applicationScope.launch { playbackMemory.rememberVideoDecoding(session, group, decoding) }
                }
            },
            onFailure = { error ->
                videoDecoding = previous
                decodeFailure = previousFailure
                softwareFallback = previousFallback
                updateReady { it.copy(videoDecoding = previous) }
                showTranscodeError(error)
            },
        )
    }

    /** 音量调高或调低几档，马上生效，这部剧以后都用它。 */
    fun stepVolumeBoost(steps: Int) = setVolumeBoost(VolumeBoost.stepped(volumeBoostDb, steps))

    fun setVolumeBoost(db: Int) {
        if (db == volumeBoostDb) return
        volumeBoostDb = db
        _playback.value?.volumeBoostDb = db
        updateReady { it.copy(volumeBoostDb = db) }
        val session = session ?: return
        val group = preferenceGroup ?: return
        applicationScope.launch { playbackMemory.rememberVolumeBoost(session, group, db) }
    }

    /** 用户选的音轨按剧记下。服务器默认给的不记，见 [PlaybackMemoryRepository]。 */
    private fun rememberAudio(index: Int) {
        val session = session ?: return
        val group = preferenceGroup ?: return
        val track = version?.audioTracks?.firstOrNull { it.index == index } ?: return
        remember { playbackMemory.rememberAudio(session, group, track.traits()) }
    }

    /** 在应用级作用域里按顺序存，选完马上退出也能存上。 */
    private fun remember(save: suspend () -> Unit) {
        val previous = rememberJob
        rememberJob = applicationScope.launch {
            previous?.join()
            save()
        }
    }

    /** 用户选的字幕（或关闭字幕）按剧记下。 */
    private fun rememberSubtitle(itemId: String, index: Int?) {
        val session = session ?: return
        val group = preferenceGroup ?: return
        // 传来的字幕只有这一集有，按集记；也不改变这部剧其他集用的字幕
        val local = index?.takeIf(LocalSubtitles::isLocal)?.let { i -> itemSubtitles.files.firstOrNull { it.trackIndex == i } ?: return }
        remember { localSubtitles.select(SubtitleItem(session.server.id, itemId), local?.id) }
        if (local != null) return
        val track = index?.let { i -> version?.subtitleTracks?.firstOrNull { it.index == i } ?: return }
        remember { playbackMemory.rememberSubtitle(session, group, track?.traits()) }
    }

    private fun rememberSecondarySubtitle(index: Int?) {
        val session = session ?: return
        val group = preferenceGroup ?: return
        if (index != null && LocalSubtitles.isLocal(index)) return
        val track = index?.let { i -> version?.subtitleTracks?.firstOrNull { it.index == i } ?: return }
        remember { playbackMemory.rememberSecondarySubtitle(session, group, track?.traits()) }
    }

    /** 让服务器按 [language]（三个字母的代码）在字幕网站上搜这一集的字幕。正在下载时不打断。 */
    fun searchRemoteSubtitles(language: String) {
        val session = session ?: return
        val version = version ?: return
        val itemId = itemId ?: return
        val ready = _uiState.value as? PlayerUiState.Ready ?: return
        if (!ready.remoteSubtitlesAllowed) return
        val phase = ready.remoteSubtitles?.phase
        if (phase is RemoteSubtitlePhase.Downloading || phase is RemoteSubtitlePhase.Waiting) return
        remoteSubtitleJob?.cancel()
        updateReady { it.copy(remoteSubtitles = RemoteSubtitleSearch(language, RemoteSubtitlePhase.Searching)) }
        remoteSubtitleJob = viewModelScope.launch {
            val search = when (val result = playbackService.searchRemoteSubtitles(session, itemId, version, language)) {
                is ServerResult.Success ->
                    RemoteSubtitleSearch(language, RemoteSubtitlePhase.Done, result.value.sortedForDisplay())
                is ServerResult.Failure -> {
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        expireSession()
                        return@launch
                    }
                    RemoteSubtitleSearch(language, RemoteSubtitlePhase.SearchFailed(result.error))
                }
            }
            updateReady { it.copy(remoteSubtitles = search) }
        }
    }

    /**
     * 让服务器下载 [subtitle] 存成外挂字幕，等它出现在条目里，再从当前位置换上它，并按剧记下。
     * 服务器存好后要刷新条目，新字幕才出现，所以隔一会儿读一次条目，最多等 [REMOTE_SUBTITLE_WAIT_POLLS] 次。
     */
    fun downloadRemoteSubtitle(subtitle: RemoteSubtitle) {
        val session = session ?: return
        val version = version ?: return
        val itemId = itemId ?: return
        val search = (_uiState.value as? PlayerUiState.Ready)?.remoteSubtitles ?: return
        if (search.phase.busy) return
        fun phase(phase: RemoteSubtitlePhase) =
            updateReady { it.copy(remoteSubtitles = it.remoteSubtitles?.copy(phase = phase)) }
        remoteSubtitleJob?.cancel()
        phase(RemoteSubtitlePhase.Downloading(subtitle))
        remoteSubtitleJob = viewModelScope.launch {
            val newIndex = when (val result = playbackService.downloadRemoteSubtitle(session, itemId, version, subtitle.id)) {
                is ServerResult.Success -> result.value
                is ServerResult.Failure -> {
                    if (result.error == ServerError.SESSION_EXPIRED) expireSession() else phase(RemoteSubtitlePhase.DownloadFailed(result.error))
                    return@launch
                }
            }
            playbackPrefetch.forget(session, itemId)
            phase(RemoteSubtitlePhase.Waiting(subtitle))
            val found = waitForDownloadedSubtitle(session, itemId, version, newIndex)
            if (found == null) {
                phase(RemoteSubtitlePhase.NotAppeared)
                return@launch
            }
            switchToDownloadedSubtitle(found.first, found.second)
        }
    }

    private suspend fun waitForDownloadedSubtitle(
        session: Session,
        itemId: String,
        before: MediaVersion,
        newIndex: Int?,
    ): Pair<MediaVersion, SubtitleTrack>? {
        repeat(REMOTE_SUBTITLE_WAIT_POLLS) { attempt ->
            if (attempt > 0) delay(REMOTE_SUBTITLE_WAIT_INTERVAL_MS)
            val detail = (libraryService.itemDetail(session, itemId) as? ServerResult.Success)?.value ?: return@repeat
            // 等的时候可能又从手机传来了字幕，两边都带上，不把它当成下载好的
            val local = itemSubtitles.files
            val updated = detail.versions.firstOrNull { it.id == before.id }?.withLocalSubtitles(local) ?: return@repeat
            downloadedSubtitle(before.withLocalSubtitles(local), updated, newIndex)?.let { return updated to it }
        }
        return null
    }

    /**
     * 换成多了新字幕的 [updated]，从当前位置换一个播放器接着播，字幕选 [track]。
     * 序号可能变了：音轨和第二条字幕按特征在新的版本里重新找。
     */
    private fun switchToDownloadedSubtitle(updated: MediaVersion, track: SubtitleTrack) {
        val old = version ?: return
        val audio = currentAudio()
        val newAudio = audio?.let { index -> old.audioTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.audioTracks)?.index ?: audio
        val newSecondary = currentSecondary()
            ?.let { index -> old.subtitleTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.subtitleTracks.filter { it.index != track.index })?.index
        version = updated
        updateReady { it.copy(version = updated) }
        switchSource(
            audioIndex = newAudio,
            subtitle = { track.index },
            secondary = { newSecondary },
            onSuccess = {
                itemId?.let { rememberSubtitle(it, track.index) }
                updateReady { it.copy(remoteSubtitles = null) }
                showNotice(PlayerNotice.SUBTITLE_DOWNLOADED)
            },
            onFailure = { error ->
                version = old
                updateReady {
                    it.copy(version = old, remoteSubtitles = it.remoteSubtitles?.copy(phase = RemoteSubtitlePhase.SwitchFailed(error)))
                }
            },
        )
    }

    /** “从手机添加字幕”面板打开时开着网页，收起或离开播放页时关掉。 */
    fun openSubtitlePage() = subtitlePage.start()

    fun closeSubtitlePage() = subtitlePage.stop()

    /** 收到了传来的字幕：从当前位置换上最后一条。传给别的集的（刚换了集）只存着。 */
    private suspend fun onSubtitlesUploaded(upload: SubtitleUpload) {
        val added = upload.added.lastOrNull() ?: return
        val session = session ?: return
        val old = version ?: return
        // 正在换集时 [itemId] 还是上一集的，不能把它又播起来
        fun isShowing() = _uiState.value is PlayerUiState.Ready && version === old
        if (!isShowing() || upload.item != SubtitleItem(session.server.id, itemId ?: return)) return
        val files = localSubtitles.load(upload.item)
        if (!isShowing()) return
        val audio = currentAudio()
        // 同名的换成了新的一条，序号也换了
        val secondary = currentSecondary()?.takeIf { index -> !LocalSubtitles.isLocal(index) || files.files.any { it.trackIndex == index } }
        useLocalSubtitles(files)
        switchSource(audioIndex = audio, subtitle = { added.trackIndex }, secondary = { secondary }, onSuccess = { showNotice(PlayerNotice.SUBTITLE_ADDED) })
    }

    /** 删掉一条传来的字幕。正在用它时换成这一集自动选的字幕。 */
    fun deleteLocalSubtitle(subtitle: LocalSubtitle) {
        val session = session ?: return
        val item = SubtitleItem(session.server.id, itemId ?: return)
        val index = subtitle.trackIndex
        val usedAsPrimary = currentSubtitle() == index
        val primary = if (usedAsPrimary) automaticSubtitle else currentSubtitle()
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
        useLocalSubtitles(ItemSubtitles(itemSubtitles.files - subtitle, selectedId = null))
        // 播放器里还有这条轨道，按新的 [version] 重新对应后就不列出来了
        exoPlayer?.let { onTracks(it.currentTracks) }
        applicationScope.launch { localSubtitles.delete(item, subtitle.id) }
    }

    private fun useLocalSubtitles(subtitles: ItemSubtitles) {
        itemSubtitles = subtitles
        val updated = version?.withLocalSubtitles(subtitles.files) ?: return
        version = updated
        updateReady { it.copy(version = updated, localSubtitles = subtitles.files) }
    }

    /** 上传网页上写的片名。和界面语言无关：看网页的是手机，语言跟着手机的浏览器走。 */
    private fun uploadTitle(item: MediaItem): String {
        val series = item.seriesName ?: return item.name
        val season = item.seasonNumber
        val episode = item.episodeNumber
        val code = if (season != null && episode != null) String.format(Locale.ROOT, "S%02dE%02d", season, episode) else null
        return listOfNotNull(series, code, item.name).joinToString(" ")
    }

    /** 把诊断报告（纯文本）传到服务器的日志里。正在上传时再按不重复上传。 */
    fun uploadDiagnostics(report: String) {
        val session = session ?: return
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

    /** 播放下一集；跟着一起看的组时让组换到下一项。 */
    private fun playNext() {
        if (groupNext()) return
        nextItem?.let(::startItem)
    }

    /** 跟着一起看的组时让组换到下一项（没有时提示），返回 true；不跟着组时返回 false。 */
    private fun groupNext(): Boolean {
        val moved = group.next() ?: return false
        if (!moved) showNotice(PlayerNotice.NO_NEXT)
        return true
    }

    /** 遥控器的频道 +：播放下一集。还在找下一集时等它找完；没有下一集时提示。不是剧集时什么都不做。 */
    fun playNextEpisode() {
        if (groupNext()) return
        if (currentEpisode() == null || episodeSwitchJob?.isActive == true) return
        val forItem = itemId
        episodeSwitchJob = viewModelScope.launch {
            nextItemJob?.join()
            // 等的时候已经换成别的了（比如一起看的组换了一项），这次按键作废
            if (itemId != forItem) return@launch
            val next = nextItem
            when {
                next != null -> startItem(next)
                nextItemFailed -> showNotice(PlayerNotice.LOOKUP_FAILED)
                else -> showNotice(PlayerNotice.NO_NEXT)
            }
        }
    }

    /** 遥控器的频道 −：播放上一集，顺序和下一集一样（跨季）。已经是第一集时提示。不是剧集时什么都不做。 */
    fun playPreviousEpisode() {
        group.previous()?.let { moved ->
            if (!moved) showNotice(PlayerNotice.NO_PREVIOUS)
            return
        }
        val (episode, seriesId) = currentEpisode() ?: return
        val session = session ?: return
        if (episodeSwitchJob?.isActive == true) return
        episodeSwitchJob = viewModelScope.launch {
            val result = libraryService.previousEpisode(session, seriesId, episode.id)
            if (itemId != episode.id) return@launch
            when (result) {
                is ServerResult.Success -> result.value?.let(::startItem) ?: showNotice(PlayerNotice.NO_PREVIOUS)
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

    /** 换成播 [item]，从它上次看到的地方开始。 */
    private fun startItem(item: MediaItem) =
        playRequest(PlaybackRequest(itemId = item.id, startPositionMillis = item.resumePositionMillis ?: 0))

    /** 放完后接不接着放 [next]。电影只有打开了合集连播才会找到下一部。 */
    private suspend fun continuesWith(next: MediaItem): Boolean =
        next.type == MediaType.MOVIE || playbackSettings.settings.first().autoPlayNext

    /** 一起看的组换成了 [target]。别人的下一集指令可能比这边播完早到，睡眠定时选了“本集结束”时不跟过去。 */
    private fun loadFromGroup(target: PlaybackRequest) {
        val player = exoPlayer
        if (sleepTimer == SleepTimer.EndOfEpisode && player != null && target.itemId != itemId &&
            SleepTimers.isEpisodeOver(player.currentPosition, player.duration)
        ) {
            stopForSleep()
        } else {
            playRequest(target)
        }
    }

    private fun playRequest(target: PlaybackRequest) {
        endedJob?.cancel()
        endedJob = null
        // 先放掉这一集的播放器：低端盒子的硬件解码器很少，两个播放器同时占着可能起不来
        releaseCurrent()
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
        switchJob?.cancel()
        remoteSubtitleJob?.cancel()
        loadJob?.cancel()
        prepareJob?.cancel()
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
            val prepared = prepared?.takeIf { it.isFor(session, target.itemId) }
            this@PlayerViewModel.prepared = null
            preloadedVideo = prepared?.video
            val recent = prepared?.detail ?: playbackPrefetch.recentDetail(session, target.itemId)
            when (val result = recent?.let { ServerResult.Success(it) } ?: libraryService.itemDetail(session, target.itemId)) {
                is ServerResult.Success -> start(session, result.value, target, measuring.await())
                is ServerResult.Failure -> {
                    measuring.cancel()
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        expireSession(session)
                    } else {
                        _uiState.value = PlayerUiState.Failed(PlayerError.Load(result.error))
                    }
                }
            }
        }
    }

    private fun PreparedItem.isFor(session: Session, itemId: String): Boolean =
        detail.item.id == itemId && this.session.key == session.key && this.session.server.baseUrl == session.server.baseUrl &&
            SystemClock.elapsedRealtime() - atMillis < PREPARED_VALID_MS

    /** 这一集快播完时提前读下一集。 */
    private fun watchForEnd() {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            while (true) {
                delay(PREPARE_CHECK_MS)
                val player = exoPlayer ?: continue
                // 睡眠定时选了“本集结束”就不会播下一集
                if (sleepTimer == SleepTimer.EndOfEpisode) continue
                if (NextEpisodePreload.isTime(player.currentPosition, player.bufferedPosition, player.duration)) break
            }
            nextItemJob?.join()
            nextItem?.let { prepareNextItem(it) }
        }
    }

    /**
     * 读好 [next] 的信息；能直接播放时再读视频开头的一小段，自动播放或者按“下一集”时出画面更快。
     *
     * 不要字幕，也不请求转码：有的服务器插件第一次被要字幕时才开始转换，转好之前给的是原来的字幕，
     * 而且播放器只要一次，提前要了反而用不上转好的。字幕照常等真的开始播放再要。
     */
    private suspend fun prepareNextItem(next: MediaItem) {
        val session = session ?: return
        val detail = (libraryService.itemDetail(session, next.id) as? ServerResult.Success)?.value ?: return
        val atMillis = SystemClock.elapsedRealtime()
        prepared = PreparedItem(session, detail, video = null, atMillis)
        val version = versionChooser.choose(session, detail, quality, qualityPicked) ?: return
        if (!playsDirectly(session, detail, version)) return
        val source = playbackService.directPlaySource(session, detail.item.id, version)
        val video = playerFactory.preload(source.url, session.server.baseUrl, source.headers, version.bitrate) ?: return
        prepared = PreparedItem(session, detail, video, atMillis)
    }

    /** 播 [version] 时会不会直接播放原文件，照 [start] 和 [chooseSource] 的规则。 */
    private suspend fun playsDirectly(session: Session, detail: ItemDetail, version: MediaVersion): Boolean {
        val settings = playbackSettings.settings.first()
        val remembered = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
        val audio = version.preferredAudio(listOfNotNull(remembered), settings.languages)
        val lowered = AutoQuality.choose(version, measureBandwidth(session, whilePlaying = true), canTranscodeVideo)
        val quality = if (canTranscodeVideo == false) StreamQuality.AUTO else lowered ?: quality ?: settings.defaultQuality
        val serverDecodes = permissions.allowsServerStream(reencodeVideo = true)
        val chosen = playbackMemory.videoDecoding(session, detail.item.trackPreferenceGroup)
        return withContext(Dispatchers.Default) {
            val options = DecodeOptions(
                avoidSlowSoftware = serverDecodes,
                decoding = playerFactory.videoDecoding(version, chosen, serverAllowed = serverDecodes),
            )
            playerFactory.hdrOutput(version, settings.hdrVideo, serverAllowed = serverDecodes) != HdrOutput.SDR_ON_SERVER &&
                playerFactory.directPlayReason(version, audio, quality, options) == null
        }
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
            _uiState.value = PlayerUiState.Failed(PlayerError.NoMedia)
            return
        }
        this.session = session
        val subtitleItem = SubtitleItem(session.server.id, detail.item.id)
        itemSubtitles = localSubtitles.load(subtitleItem)
        subtitleUploads.target = SubtitleUploadServer.Target(subtitleItem, uploadTitle(detail.item))
        val version = fileVersion.withLocalSubtitles(itemSubtitles.files)
        this.version = version
        substituteRules = fontRules.rules.first()
        val group = detail.item.trackPreferenceGroup
        // 换集时这几项不用重新读：刚选的可能还没存完
        if (group != preferenceGroup) {
            pictureSize = playbackMemory.pictureSize(session, group)
            volumeBoostDb = playbackMemory.volumeBoostDb(session, group)
            videoDecoding = playbackMemory.videoDecoding(session, group)
        }
        preferenceGroup = group
        // 没指定的轨道依次按：为这部剧选过的（刚选的要等存好）、设置里的首选语言、服务器的默认选择
        rememberJob?.join()
        val remembered = playbackMemory.trackPreference(session, group)
        val settings = playbackSettings.settings.first()
        val automaticAudio = version.preferredAudio(listOfNotNull(remembered), settings.languages)
        // 为这一集传过字幕、上次也用着它时接着用；只对这一集有效，不影响别的集
        val automaticSubtitle = itemSubtitles.selected?.trackIndex
            ?: fileVersion.preferredSubtitle(listOfNotNull(remembered), settings.languages)
        this.automaticSubtitle = fileVersion.preferredSubtitle(listOfNotNull(remembered), settings.languages)
        wantedAudio = target.audioStreamIndex ?: automaticAudio
        wantedSubtitle = when (val index = target.subtitleStreamIndex) {
            null -> automaticSubtitle
            PlaybackRequest.SUBTITLES_OFF -> null
            else -> index
        }
        wantedSecondary = remembered?.secondarySubtitleIn(fileVersion, wantedSubtitle)
        // 手机上点播时总会带着轨道。既不是 Koi 会选的、也不是服务器默认的，才是用户特意选的，接下来几集也照着选
        wantedAudio?.let { if (it != automaticAudio && it != version.initialAudio()) rememberAudio(it) }
        if (wantedSubtitle != automaticSubtitle && wantedSubtitle != version.initialSubtitle()) rememberSubtitle(detail.item.id, wantedSubtitle)
        delaySaveJob = null
        subtitleDelayMillis = playbackMemory.subtitleDelayMillis(session, detail.item.id, version.id)

        this.itemId = detail.item.id
        decodeFailure = null
        softwareFallback = false
        qualityJob?.cancel()
        qualityBeforeSwitch = null
        slowDecodingNoticed = false
        transcodeError = null
        if (quality == null) quality = settings.defaultQuality
        if (audioDelayMillis == null) audioDelayMillis = settings.audioDelayMillis
        this.bandwidth = bandwidth
        autoQuality = AutoQuality.choose(version, bandwidth, canTranscodeVideo)
        secondaryPosition = settings.secondarySubtitlePosition
        passthrough = settings.audioPassthrough
        dolbyDigital = settings.dolbyDigitalOutput
        val choice = when (val result = chooseSource(session, detail.item.id, version, wantedAudio)) {
            is SourceChoice.Ready -> result
            is SourceChoice.Failed -> when (result.error) {
                ServerError.SESSION_EXPIRED -> {
                    expireSession()
                    return
                }
                // 服务器不肯转码时还是试试直接播放，设备的解码器可能比判断的强；真解不了时出错再提示
                else -> {
                    if (result.error == ServerError.TRANSCODE_NOT_ALLOWED && result.fromServer) transcodeDenied(session)
                    transcodeError = result.error
                    autoQuality = null
                    // 本来想让服务器把 HDR 转成 SDR 时，能转的话改由本机转
                    val (hdrOutput, decoding) = withContext(Dispatchers.Default) {
                        playerFactory.hdrOutput(version, settings.hdrVideo, serverAllowed = false) to
                            playerFactory.videoDecoding(version, videoDecoding, serverAllowed = false)
                    }
                    SourceChoice.Ready(
                        playbackService.directPlaySource(session, detail.item.id, version),
                        reason = null,
                        convertHdr = hdrOutput == HdrOutput.SDR_ON_DEVICE,
                        softwareVideo = decoding == VideoDecoding.SOFTWARE,
                    )
                }
            }
        }
        useSource(choice)
        val chapters = detail.chapters
        val runTime = detail.item.runTimeMillis
        loadThumbnails(session, detail.item.id, version)
        val displayTarget = displayTarget(version, settings)
        // 上一个片子换过显示模式时，这一个不用换也要换回播放前的
        val switchDisplay = displayTarget != null || this.displayTarget != null
        displayModeJob?.cancel()
        holdForDisplay = switchDisplay
        (mediaSession ?: newMediaSession().also { mediaSession = it }).show(detail.item, settings.seekSeconds)
        val startPosition = if (target.exactPosition) {
            target.startPositionMillis
        } else {
            ResumeRewind.startPosition(target.startPositionMillis, settings.resumeRewindSeconds)
        }
        resumeRewindSeconds = settings.resumeRewindSeconds
        val softwareDecoding = withContext(Dispatchers.Default) { playerFactory.softwareDecoding(version) }
        startPlayer(choice.source, detail.item.id, startPosition)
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
            // 先按章节名推断，服务器的片段到了再换
            localSubtitles = itemSubtitles.files,
            skipSegments = SkipSegments.resolve(emptyList(), chapters, runTime),
            skipPreferences = settings.skipPreferences,
            pauseInfo = settings.pauseInfo,
            subtitlesInBlackBar = settings.subtitlesInBlackBar,
            trickplay = thumbnails?.info,
            subtitleDelayMillis = subtitleDelayMillis,
            playbackSpeed = playbackSpeed,
            pictureSize = pictureSize,
            videoDecoding = videoDecoding,
            softwareDecoding = softwareDecoding,
            volumeBoostDb = volumeBoostDb,
            nightMode = nightMode,
            dialogueBoost = dialogueBoost,
            subtitleLook = subtitleLook,
            audioDelayMillis = audioDelayMillis ?: 0,
            sleepTimer = sleepTimer,
            textSubtitleStyle = settings.textSubtitleStyle,
            quality = currentQuality,
            qualityOptions = qualityOptions(version),
            transcodeAllowed = !serverRefused,
            bandwidth = bandwidth,
            autoQuality = autoQuality != null,
            frameRateSwitch = when {
                displayTarget != null -> FrameRateSwitch.Pending
                settings.autoFrameRate -> FrameRateSwitch.UnknownFrameRate
                else -> FrameRateSwitch.Disabled
            },
            remoteSubtitlesAllowed = session.permissions?.remoteSubtitles == true,
        )
        lastReady = _uiState.value as PlayerUiState.Ready
        if (switchDisplay) switchDisplayMode(displayTarget)
        val lowered = autoQuality
        noticeWhenStarted = PlayerNotice.BANDWIDTH_LOWERED.takeIf { lowered != null && lowered != noticedAutoQuality }
        noticedAutoQuality = lowered
        loadSegments(session, detail, chapters, runTime)
        findNextItem(session, detail.item)
        watchForEnd()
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

    /**
     * 能直接播放就直接播放，不能就请服务器转码。[decodeFailure] 不为 null 时，直接播放已经出过错，一定转码。
     * 查询设备解码器要几十毫秒，放到后台线程。
     */
    private suspend fun chooseSource(session: Session, itemId: String, version: MediaVersion, audioIndex: Int?): SourceChoice {
        val failure = decodeFailure
        // 本机软解跟不上的视频记了下来；服务器转不了（账号没有权限，或者这一集已经试过不行）时，跟不上也只能在本机播。
        // HDR 转 SDR 也一样
        val serverDecodes = !serverRefused && permissions.allowsServerStream(reencodeVideo = true)
        val hdrMode = playbackSettings.settings.first().hdrVideo
        val chosenDecoding = if (softwareFallback) VideoDecoding.SOFTWARE else videoDecoding
        val (hdrOutput, decoding) = withContext(Dispatchers.Default) {
            playerFactory.hdrOutput(version, hdrMode, serverAllowed = serverDecodes) to
                playerFactory.videoDecoding(version, chosenDecoding, serverAllowed = serverDecodes)
        }
        val convertHdr = hdrOutput == HdrOutput.SDR_ON_DEVICE
        val softwareVideo = decoding == VideoDecoding.SOFTWARE
        val options = DecodeOptions(
            avoidSlowSoftware = serverDecodes,
            hdrToSdr = hdrOutput == HdrOutput.SDR_ON_SERVER,
            decoding = decoding,
        )
        val reason = if (failure != null) {
            if (failure.tooSlow) TranscodeReason.SLOW_DECODING else TranscodeReason.PLAYBACK_FAILED
        } else {
            withContext(Dispatchers.Default) {
                playerFactory.directPlayReason(version, audioIndex, currentQuality, options)
            }
                // 超过的是按网速选的画质
                ?.let { if (it == TranscodeReason.QUALITY && autoQuality != null) TranscodeReason.BANDWIDTH else it }
        }
        if (reason == null) {
            val source = playbackService.directPlaySource(session, itemId, version)
            return SourceChoice.Ready(source, reason = null, convertHdr = convertHdr, softwareVideo = softwareVideo)
        }
        // 账号的权限不够时不去请求：比如只能转封装的账号要重新编码视频，服务器会给地址，取流时才失败
        val reencodeVideo = withContext(Dispatchers.Default) {
            playerFactory.reencodesVideo(version, failedVideo = failure?.video == true, quality = currentQuality, options = options)
        }
        if (!permissions.allowsServerStream(reencodeVideo)) {
            return SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED, fromServer = false)
        }
        val request = withContext(Dispatchers.Default) {
            playerFactory.transcodeRequest(
                version,
                audioIndex,
                failedVideo = failure?.video == true,
                failedAudio = failure?.audio == true,
                quality = currentQuality,
                options = options,
            )
        }
        return when (val result = playbackService.transcodeSource(session, itemId, version, request)) {
            // 服务器原样复制视频（只换容器或音频）时，HDR 还是由本机转，选了软解的也照样软解
            is ServerResult.Success -> SourceChoice.Ready(
                result.value,
                reason,
                convertHdr = convertHdr && !reencodeVideo,
                softwareVideo = softwareVideo && !reencodeVideo,
            )
            is ServerResult.Failure -> SourceChoice.Failed(result.error)
        }
    }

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
        val session = session ?: return
        val version = version ?: return
        val itemId = itemId ?: return
        updateReady { it.copy(isBuffering = true) }
        qualityJob?.cancel()
        switchJob?.cancel()
        switchingAudio = false
        switchRequest = SwitchRequest(audioIndex, subtitle, secondary, onSuccess, onFailure)
        switchJob = viewModelScope.launch {
            when (val result = chooseSource(session, itemId, version, audioIndex.forServer())) {
                is SourceChoice.Ready -> {
                    // 换了画质，视频大小可能跟着变
                    val display = displayTarget(version, playbackSettings.settings.first())
                    val paused = !group.following && if (holdForDisplay) startPaused else exoPlayer?.playWhenReady == false
                    val position = exoPlayer?.currentPosition ?: target.startPositionMillis
                    // 同一个片子，字体不变：交给新的播放器，不用再下载（重新下载时字体多就要等一两分钟才有字幕）
                    val carriedFonts = _playback.value?.loadedFonts().orEmpty()
                    val newSubtitle = subtitle()
                    val newSecondary = secondary()
                    qualityBeforeSwitch = null
                    if (result.reason != null) transcodeError = null
                    releaseCurrent()
                    if (display != displayTarget) holdForDisplay = true
                    wantedAudio = audioIndex.forServer()
                    wantedSubtitle = newSubtitle
                    wantedSecondary = newSecondary
                    useSource(result)
                    startPlayer(result.source, itemId, position, carriedFonts, paused)
                    updateReady { it.copy(error = null, serverStream = serverStreamInfo(result)) }
                    if (display != displayTarget) switchDisplayMode(display)
                    onSuccess()
                }
                is SourceChoice.Failed -> {
                    if (result.error == ServerError.SESSION_EXPIRED) {
                        expireSession()
                    } else {
                        transcodeError = result.error
                        if (result.error == ServerError.TRANSCODE_NOT_ALLOWED && result.fromServer) transcodeDenied(session)
                        qualityBeforeSwitch?.let { before ->
                            quality = before.quality
                            autoQuality = before.auto
                        }
                        qualityBeforeSwitch = null
                        updateReady {
                            it.copy(
                                isBuffering = exoPlayer?.playbackState == Player.STATE_BUFFERING,
                                quality = currentQuality,
                                autoQuality = autoQuality != null,
                                audioOptions = audioOptions(version, trackMatch, isServerStream, canSwitchViaServer),
                                qualityOptions = qualityOptions(version),
                                transcodeAllowed = !serverRefused,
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
    fun skip(segment: MediaSegment) = skip(segment, undo = null)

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
        if (sleepTimer == SleepTimer.EndOfEpisode) {
            skippedToEnd = true
            stopForSleep()
            return
        }
        if (groupNext()) return
        val forItem = itemId
        viewModelScope.launch {
            nextItemJob?.join()
            val continues = nextItem?.let { continuesWith(it) } == true
            if (itemId != forItem) return@launch
            if (continues) {
                skippedToEnd = true
                playNext()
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
    fun seekToSubtitleLine(next: Boolean) {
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
    fun autoSkip(segment: MediaSegment): Boolean {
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
    fun undoAutoSkip() {
        val skipped = (_uiState.value as? PlayerUiState.Ready)?.autoSkipped ?: return
        autoSkippedJob?.cancel()
        updateReady { it.copy(autoSkipped = null) }
        if (skipped.itemId == itemId) {
            seekTo(skipped.positionMillis)
        } else {
            playRequest(PlaybackRequest(itemId = skipped.itemId, startPositionMillis = skipped.positionMillis, exactPosition = true))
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
    suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap? = thumbnails?.thumbnail(thumbnailIndex)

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
     * 从那一集上次看到的地方开始。选的是正在播的这一集时不动。
     */
    fun playSeasonEpisode(episode: MediaItem) {
        val current = (_uiState.value as? PlayerUiState.Ready)?.item ?: return
        if (episode.id == current.id) return
        val request = PlaybackRequest(itemId = episode.id, startPositionMillis = episode.resumePositionMillis ?: 0)
        if (group.playItem(request)) return
        startItem(episode)
    }

    /** 找不到下一集（出错、令牌失效）时当作没有下一集，播完就退出；令牌失效由播放请求去发现。 */
    private fun findNextItem(session: Session, item: MediaItem) {
        nextItemJob?.cancel()
        nextItem = null
        nextItemFailed = false
        val seriesId = item.seriesId
        if (item.type != MediaType.MOVIE && (item.type != MediaType.EPISODE || seriesId == null)) return
        nextItemJob = viewModelScope.launch {
            val result = when {
                seriesId != null -> libraryService.nextEpisode(session, seriesId, item.id)
                playbackSettings.settings.first().autoPlayCollection -> collectionIndex.nextMovie(session, item.id)
                else -> return@launch
            }
            nextItem = (result as? ServerResult.Success)?.value
            nextItemFailed = result is ServerResult.Failure
        }
    }

    /** 播完了：设置里开着自动播放、也有下一集（或者合集里的下一部）时马上接着播，否则退出。 */
    private fun onEnded() {
        if (_uiState.value !is PlayerUiState.Ready) {
            _uiState.value = PlayerUiState.Finished
            return
        }
        // 睡眠定时选了“本集结束”：不播下一集，组里的其他人照常接着看
        if (sleepTimer == SleepTimer.EndOfEpisode) {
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
            // 片子很短或者服务器慢时，播完了可能还没找到下一集，等它找完
            nextItemJob?.join()
            val next = nextItem
            if (next != null && continuesWith(next)) {
                startItem(next)
            } else {
                _uiState.value = PlayerUiState.Finished
            }
        }
    }

    /** 新建播放器并开始加载。轨道要等文件头读出来后在 [onTracks] 里按 [wantedAudio] 和 [wantedSubtitle] 选。 */
    private fun startPlayer(
        source: PlaybackSource,
        itemId: String,
        positionMillis: Long,
        carriedFonts: List<LoadedFont> = emptyList(),
        paused: Boolean = false,
    ) {
        startPaused = paused
        if (!paused) pausedAtMillis = null
        trackMatch = TrackMatch(emptyMap(), emptyMap())
        initialTracksApplied = false
        // ASS 字幕缺字体时的字形在这里定，播放中换字幕不变
        val subtitleVariant = version?.subtitleTracks?.firstOrNull { it.index == wantedSubtitle }?.cjkVariant()
        val playback = playerFactory.create(
            serverUrl = session?.server?.baseUrl,
            httpHeaders = source.headers,
            subtitleVariant = subtitleVariant,
            fonts = source.fonts,
            carriedFonts = carriedFonts,
            serverId = session?.server?.id,
            substituteRules = substituteRules,
            convertHdr = convertHdr,
            softwareVideo = softwareVideo,
            passthrough = passthrough,
            dolbyDigital = dolbyDigital,
            preloaded = preloadedVideo,
        )
        preloadedVideo = null
        playback.subtitleDelayMillis = subtitleDelayMillis
        playback.playbackSpeed = playbackSpeed
        playback.nightMode = nightMode
        playback.dialogueBoost = dialogueBoost
        playback.volumeBoostDb = volumeBoostDb
        playback.subtitleLook = subtitleLook
        playback.audioDelayMillis = audioDelayMillis ?: 0
        playback.secondarySubtitlePosition = secondaryPosition
        playback.onSoftwareDecodeTooSlow = ::onSoftwareDecodeTooSlow
        val player = playback.player
        player.addListener(listener)
        player.setMediaItem(source.toMedia3Item(itemId), positionMillis)
        player.prepare()
        group.onPlayerCreated()
        // 跟着一起看的组时先不播放，缓冲好了等组让大家一起开始
        player.playWhenReady = !holdForDisplay && !group.following && !startPaused
        _playback.value = playback
        showPlayPause()
        mediaSession?.player = player
    }

    private fun PlaybackSource.toMedia3Item(itemId: String): Media3Item {
        // 传来的字幕由这里加，服务器按 [version] 列出的不算
        val files = externalSubtitles.filterNot { LocalSubtitles.isLocal(it.index) } + itemSubtitles.files.map { it.toExternal() }
        val subtitles = files.mapNotNull { subtitle ->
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
            // 服务器转码出来的是 HLS 流
            .setMimeType(if (method == PlayMethod.DIRECT_PLAY) null else MimeTypes.APPLICATION_M3U8)
            .setSubtitleConfigurations(subtitles)
            .build()
    }

    private fun onTracks(tracks: Tracks) {
        val version = version ?: return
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
        when {
            // 已经在换了
            switchJob?.isActive == true && (decodeFailure != null || softwareFallback) -> Unit
            isServerStream -> showPlaybackError(errorCode)
            decodeFailure == null && !serverRefused -> fallBackToTranscode(failure, errorCode)
            else -> trySoftwareDecoding(failure, errorCode)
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
                    transcodeError = transcodeError,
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
        if (canTranscodeVideo == false || decodeFailure != null || serverRefused) {
            noticeSlowDecoding()
            return
        }
        decodeFailure = DecodeFailure(video = true, audio = false, tooSlow = true)
        noticeWhenStarted = PlayerNotice.SLOW_DECODING_TRANSCODED
        val audio = (_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio
        switchSource(audio) {
            // 原来的播放器还在播，不报错
            decodeFailure = null
            noticeWhenStarted = null
            noticeSlowDecoding()
        }
    }

    private fun noticeSlowDecoding() {
        if (slowDecodingNoticed) return
        slowDecodingNoticed = true
        showNotice(PlayerNotice.SLOW_DECODING, LONG_NOTICE_MS)
    }

    /** 直接播放解码出错：从出错的位置换成转码接着播。转码也请求不到时试 FFmpeg 软解。 */
    private fun fallBackToTranscode(failure: DecodeFailure, errorCode: Int) {
        reportIssue(
            PlaybackIssueKind.DECODE_FALLBACK,
            errorCode,
            mapOf("failure.video" to failure.video.toString(), "failure.audio" to failure.audio.toString()),
        )
        decodeFailure = failure
        val audio = (_uiState.value as? PlayerUiState.Ready)?.selectedAudio ?: wantedAudio
        switchSource(audio) { trySoftwareDecoding(failure, errorCode) }
    }

    /** 服务器帮不上忙：视频是设备的解码器出错、FFmpeg 能解的，从出错的位置改用软解，否则报错。 */
    private fun trySoftwareDecoding(failure: DecodeFailure, errorCode: Int) {
        val version = version
        if (version == null || !failure.video || softwareVideo || softwareFallback) {
            showPlaybackError(errorCode)
            return
        }
        softwareFallback = true
        val forItem = itemId
        viewModelScope.launch {
            val ability = withContext(Dispatchers.Default) { playerFactory.softwareDecoding(version) }
            if (itemId != forItem) return@launch
            if (ability == DecodingAbility.UNSUPPORTED) {
                showPlaybackError(errorCode)
                return@launch
            }
            decodeFailure = null
            switchSource(currentAudio()) { showPlaybackError(errorCode) }
        }
    }

    /** 文件里有视频，但没有一条设备能解。 */
    private fun Tracks.hasOnlyUnsupportedVideo(): Boolean {
        val video = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        // 码流标的 level 高过解码器报告的不算：Media3 照样会用它，多半也能解
        return video.isNotEmpty() && video.none { it.isSupported(/* allowExceedsCapabilities = */ true) }
    }

    private fun PlaybackException.isUnauthorized(): Boolean =
        generateSequence<Throwable>(this) { it.cause }
            .any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode == HTTP_UNAUTHORIZED }

    /**
     * 视频地址返回 401：令牌可能失效了，也可能只是这个地址不让看，或者服务器前面的代理不放行。
     * 再问一次服务器，确实失效才退出账号，否则当作普通的播放错误。
     */
    private fun onUnauthorized(errorCode: Int) {
        val session = session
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
    private suspend fun expireSession(session: Session? = this.session) {
        session?.let { sessionRepository.expire(it.key) }
        _uiState.value = PlayerUiState.Finished
    }

    private fun currentReport(positionMillis: Long, isPaused: Boolean): PlaybackReport? {
        val version = version ?: return null
        val itemId = itemId ?: return null
        val ready = readyForCurrentItem()
        return PlaybackReport(
            itemId = itemId,
            mediaSourceId = version.id,
            playSessionId = playSessionId,
            positionMillis = positionMillis,
            isPaused = isPaused,
            audioStreamIndex = ready?.selectedAudio.forServer(),
            subtitleStreamIndex = ready?.selectedSubtitle.forServer(),
            playMethod = source?.method ?: PlayMethod.DIRECT_PLAY,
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
        (_uiState.value as? PlayerUiState.Ready)?.let { lastReady = it }
    }

    /** 正在播放的这一集的界面状态；已经变成 Finished 时用播完前的那个。 */
    private fun readyForCurrentItem(): PlayerUiState.Ready? =
        _uiState.value as? PlayerUiState.Ready ?: lastReady?.takeIf { it.item.id == itemId }

    /** 用户开了错误报告时报告一次播放问题，带上格式和解码情况。在主线程上调用，要在放掉播放器之前。 */
    private fun reportIssue(kind: PlaybackIssueKind, errorCode: Int? = null, extra: Map<String, String> = emptyMap()) {
        if (telemetry.consent.value != TelemetryConsent.ENABLED) return
        val snapshot = _playback.value?.diagnostics?.snapshot()
        telemetry.reportPlaybackIssue(
            PlaybackIssue(
                kind = kind,
                method = source.issueMethod(),
                errorCode = errorCode?.let(PlaybackException::getErrorCodeName),
                details = playbackIssueDetails(snapshot, version) + extra,
            ),
        )
    }

    override fun onCleared() {
        group.onClosed()
        subtitlePage.stop()
        progressJob?.cancel()
        switchJob?.cancel()
        releaseCurrent()
        mediaSession?.release()
    }

    /** 记下 [playback] 里找不到、用了替代字体的字体，设置的字幕字体页里可以给它们单独指定替代字体。要在放掉播放器之前取。 */
    private fun recordMissingFonts(playback: KoiPlayback) {
        val account = session?.key ?: return
        val item = readyForCurrentItem()?.item ?: return
        val names = playback.fontSubstitutions().filterNot { it.partial }.map { it.requested }
        if (names.isEmpty()) return
        // 和界面语言无关的写法：记下来以后，换了界面语言也照样显示
        val title = item.seriesName?.let { "$it - ${item.name}" } ?: item.name
        applicationScope.launch { fontRules.recordMissing(account, names, title) }
    }

    /** 放掉 [playback]，先记下它缺的字体、字幕有没有降级。 */
    private fun dispose(playback: KoiPlayback) {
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
            player.currentPosition
        }
        val report = currentReport(position, isPaused = true)
        val parentIds = readyForCurrentItem()?.item?.let { setOfNotNull(it.seasonId, it.seriesId) }.orEmpty()
        dispose(playback)
        _playback.value = null
        val movedAt = movedAtMillis ?: System.currentTimeMillis()
        movedAtMillis = null

        val session = session
        val wasStarted = started
        started = false
        if (wasStarted && session != null && report != null) {
            // 报告结束时服务器也会停掉这次播放的转码
            applicationScope.launch { stoppedReports.report(session, report, movedAt, parentIds) }
        } else if (session != null && isServerStream) {
            // 还没开始播放就退出或换掉了，服务器不知道这次播放结束，单独让它停掉转码
            val playSessionId = playSessionId
            applicationScope.launch { playbackService.stopTranscode(session, playSessionId) }
        }
    }

    private sealed interface SourceChoice {
        /** [reason] 为 null 时是直接播放。 */
        data class Ready(
            val source: PlaybackSource,
            val reason: TranscodeReason?,
            /** 让本机的解码器把 HDR 转成 SDR。 */
            val convertHdr: Boolean = false,
            /** 不用设备的视频解码器，用 FFmpeg 软解。 */
            val softwareVideo: Boolean = false,
        ) : SourceChoice

        /** [fromServer] 为 false 时是 Koi 按账号权限自己判断的，没有问服务器。 */
        data class Failed(val error: ServerError, val fromServer: Boolean = true) : SourceChoice
    }

    private companion object {
        /** Jellyfin 网页端也是大约 10 秒报告一次。 */
        const val PROGRESS_INTERVAL_MS = 10_000L

        /** 隔这么久看一次这一集是不是快播完了。 */
        const val PREPARE_CHECK_MS = 3_000L

        /** 提前读好的下一集过了这么久还没播，就重新读。 */
        const val PREPARED_VALID_MS = 10 * SleepTimers.MINUTE_MS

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

        /** 服务器下载好字幕后，隔这么久读一次条目，看新字幕出来没有；一共等约 20 秒。 */
        const val REMOTE_SUBTITLE_WAIT_INTERVAL_MS = 2_000L
        const val REMOTE_SUBTITLE_WAIT_POLLS = 11
        const val HTTP_UNAUTHORIZED = 401
    }
}
