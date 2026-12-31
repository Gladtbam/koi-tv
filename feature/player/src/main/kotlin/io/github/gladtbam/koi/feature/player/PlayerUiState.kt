package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.data.cjkVariant
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.PlaybackAdjustments
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TranscodeReason
import io.github.gladtbam.koi.player.engine.playerOnlyAudio
import io.github.gladtbam.koi.player.engine.playerOnlySubtitles
import io.github.gladtbam.koi.player.engine.toAudioTrack
import io.github.gladtbam.koi.player.engine.toSubtitleTrack
import kotlinx.coroutines.CompletableDeferred

sealed interface PlayerUiState {
    data object Loading : PlayerUiState

    /** 还没开始播放就失败了，比如读不到条目信息。 */
    data class Failed(val error: PlayerError) : PlayerUiState

    data class Ready(
        val item: MediaItem,
        /** 为 false 时这次观看不记录，控制栏上写着。 */
        val recorded: Boolean = true,
        /** 简介；单集是这一集的。 */
        val overview: String? = null,
        override val isPlaying: Boolean = false,
        /** 没暂停：正在播放，或者在缓冲、缓冲好了就播。播放按钮按它显示，按下去做的也是这个。 */
        override val wantsToPlay: Boolean = false,
        override val isBuffering: Boolean = true,
        override val audioOptions: List<AudioOption> = emptyList(),
        override val subtitleOptions: List<SubtitleOption> = emptyList(),
        /** 当前音轨的服务器序号；播放器还没选好时为 null。 */
        override val selectedAudio: Int? = null,
        /** 当前字幕的服务器序号；null 表示没有显示字幕。 */
        override val selectedSubtitle: Int? = null,
        /** 同时显示的第二条字幕的服务器序号；null 表示只显示一条。 */
        val selectedSecondarySubtitle: Int? = null,
        /** 播放中出错；可以从出错的位置重试。 */
        override val error: PlayerError? = null,
        /** 缓冲得太久时找到的原因，见 [StallWatch]；没卡住过、说不准时为 null。 */
        val stall: Stall? = null,
        /** 播的是服务器转出来的流；直接播放原文件时为 null。 */
        val serverStream: ServerStreamInfo? = null,
        /** 服务器给的片源帧率；不知道时为 null。 */
        val contentFrameRate: Float? = null,
        /** 开始播放前按片源帧率切换屏幕刷新率的结果。 */
        val frameRateSwitch: FrameRateSwitch = FrameRateSwitch.Disabled,
        /** 正在播放的版本（原文件），播放信息里显示。 */
        val version: MediaVersion? = null,
        val diagnosticsUpload: DiagnosticsUpload = DiagnosticsUpload.Idle,
        /** 章节，进度条上画出分界，拖动时显示章节名。 */
        val chapters: List<Chapter> = emptyList(),
        /** 从手机传来的字幕，也在 [subtitleOptions] 里。 */
        val localSubtitles: List<LocalSubtitle> = emptyList(),
        /** 可以跳过的片头、片尾等片段，见 [SkipSegments]。 */
        val skipSegments: List<MediaSegment> = emptyList(),
        /** 设置里各种片段怎么跳过；这一集实际用的见 [skipPreferences]。 */
        val skipSettings: SkipPreferences = SkipPreferences(),
        /** 刚自动跳过的片段，还能撤销时不为 null。 */
        val autoSkipped: AutoSkipped? = null,
        /** 这一集里跳远之前播到哪，见 [JumpOrigin]；没跳远过时为 null。 */
        val jumpedFrom: JumpOrigin? = null,
        /** 拖动预览用的缩略图；服务器没生成时为 null，预览只显示时间和章节名。 */
        val trickplay: TrickplayInfo? = null,
        /** 这一季的每一集，控制栏下方“本季剧集”那一排用；不是剧集或者还没读到时为空。 */
        val seasonEpisodes: List<MediaItem> = emptyList(),
        /** 读过 [seasonEpisodes] 了，包括没读到。 */
        val seasonKnown: Boolean = false,
        /** 手机发来的播放队列里，前面、后面还有没有。 */
        val queuedPrevious: Boolean = false,
        val queuedNext: Boolean = false,
        /** SRT 等文字字幕的样式，开始播放时从设置读。 */
        val textSubtitleStyle: TextSubtitleStyle = TextSubtitleStyle(),
        /** 字幕相对视频错开多少。 */
        val subtitleTiming: SubtitleTiming = SubtitleTiming(),
        /** 校正越播越偏的字幕做到哪一步了。 */
        val subtitleAlignment: SubtitleAlignment = SubtitleAlignment.None,
        /** 外挂字幕和片子里的字幕对不上，提示调整；没在提示时为 null。 */
        val subtitleOffer: SubtitleOffer? = null,
        /** 实际的播放速度，1 是正常速度。 */
        val playbackSpeed: Float = 1f,
        /** 正按着键加速。音轨只能直通时变不了速，见 [playingFast]。 */
        val fastWhileHeld: Boolean = false,
        /** 画面怎么放进屏幕，按剧记住。 */
        val pictureSize: PictureSize = PictureSize.ORIGINAL,
        /** 选的视频解码方式，按剧记住。这一集用不了时按自动，见 [selectedDecoding]。 */
        val videoDecoding: VideoDecoding = VideoDecoding.AUTO,
        /** Koi 能不能软解这个视频。 */
        val softwareDecoding: DecodingAbility = DecodingAbility.UNSUPPORTED,
        /** 立体声音轨听左右哪一边，按剧记住。 */
        val stereoSide: StereoSide = StereoSide.BOTH,
        /** 音量提高几分贝，0 是原来的音量。这部剧各集都用它。 */
        val volumeBoostDb: Int = 0,
        /** 暂停一会儿后显示片名和简介，见 [PauseInfoOverlay]。 */
        val pauseInfo: Boolean = true,
        /** 右上角的小时钟什么时候显示。 */
        val playingClock: PlayingClock = PlayingClock.OFF,
        /** 上下有黑边时，对白放到下方的黑边里。 */
        val subtitlesInBlackBar: Boolean = false,
        /** 画面调暗到百分之几，见 [PictureBrightness]。 */
        val pictureBrightnessPercent: Int = PictureBrightness.DEFAULT_PERCENT,
        /** 正按“夜间自动调整”来，见 [NightTime]：亮度和夜间模式改了只在这次有效。 */
        val nightAdjusted: Boolean = false,
        /** 统一各片音量开着，见设置里的同名开关。 */
        val volumeLeveling: Boolean = false,
        /** 夜间模式开着，见设置里的同名开关。 */
        override val nightMode: Boolean = false,
        /** 对白增强的档位，对所有视频都一样。 */
        val dialogueBoost: DialogueBoost = DialogueBoost.OFF,
        /** 字幕的大小和亮度，对所有视频都生效。 */
        val subtitleLook: SubtitleLook = SubtitleLook(),
        /** 音画同步，按输出设备各记各的，对所有视频都一样。 */
        val audioDelays: AudioDelays = AudioDelays(),
        /** 声音正从哪个设备出来。 */
        val soundOutput: SoundOutput = SoundOutput.UNKNOWN,
        /** 睡眠定时；没定时为 null。 */
        val sleepTimer: SleepTimer? = null,
        /** 睡眠定时快到了：还有几秒停止，按任意键取消；没在提示时为 null。 */
        val sleepPromptSeconds: Int? = null,
        /** 选的画质。 */
        val quality: StreamQuality = StreamQuality.AUTO,
        /** 可选的画质，见 [qualityOptions]；只有 [StreamQuality.AUTO] 时不显示画质按钮。 */
        val qualityOptions: List<StreamQuality> = listOf(StreamQuality.AUTO),
        /** 服务器拒绝过转码时为 false，这时限制画质的选项选不了。 */
        val transcodeAllowed: Boolean = true,
        /** 开始播放前量的网速，每秒比特；没量时为 null。 */
        val bandwidth: Long? = null,
        /** [quality] 是按网速自动选的，代替原画。 */
        val autoQuality: Boolean = false,
        /** 顶部的提示（比如按频道键没切成上一集、下一集），过一会儿自己消失。 */
        val notice: PlayerNotice? = null,
        /** 最近一次换画质、换音轨失败的原因，提示 [PlayerNotice.SWITCH_FAILED] 时用。 */
        val switchError: ServerError? = null,
        /** 账号能让服务器在线搜索、下载字幕，字幕面板里显示入口；读不到权限时为 false。 */
        val remoteSubtitlesAllowed: Boolean = false,
        /** 在线搜索字幕的进度；这一集还没搜过时为 null。 */
        val remoteSubtitles: RemoteSubtitleSearch? = null,
    ) : PlayerUiState,
        PlaybackStatus {
        /** 还有比现在低的画质可以换。 */
        val canLowerQuality: Boolean get() = transcodeAllowed && qualityOptions.any { it > quality }

        fun withAdjustments(adjustments: PlaybackAdjustments) = copy(
            volumeLeveling = adjustments.volumeLeveling,
            nightMode = adjustments.nightMode,
            dialogueBoost = adjustments.dialogueBoost,
            subtitleLook = adjustments.subtitleLook,
            audioDelays = adjustments.audioDelays,
        )

        /** 正按着键加速，而且真的快了。 */
        val playingFast: Boolean get() = fastWhileHeld && playbackSpeed >= SpeedControl.HELD_SPEED

        /** 正在用的设备的音画同步，正数让声音晚出现。 */
        val audioDelayMillis: Long get() = audioDelays.of(soundOutput)

        /** 有别的画质可选，显示画质按钮。 */
        val canPickQuality: Boolean get() = qualityOptions.size > 1

        /** 账号能让服务器转码视频。不能时没有画质可选。 */
        val serverDecodes: Boolean get() = qualityOptions.isNotEmpty() && transcodeAllowed

        /** 这个视频实际按哪种方式解码：选的那种用不了时是自动。 */
        val selectedDecoding: VideoDecoding
            get() = when (videoDecoding) {
                VideoDecoding.AUTO -> VideoDecoding.AUTO
                VideoDecoding.SOFTWARE ->
                    if (softwareDecoding == DecodingAbility.UNSUPPORTED) VideoDecoding.AUTO else VideoDecoding.SOFTWARE
                VideoDecoding.SERVER -> if (serverDecodes) VideoDecoding.SERVER else VideoDecoding.AUTO
            }
    }

