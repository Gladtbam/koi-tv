package io.github.gladtbam.koi.core.model

/**
 * 播放用到的服务器接口：直接播放原文件的地址，以及向服务器报告播放进度。
 * 进度报告决定了“继续观看”和已看标记，退出播放时一定要报告结束。
 */
interface PlaybackService {

    /** 直接播放原文件，不经过服务器转码。只拼地址，不发请求。 */
    fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource

    suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit>

    suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit>

    suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit>
}

/** 播放地址。 */
data class PlaybackSource(
    val url: String,
    /** 请求视频和外挂字幕时都要带上，里面有登录令牌。 */
    val headers: Map<String, String>,
    val externalSubtitles: List<ExternalSubtitle>,
) {
    // 请求头里有令牌，不能出现在日志里
    override fun toString(): String =
        "PlaybackSource(url=$url, headers=${headers.keys}, externalSubtitles=$externalSubtitles)"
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
)
