package io.github.gladtbam.koi.core.model

import java.time.Instant
import java.util.Locale

/**
 * 播放用到的服务器接口：直接播放原文件的地址、请服务器转码，以及向服务器报告播放进度。
 * 进度报告决定了“继续观看”和已看标记，退出播放时一定要报告结束。
 */
interface PlaybackService {

    /** 直接播放原文件，不经过服务器转码。只拼地址，不发请求。 */
    fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource

    /**
     * 请服务器把视频转成设备能解码的格式。字幕不烧进画面，仍由 Koi 渲染：
     * 片子里的字幕和字体由服务器单独取出来，放进 [PlaybackSource.externalSubtitles] 和 [PlaybackSource.fonts]。
     * 服务器不允许这个用户转码时返回 [ServerError.TRANSCODE_NOT_ALLOWED]。
     */
    suspend fun transcodeSource(
        session: Session,
        itemId: String,
        version: MediaVersion,
        request: TranscodeRequest,
    ): ServerResult<PlaybackSource>

    /** 当前账号的权限和头像。 */
    suspend fun account(session: Session): ServerResult<AccountInfo>

    /**
     * 服务器的后备字体：管理员在服务器上指定的字体文件夹，客户端下载后给字幕用。
     * 服务器没开启这个功能时是空列表；Emby 没有这个功能，返回 [ServerError.NOT_SUPPORTED]。
     */
    suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>>

    /** 下载后备字体 [name]（[RemoteFont.name]）用的地址和请求头。 */
    fun fallbackFontFile(session: Session, name: String): RemoteFile

    /** 测网速用的地址和请求头：服务器返回 [sizeBytes] 字节的随机数据。 */
    fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile

    /** 停掉服务器上这次播放的转码。报告播放结束时服务器也会停，这是没报告开始就退出时用的。 */
    suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit>

    suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit>

    /**
     * 把诊断报告（纯文本）传到服务器的日志里，返回服务器上的文件名，管理员在服务器的日志页面能看到。
     * 服务器关闭了客户端上传日志时返回 [ServerError.CLIENT_LOG_DISABLED]，
     * 服务器根本没有这个功能（Emby）时返回 [ServerError.NOT_SUPPORTED]。
     */
    suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String>

    /**
     * 服务器标出的片头、片尾这类片段，按开始时间排好。服务器没有片段（没装生成片段的插件，
     * 或者服务器版本不支持）时是空列表，不算出错。
     */
    suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>>

    /**
     * 条目的拖动预览缩略图，每种宽度一份；服务器没生成时是空列表。
     * 只有详情里没带着（[MediaVersion.trickplay] 为 null，比如 Emby）时才要问，开始播放后再问，不耽误打开详情和播放。
     */
    suspend fun trickplay(session: Session, itemId: String): ServerResult<List<TrickplayInfo>>

    /** 拖动预览缩略图的第 [index] 张大图（JPEG），见 [TrickplayInfo]。 */
    suspend fun trickplayTile(
        session: Session,
        itemId: String,
        mediaSourceId: String,
        width: Int,
        index: Int,
    ): ServerResult<ByteArray>

    /**
     * 让服务器在字幕网站上搜索 [version] 的字幕。[language] 是三个字母的语言代码（ISO 639-2，比如 chi、eng、jpn）。
     * 服务器没装字幕插件时结果为空；账号没有权限时失败为 [ServerError.NOT_ALLOWED]。
     */
    suspend fun searchRemoteSubtitles(
        session: Session,
        itemId: String,
        version: MediaVersion,
        language: String,
    ): ServerResult<List<RemoteSubtitle>>

    /**
     * 让服务器下载 [subtitleId]（来自 [searchRemoteSubtitles]）并存成这个版本的外挂字幕。
     * 返回新字幕在版本里的序号：Emby 会告诉，Jellyfin 不告诉（为 null），要重新读条目找出多了哪条。
     * 服务器存好以后还要刷新一下条目，新字幕才出现在条目的字幕里。
     */
    suspend fun downloadRemoteSubtitle(
        session: Session,
        itemId: String,
        version: MediaVersion,
        subtitleId: String,
    ): ServerResult<Int?>

    suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit>

    suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit>

    /** 当前账号最后一次播放 [itemId] 是什么时候，在哪台设备上播放的都算，按这台电视的时钟；没播放过时为 null。 */
    suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?>
}

/** 播放地址。 */
data class PlaybackSource(
    val url: String,
    /** 请求视频和外挂字幕时都要带上，里面有登录令牌。 */
    val headers: Map<String, String>,
    val externalSubtitles: List<ExternalSubtitle>,
    /** 不是 [PlayMethod.DIRECT_PLAY] 时都是服务器生成的 HLS 流。 */
    val method: PlayMethod = PlayMethod.DIRECT_PLAY,
    /** 转码时服务器给的播放标识，报告播放进度时要带上，服务器靠它找到转码任务。直接播放时为 null。 */
    val playSessionId: String? = null,
    /** 转码时流里唯一的那条音轨的服务器序号。直接播放时为 null，音轨都在文件里。 */
    val audioIndex: Int? = null,
    /** 转码时片子里的字体，播放前交给 libass。直接播放时字体从文件里读。 */
    val fonts: List<FontAttachment> = emptyList(),
    /**
     * 服务器把视频和音频都原样复制、只换了容器，见 [ServerTranscodeReasons]。只用来显示：HLS 流向服务器报告时仍是转码，
     * 和服务器自己的判断一致。
     */
    val remux: Boolean = method == PlayMethod.DIRECT_STREAM,
    /** 直接播放时为 null。 */
    val serverVideo: ServerVideo? = null,
) {
    // 请求头里有令牌，不能出现在日志里
    override fun toString(): String =
        "PlaybackSource(method=$method, remux=$remux, url=$url, headers=${headers.keys}, " +
            "externalSubtitles=$externalSubtitles, " +
            "audioIndex=$audioIndex, fonts=${fonts.size})"
}

/** 服务器给的流里，视频是怎么来的。 */
enum class ServerVideo {
    /** 可能是原样复制的：解不了时要请它重新编码。 */
    COPIED,

    /** 一定重新编成了 H.264。 */
    H264,

    /** 重新编码时先用 HEVC。服务器不允许用它编码，或者发现不用重新编码时，也可能不是。 */
    HEVC,
}

/** 片子里的一个字体附件。 */
data class FontAttachment(val url: String, val fileName: String?)

/**
 * 请服务器转码时说明设备能播什么。
 *
 * [videoCodecs] 里的编码服务器可以原样转发，不在其中的转成第一个；[audioCodecs] 同理。
 * 编码名用服务器的写法，比如 h264、hevc、aac、ac3。
 */