    /** 播放完了，或者不能继续（比如登录失效），退出播放页。 */
    data object Finished : PlayerUiState
}

/**
 * 文件里有音轨，但一条都播放不了（比如设备不能解码 E-AC-3），这时只有画面没有声音。
 * 还没读到轨道信息时为 false。
 */
internal fun hasNoPlayableAudio(options: List<AudioOption>): Boolean =
    options.isNotEmpty() && options.none { it.available }

/**
 * 轨道面板里的一条音轨。[available] 为 false 表示选不了：设备不能解码，服务器也不能转码。
 * [viaServer] 为 true 时选了要请服务器转码，从当前位置重新开始加载。
 */
data class AudioOption(val track: AudioTrack, val available: Boolean, val viaServer: Boolean = false)

/** 服务器转出来的流：[remux] 为 true 时视频和音频都原样复制、只换了容器，[reason] 是原文件为什么不能直接播放。 */
data class ServerStreamInfo(val remux: Boolean, val reason: TranscodeReason)

internal val SourceChoice.Ready.serverStream: ServerStreamInfo? get() = reason?.let {
    ServerStreamInfo(source.remux, it)
}

/** 把诊断报告传到服务器日志的进度。 */
sealed interface DiagnosticsUpload {
    data object Idle : DiagnosticsUpload

