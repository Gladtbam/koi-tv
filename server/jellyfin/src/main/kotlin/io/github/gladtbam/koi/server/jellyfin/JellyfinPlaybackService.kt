package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode

/** Jellyfin 的时长单位是 100 纳秒。 */
private const val TICKS_PER_MILLISECOND = 10_000L

/** Jellyfin 用 -1 表示关闭字幕。 */
private const val SUBTITLES_OFF = -1

@Singleton
internal class JellyfinPlaybackService @Inject constructor(
    private val clients: JellyfinClients,
) : PlaybackService {

    override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource =
        directPlaySource(session.server.baseUrl, itemId, version, clients.authorizationHeader(session))

    override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.reportPlaybackStart(
                PlaybackStartInfo(
                    itemId = UUID.fromString(report.itemId),
                    mediaSourceId = report.mediaSourceId,
                    playSessionId = report.playSessionId,
                    positionTicks = report.positionMillis * TICKS_PER_MILLISECOND,
                    isPaused = report.isPaused,
                    audioStreamIndex = report.audioStreamIndex,
                    subtitleStreamIndex = report.subtitleStreamIndex ?: SUBTITLES_OFF,
                    canSeek = true,
                    isMuted = false,
                    playMethod = PlayMethod.DIRECT_PLAY,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                ),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.reportPlaybackProgress(
                PlaybackProgressInfo(
                    itemId = UUID.fromString(report.itemId),
                    mediaSourceId = report.mediaSourceId,
                    playSessionId = report.playSessionId,
                    positionTicks = report.positionMillis * TICKS_PER_MILLISECOND,
                    isPaused = report.isPaused,
                    audioStreamIndex = report.audioStreamIndex,
                    subtitleStreamIndex = report.subtitleStreamIndex ?: SUBTITLES_OFF,
                    canSeek = true,
                    isMuted = false,
                    playMethod = PlayMethod.DIRECT_PLAY,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                ),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            // 服务器按结束时的位置更新“继续观看”，看到片尾附近会标记为已看
            api.sessionApi.reportPlaybackStopped(
                PlaybackStopInfo(
                    itemId = UUID.fromString(report.itemId),
                    mediaSourceId = report.mediaSourceId,
                    playSessionId = report.playSessionId,
                    positionTicks = report.positionMillis * TICKS_PER_MILLISECOND,
                    failed = false,
                ),
            )
            ServerResult.Success(Unit)
        }

    private companion object {
        const val TAG = "JellyfinPlaybackService"
    }
}

internal fun directPlaySource(
    baseUrl: String,
    itemId: String,
    version: MediaVersion,
    authorization: String,
): PlaybackSource {
    val base = baseUrl.trimEnd('/')
    val sourceId = URLEncoder.encode(version.id, "UTF-8")
    return PlaybackSource(
        // static=true 让服务器原样返回文件，不转码也不转封装
        url = "$base/Videos/$itemId/stream?static=true&mediaSourceId=$sourceId",
        // 令牌放在请求头里，不放进地址，免得出现在服务器和代理的访问日志里
        headers = mapOf("Authorization" to authorization),
        externalSubtitles = version.subtitleTracks.filter { it.isExternal }.mapNotNull { track ->
            val format = externalSubtitleFormat(track.codec) ?: return@mapNotNull null
            ExternalSubtitle(
                index = track.index,
                // 请求原格式，服务器原样返回文件，ASS 的样式和字体段都保留
                url = "$base/Videos/$itemId/$sourceId/Subtitles/${track.index}/Stream.$format",
                format = format,
                language = track.language,
                title = track.title,
            )
        },
    )
}

/** 外挂字幕请求时用的格式；Koi 不支持的（比如 VobSub）返回 null。 */
internal fun externalSubtitleFormat(codec: String?): String? = when (codec?.lowercase(Locale.ROOT)) {
    "ass" -> "ass"
    "ssa" -> "ssa"
    "subrip", "srt" -> "srt"
    "webvtt", "vtt" -> "vtt"
    "pgssub", "pgs", "hdmv_pgs_subtitle", "sup" -> "sup"
    else -> null
}