data class TranscodeRequest(
    /** 要听的音轨；null 时由服务器选默认的。 */
    val audioIndex: Int?,
    val videoCodecs: List<String>,
    val audioCodecs: List<String>,
    val maxWidth: Int,
    val maxHeight: Int,
    /** 每秒比特数。 */
    val maxBitrate: Int,
    val maxAudioChannels: Int,
    /**
     * false 时视频一定转码，即使格式在 [videoCodecs] 里。设备用不了原来的视频（解不了、软解跟不上、HDR 要转 SDR），
     * 或者直接播放时解码出错、换成转码再试时用。
     */
    val allowVideoCopy: Boolean = true,
    val allowAudioCopy: Boolean = true,
) {
    /**
     * 这样请求时，服务器会怎么给片子里的 [video]。尺寸没超过上限的都可能原样复制，哪怕选了较低的画质：
     * 片子的码率不知道，或者只是加上音轨才超过时，服务器算出来视频不用重新编码。
     */
    fun serverVideo(video: VideoStream?): ServerVideo = when {
        videoCodecs.firstOrNull() == "hevc" -> ServerVideo.HEVC
        allowVideoCopy && (video == null || mayCopy(video)) -> ServerVideo.COPIED
        else -> ServerVideo.H264
    }

    private fun mayCopy(video: VideoStream): Boolean = video.codec?.lowercase(Locale.ROOT) in videoCodecs &&
        (video.width ?: 0) <= maxWidth && (video.height ?: 0) <= maxHeight

    /**
     * 服务器转出的 HLS 默认用 MPEG-TS 分段。Jellyfin 重新编码出的 AAC 前面有 2048 个采样的前导，
     * 放进 fMP4 分段时开头的时间戳是负数，Media3 解析不了；TS 的时间戳不会是负数。
     * TS 只装得下、Media3 也只认得下面这些编码，原样转发的编码只从中挑，其余的让服务器转码。
     */
    val tsVideoCodecs: List<String> get() = videoCodecs.filter { it in TS_VIDEO_CODECS }.ifEmpty { listOf("h264") }
    val tsAudioCodecs: List<String> get() = audioCodecs.filter { it in TS_AUDIO_CODECS }.ifEmpty { listOf("aac") }

    /**
     * fMP4 分段还装得下 FLAC、ALAC、Opus、DTS，无损音轨能原样复制。Jellyfin 两种都给时，按能原样复制的多少挑，
     * 一样多时用先列的 TS：只有音频能原样复制、TS 又装不下时才用 fMP4。和 Jellyfin 官方 Android TV 客户端的
     * 做法一样。它挑了 fMP4 却还要重新编码音频时，Koi 会改成只要 TS，避开上面的负时间戳。
     */
    val fmp4AudioCodecs: List<String> get() = audioCodecs.filter { it in FMP4_AUDIO_CODECS }.ifEmpty { listOf("aac") }

    private companion object {
        val TS_VIDEO_CODECS = setOf("h264", "hevc", "mpeg2video")
        val TS_AUDIO_CODECS = setOf("aac", "mp3", "ac3", "eac3", "dts")
        val FMP4_AUDIO_CODECS = setOf("aac", "mp3", "ac3", "eac3", "alac", "flac", "opus", "dts")
    }
}

/** 外挂的文字字幕。[format] 是文件格式：ass、ssa、srt 或 vtt。 */
data class ExternalSubtitle(
    /** 和 [SubtitleTrack.index] 相同。 */
    val index: Int,
    val url: String,
    val format: String,
    val language: String?,
    val title: String?,
)

/** 报告给服务器的播放状态。 */
data class PlaybackReport(
    val itemId: String,
    val mediaSourceId: String,
    /** 一次播放的标识，开始、进度和结束都用同一个。 */
    val playSessionId: String,
    val positionMillis: Long,
    val isPaused: Boolean,
    val audioStreamIndex: Int?,
    /** null 表示关闭了字幕。 */
    val subtitleStreamIndex: Int?,
    val playMethod: PlayMethod = PlayMethod.DIRECT_PLAY,
    /** 正在播的是播放队列里的哪一个。 */
    val queuedItem: QueuedItem? = null,
    /** 整个播放队列，手机上看得到接下来放什么；只报告给 Jellyfin。服务器已经知道、没有变时为 null。 */
    val queue: List<QueuedItem>? = null,
)

/** 播放队列里的一个。同一个条目可以加好几次，[number] 每次都不同。 */
data class QueuedItem(val number: Int, val itemId: String)

/** 服务器上的一个后备字体文件。[name] 是文件名，[modifiedMillis] 是服务器上的修改时间。 */
data class RemoteFont(val name: String, val sizeBytes: Long, val modifiedMillis: Long?)

/** 要带请求头下载的文件。请求头里有登录令牌，不能出现在日志里。 */
class RemoteFile(val url: String, val headers: Map<String, String>) {
    override fun toString(): String = "RemoteFile(url=$url)"
}