    data object Uploading : DiagnosticsUpload

    /** [fileName] 是服务器上的日志文件名。 */
    data class Done(val fileName: String) : DiagnosticsUpload

    data class Failed(val error: ServerError) : DiagnosticsUpload
}

/** 开始播放前按片源切换屏幕刷新率和分辨率的结果，播放信息里显示。 */
sealed interface FrameRateSwitch {
    /** 设置里关掉了。 */
    data object Disabled : FrameRateSwitch

    /** 服务器没给片源帧率。 */
    data object UnknownFrameRate : FrameRateSwitch

    /** 正在切换。 */
    data object Pending : FrameRateSwitch

    /** 现在的显示模式已经合适。 */
    data object AlreadyMatching : FrameRateSwitch

    /** 屏幕没有合适的显示模式。 */
    data object NoMatchingMode : FrameRateSwitch

    /** [resolution] 是换到的分辨率，没换分辨率时为 null。 */
    data class Switched(val refreshRate: Float, val resolution: String? = null) : FrameRateSwitch

    /** 请求换到 [refreshRate] 了，屏幕一直没换过去（有的盒子不支持）；播放页没回应时为 null。 */
    data class NotApplied(val refreshRate: Float?, val resolution: String? = null) : FrameRateSwitch
}

/**
 * 开始播放前请播放页按 [target] 换屏幕的显示模式，为 null 时换回播放前的。播放页换好（或判断不用换、换不了）后调用 [complete]。
 * 每次请求是一个新对象，连着两集帧率一样也会再收到。
 */
class DisplayModeRequest internal constructor(internal val target: DisplayTarget?) {
    internal val result = CompletableDeferred<FrameRateSwitch>()

    fun complete(result: FrameRateSwitch) {
        this.result.complete(result)
    }
}

data class SubtitleOption(val track: SubtitleTrack, val available: Boolean)

/** 当前字幕该用的地区字形；没有字幕或判断不出来时为 null。 */
internal fun PlayerUiState.Ready.subtitleVariant(): CjkVariant? =
    subtitleOptions.firstOrNull { it.track.index == selectedSubtitle }?.track?.cjkVariant()

sealed interface SubtitleAlignment {
    data object None : SubtitleAlignment

    /** 已经在 [positionMillis] 对准了第一处，等第二处。 */
    data class First(val positionMillis: Long) : SubtitleAlignment

    /** 两处差不多，不用校正。 */
    data object Same : SubtitleAlignment

    /** 两处差得太多，有一处没对准。 */
    data object TooDifferent : SubtitleAlignment
}

sealed interface PlayerError {
    data class Load(val error: ServerError) : PlayerError

    /** 条目没有可以播放的文件。 */
    data object NoMedia : PlayerError

    /**
     * [codeName] 是 Media3 的错误代码名，显示出来方便排查。
     * [transcodeError] 是请服务器转码失败的原因：设备解不了、服务器也转不了时一起提示。
     */
    data class Playback(val kind: PlaybackErrorKind, val codeName: String, val transcodeError: ServerError? = null) :
        PlayerError
}

enum class PlaybackErrorKind {
    NETWORK,

    /** 读取数据出错，但不是连接的问题，比如服务器转出来的数据解析不了。 */
    READ,

    /** 文件格式不支持或已损坏。 */
    FILE,

    /** 设备不能解码。 */
    DECODER,
    AUDIO_OUTPUT,
    UNKNOWN,
}

/**
 * Media3 的错误代码按千位分组：2xxx 读取数据，3xxx 解析文件，4xxx 解码，5xxx 音频输出。
 * 读取数据的错误里只有连接失败、超时、HTTP 出错这几种才说是网络问题；
 * 读的过程中出的其他错（比如分段里的数据解析不了）是 2000，不能说成网络出错。
 */
internal fun playbackErrorKind(errorCode: Int): PlaybackErrorKind = when (errorCode / 1000) {
    2 -> if (errorCode in NETWORK_ERROR_CODES) PlaybackErrorKind.NETWORK else PlaybackErrorKind.READ
    3 -> PlaybackErrorKind.FILE
    4 -> PlaybackErrorKind.DECODER
    5 -> PlaybackErrorKind.AUDIO_OUTPUT
    else -> PlaybackErrorKind.UNKNOWN
}

private val NETWORK_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
)

/**
 * [serverStream] 为 true 时播的是服务器转出来的流，里面只有一条音轨，换别的都要请服务器重新转。
 * 直接播放时，设备能解的直接切换；解不了的和外挂的，[viaServer] 时请服务器转。
 */
internal fun audioOptions(
    version: MediaVersion,
    match: TrackMatch,
    serverStream: Boolean,
    viaServer: Boolean,
): List<AudioOption> = version.audioTracks.map { track ->
    val inStream = match.audio[track.index]?.supported == true
    when {
        serverStream -> AudioOption(track, available = true)
        inStream -> AudioOption(track, available = true)
        viaServer -> AudioOption(track, available = true, viaServer = true)
        else -> AudioOption(track, available = false)
    }
} + match.playerOnlyAudio().map { (index, track) ->
    // 服务器不知道这条音轨，没法转码
    AudioOption(track.toAudioTrack(index), available = track.supported)
}

internal fun subtitleOptions(version: MediaVersion, match: TrackMatch): List<SubtitleOption> =
    version.subtitleTracks.map { SubtitleOption(it, available = match.subtitles[it.index]?.supported == true) } +
        match.playerOnlySubtitles().map { (index, track) ->
            SubtitleOption(track.toSubtitleTrack(index), available = track.supported)
        }

/** 发给服务器的轨道序号：只有播放器读到的轨道、从手机传来的字幕服务器不认识（序号是负数），不发。 */
internal fun Int?.forServer(): Int? = this?.takeIf { it >= 0 }

/** 播放器当前选中的轨道，换算成服务器序号。 */
internal fun selectedAudio(match: TrackMatch): Int? = match.audio.entries.firstOrNull { it.value.selected }?.key

internal fun selectedSubtitle(match: TrackMatch): Int? = match.subtitles.entries.firstOrNull { it.value.selected }?.key

/** 自动跳过的片段：撤销时回到 [itemId] 这一集的 [positionMillis]。跳过片尾后可能已经在播下一集了。 */
data class AutoSkipped(
    val type: SegmentType,
    val itemId: String,
    val positionMillis: Long,
    /** 放的是哪个版本，撤销时还放它。 */
    val versionId: String? = null,
)

/** 播放页顶部的提示。 */
enum class PlayerNotice {
    /** 按频道键：已经是最后一集，或者播放队列的最后一个。 */
    NO_NEXT,
    NO_PREVIOUS,

    /** 找上一集、下一集时服务器出错。 */
    LOOKUP_FAILED,

    /** 手机上点了“接下来播放”，加到了播放队列里。 */
    QUEUED_NEXT,

    /** 手机上点了“加到播放队列”，放在了最后。 */
    QUEUED_LAST,

    /** 跟着一起看的组时按组的播放列表放，不能加到自己的队列里。 */
    QUEUE_LOCKED_IN_GROUP,

    /** 播放队列里有放不了的，跳过了。 */
    QUEUE_ITEM_SKIPPED,

    /** 网速不够播放原文件，按网速降了画质。 */
    BANDWIDTH_LOWERED,

    /** 本机软解跟不上，改由服务器转码了。 */
    SLOW_DECODING_TRANSCODED,

    /** 服务器不让多开连接，改回了一个，也关掉了它的多连接加载。 */
    CONNECTIONS_REFUSED,

    /** 本机软解跟不上，服务器也帮不上，接着在本机播。 */
    SLOW_DECODING,

    /** 在线搜到的字幕下载好了，已经换上。 */
    SUBTITLE_DOWNLOADED,

    /** 附近没有下一句字幕，或者还没读到那里。 */
    NO_SUBTITLE_LINE,

    /** 从手机传来的字幕已经换上。 */
    SUBTITLE_ADDED,

    /** 跟着一起看的组时不能改播放速度。 */
    SPEED_LOCKED_IN_GROUP,

    /** 童锁解开了。 */
    CHILD_LOCK_OFF,

    /** 跟着一起看的组时不能逐帧看。 */
    FRAME_STEP_IN_GROUP,

    /** 跟着一起看的组时不能转到其他设备。 */
    HANDOVER_IN_GROUP,

    /** 选的那台设备没有播起来，在这里接着放。 */
    HANDOVER_FAILED,

    /** 耳机或音箱断开了，自动暂停。 */
    HEADPHONES_DISCONNECTED,
    SCREENSHOT_SAVED,

    /** 系统不让截这个画面。 */
    SCREENSHOT_REFUSED,

    /** 内存或者存储空间不够。 */
    SCREENSHOT_FAILED,

    /** 播放中到了、过了“夜间自动调整”的那段时间，画面或声音跟着变了。 */
    NIGHT_BEGAN,
    NIGHT_ENDED,

    /** 换画质或换音轨时服务器不肯给新的流，原来的接着播；原因在 [PlayerUiState.Ready.switchError]。 */
    SWITCH_FAILED,
}

/** 手机发来的消息；什么时候消失由 PlayerViewModel 按手机给的时长定。 */
data class RemoteMessage(val header: String?, val text: String)
