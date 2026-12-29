package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod as KoiPlayMethod
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerTranscodeReasons
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.server.common.HTTP_FORBIDDEN
import io.github.gladtbam.koi.server.common.HTTP_NOT_FOUND
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import io.github.gladtbam.koi.server.common.externalSubtitleFormat
import io.github.gladtbam.koi.server.common.onLocalClock
import io.github.gladtbam.koi.server.common.withoutToken
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.post
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.trickPlayApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.model.api.ClientLogDocumentResponseDto
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.FontFile
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.QueueItem
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.TranscodeSeekInfo
import org.jellyfin.sdk.model.api.TranscodingProfile
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

/** Jellyfin 用 -1 表示关闭字幕。 */
private const val SUBTITLES_OFF = -1

@Singleton
internal class JellyfinPlaybackService @Inject constructor(private val clients: JellyfinClients) : PlaybackService {

    override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource =
        directPlaySource(session.server.baseUrl, itemId, version, clients.authorizationHeader(session))

    override suspend fun transcodeSource(
        session: Session,
        itemId: String,
        version: MediaVersion,
        request: TranscodeRequest,
    ): ServerResult<PlaybackSource> = clients.call(session, TAG, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        suspend fun ask(allowFmp4: Boolean) = api.mediaInfoApi.getPostedPlaybackInfo(
            UUID.fromString(itemId),
            transcodePlaybackInfo(UUID.fromString(session.userId), version, request, allowFmp4),
        ).content

        val response = ask(allowFmp4 = request.allowAudioCopy).let {
            if (reencodesAudioInFmp4(version, request, it)) ask(allowFmp4 = false) else it
        }
        transcodeSource(
            session.server.baseUrl,
            itemId,
            version,
            request,
            response,
            clients.authorizationHeader(session),
        )
    }

    override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.request(
                method = HttpMethod.DELETE,
                pathTemplate = "/Videos/ActiveEncodings",
                queryParameters = mapOf("deviceId" to api.deviceInfo.id, "playSessionId" to playSessionId),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun account(session: Session): ServerResult<AccountInfo> = clients.call(session, TAG) { api ->
        ServerResult.Success(api.userApi.getCurrentUser().content.toAccountInfo())
    }

    override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> =
        clients.call(session, TAG) { api ->
            ServerResult.Success(api.subtitleApi.getFallbackFontList().content.mapNotNull { it.toRemoteFont() })
        }

    override fun fallbackFontFile(session: Session, name: String): RemoteFile =
        fallbackFontFile(session.server.baseUrl, name, clients.authorizationHeader(session))

    override fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile = RemoteFile(
        url = "${session.server.baseUrl.trimEnd('/')}/Playback/BitrateTest?size=$sizeBytes",
        headers = mapOf("Authorization" to clients.authorizationHeader(session)),
    )

    override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> =
        clients.call(session, TAG) { api ->
            try {
                val segments = api.mediaSegmentApi.getItemSegments(itemId = UUID.fromString(itemId)).content.items
                ServerResult.Success(
                    segments.mapNotNull { segment ->
                        val type = segment.type.toSegmentType() ?: return@mapNotNull null
                        MediaSegment(
                            type = type,
                            startMillis = segment.startTicks / TICKS_PER_MILLISECOND,
                            endMillis = segment.endTicks / TICKS_PER_MILLISECOND,
                        ).takeIf { it.endMillis > it.startMillis }
                    }.sortedBy { it.startMillis },
                )
            } catch (e: InvalidStatusException) {
                // 10.10 以前的服务器没有这个接口
                if (e.status == HTTP_NOT_FOUND) ServerResult.Success(emptyList()) else throw e
            }
        }

    override suspend fun searchRemoteSubtitles(
        session: Session,
        itemId: String,
        version: MediaVersion,
        language: String,
    ): ServerResult<List<RemoteSubtitle>> = clients.call(session, TAG, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        forbiddenAsNotAllowed {
            val results =
                api.subtitleApi
                    .searchRemoteSubtitles(itemId = subtitleTarget(itemId, version), language = language).content
            ServerResult.Success(results.mapNotNull { it.toRemoteSubtitle() })
        }
    }

    override suspend fun downloadRemoteSubtitle(
        session: Session,
        itemId: String,
        version: MediaVersion,
        subtitleId: String,
    ): ServerResult<Int?> = clients.call(session, TAG, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        forbiddenAsNotAllowed {
            // 存好后服务器排队刷新条目，新字幕稍后才出现在条目里；不告诉新字幕的序号
            api.subtitleApi.downloadRemoteSubtitles(itemId = subtitleTarget(itemId, version), subtitleId = subtitleId)
            ServerResult.Success(null)
        }
    }

    /** 多版本时每个版本是一个条目，字幕存到这个版本的文件旁边。 */
    private fun subtitleTarget(itemId: String, version: MediaVersion): UUID =
        jellyfinIdOrNull(version.id) ?: UUID.fromString(itemId)

    /** 账号没有“允许管理字幕”时服务器返回 403。 */
    private inline fun <T> forbiddenAsNotAllowed(block: () -> ServerResult<T>): ServerResult<T> = try {
        block()
    } catch (e: InvalidStatusException) {
        if (e.status == HTTP_FORBIDDEN) ServerResult.Failure(ServerError.NOT_ALLOWED) else throw e
    }

    /** 缩略图信息都在条目详情里（见 [trickplayFor]），用不着另外问。 */
    override suspend fun trickplay(session: Session, itemId: String): ServerResult<List<TrickplayInfo>> =
        ServerResult.Success(emptyList())

    override suspend fun trickplayTile(
        session: Session,
        itemId: String,
        mediaSourceId: String,
        width: Int,
        index: Int,
    ): ServerResult<ByteArray> = clients.call(session, TAG, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        val tile = api.trickPlayApi.getTrickplayTileImage(
            itemId = UUID.fromString(itemId),
            width = width,
            index = index,
            mediaSourceId = mediaSourceId.toUUIDOrNull(),
        ).content
        ServerResult.Success(tile)
    }

    override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> =
        clients.call(session, TAG) { api ->
            try {
                // SDK 1.9 没有封装这个接口；字符串请求体按 text/plain 发送
                val document =
                    api.post<ClientLogDocumentResponseDto>("/ClientLog/Document", requestBody = report).content
                ServerResult.Success(document.fileName)
            } catch (e: InvalidStatusException) {
                // 服务器设置里关掉了“允许客户端上传日志”
                if (e.status == HTTP_FORBIDDEN) ServerResult.Failure(ServerError.CLIENT_LOG_DISABLED) else throw e
            }
        }

    override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.reportPlaybackStart(report.toStartInfo())
            ServerResult.Success(Unit)
        }

    override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.reportPlaybackProgress(report.toProgressInfo())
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

    override suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?> =
        clients.call(session, TAG, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val response =
                api.userDataApi.getItemUserData(
                    itemId = UUID.fromString(itemId),
                    userId = UUID.fromString(session.userId),
                )
            val played = response.content.lastPlayedDate?.atZone(ZoneId.systemDefault())?.toInstant()
            ServerResult.Success(played?.onLocalClock(response.getHeader("Date")))
        }

    private companion object {
        const val TAG = "JellyfinPlaybackService"
    }
}

internal fun PlaybackReport.toStartInfo() = PlaybackStartInfo(
    itemId = UUID.fromString(itemId),
    mediaSourceId = mediaSourceId,
    playSessionId = playSessionId,
    positionTicks = positionMillis * TICKS_PER_MILLISECOND,
    isPaused = isPaused,
    audioStreamIndex = audioStreamIndex,
    subtitleStreamIndex = subtitleStreamIndex ?: SUBTITLES_OFF,
    canSeek = true,
    isMuted = false,
    playMethod = playMethod.toJellyfin(),
    repeatMode = RepeatMode.REPEAT_NONE,
    playbackOrder = PlaybackOrder.DEFAULT,
    nowPlayingQueue = queue?.toJellyfin(),
    playlistItemId = queuedItem?.playlistItemId,
)

internal fun PlaybackReport.toProgressInfo() = PlaybackProgressInfo(
    itemId = UUID.fromString(itemId),
    mediaSourceId = mediaSourceId,
    playSessionId = playSessionId,
    positionTicks = positionMillis * TICKS_PER_MILLISECOND,
    isPaused = isPaused,
    audioStreamIndex = audioStreamIndex,
    subtitleStreamIndex = subtitleStreamIndex ?: SUBTITLES_OFF,
    canSeek = true,
    isMuted = false,
    playMethod = playMethod.toJellyfin(),
    repeatMode = RepeatMode.REPEAT_NONE,
    playbackOrder = PlaybackOrder.DEFAULT,
    nowPlayingQueue = queue?.toJellyfin(),
    playlistItemId = queuedItem?.playlistItemId,
)

private fun List<QueuedItem>.toJellyfin(): List<QueueItem> =
    map { QueueItem(id = UUID.fromString(it.itemId), playlistItemId = it.playlistItemId) }

private val QueuedItem.playlistItemId: String get() = "playlistItem$number"

private fun KoiPlayMethod.toJellyfin(): PlayMethod = when (this) {
    KoiPlayMethod.DIRECT_PLAY -> PlayMethod.DIRECT_PLAY
    KoiPlayMethod.DIRECT_STREAM -> PlayMethod.DIRECT_STREAM
    KoiPlayMethod.TRANSCODE -> PlayMethod.TRANSCODE
}

/** SDK 已经把服务器给的 UTC 时间换成了本机时区的时间，按本机时区换回来；不然换时区后会以为字体都改过了。 */
internal fun FontFile.toRemoteFont(): RemoteFont? {
    val name = name?.takeIf { it.isNotBlank() } ?: return null
    return RemoteFont(name, size, dateModified.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
}

/** 令牌放在请求头里。文件名按路径的一段编码，空格是 %20。 */
internal fun fallbackFontFile(baseUrl: String, name: String, authorization: String): RemoteFile = RemoteFile(
    url = "${baseUrl.trimEnd('/')}/FallbackFont/Fonts/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}",
    headers = mapOf("Authorization" to authorization),
)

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
        externalSubtitles = subtitleFiles(base, itemId, sourceId, version, includeEmbedded = false),
    )
}

/**
 * 字幕文件的地址。请求原格式，服务器原样返回文件，ASS 的样式和字体段都保留。
 * 片子里的字幕（[includeEmbedded]）服务器会先从文件里取出来，第一次请求要等它读完整个文件。
 */
private fun subtitleFiles(
    base: String,
    itemId: String,
    sourceId: String,
    version: MediaVersion,
    includeEmbedded: Boolean,
): List<ExternalSubtitle> = version.subtitleTracks
    .filter { includeEmbedded || it.isExternal }
    .mapNotNull { track ->
        val format = externalSubtitleFormat(track.codec) ?: return@mapNotNull null
        ExternalSubtitle(
            index = track.index,
            url = "$base/Videos/$itemId/$sourceId/Subtitles/${track.index}/Stream.$format",
            format = format,
            language = track.language,
            title = track.title,
        )
    }

/** HLS 的一种分段格式，[container] 是 ts 或 mp4。视频两种一样，免得服务器因为视频挑分段格式。 */
private fun hlsProfile(container: String, request: TranscodeRequest, audioCodecs: List<String>) = TranscodingProfile(
    container = container,
    type = DlnaProfileType.VIDEO,
    videoCodec = request.tsVideoCodecs.joinToString(","),
    audioCodec = audioCodecs.joinToString(","),
    protocol = MediaStreamProtocol.HLS,
    estimateContentLength = false,
    enableMpegtsM2TsMode = false,
    transcodeSeekInfo = TranscodeSeekInfo.AUTO,
    copyTimestamps = false,
    context = EncodingContext.STREAMING,
    enableSubtitlesInManifest = false,
    maxAudioChannels = request.maxAudioChannels.toString(),
    minSegments = 1,
    segmentLength = 0,
    breakOnNonKeyFrames = true,
    conditions = emptyList(),
    enableAudioVbrEncoding = true,
)

/**
 * 转码请求：不直接播放（Koi 自己判断过了，能直接播放时不会来问），视频和音频能原样转发就转发，不能才转码。
 * 分段给两种，TS 在前、fMP4 在后，服务器挑能原样复制更多的那种，一样时用 TS
 * （见 [TranscodeRequest.tsAudioCodecs]、[TranscodeRequest.fmp4AudioCodecs]）。
 * [allowFmp4] 为 false 时只给 TS：不让原样复制音频，或者服务器选了 fMP4 却要重新编码音频（[reencodesAudioInFmp4]）时用。
 * 不指定字幕（-1），服务器就不会把字幕烧进画面。
 */
internal fun transcodePlaybackInfo(
    userId: UUID,
    version: MediaVersion,
    request: TranscodeRequest,
    allowFmp4: Boolean = true,
): PlaybackInfoDto {
    val profile = DeviceProfile(
        name = "Koi",
        maxStreamingBitrate = request.maxBitrate,
        maxStaticBitrate = request.maxBitrate,
        directPlayProfiles = emptyList(),
        transcodingProfiles = listOfNotNull(
            // Jellyfin 的 TS 分段装不下 DTS，给了也会去掉；留着的话服务器以为 TS 能原样复制 DTS，就不挑 fMP4 了
            hlsProfile("ts", request, request.tsAudioCodecs.filter { it != "dts" }.ifEmpty { listOf("aac") }),
            if (allowFmp4) hlsProfile("mp4", request, request.fmp4AudioCodecs) else null,
        ),
        containerProfiles = emptyList(),
        // 转出来的视频不超过设备解码器的尺寸
        codecProfiles = listOf("h264", "hevc").map { codec ->
            CodecProfile(
                type = CodecType.VIDEO,
                codec = codec,
                conditions = listOf(
                    ProfileCondition(
                        condition = ProfileConditionType.LESS_THAN_EQUAL,
                        property = ProfileConditionValue.WIDTH,
                        value = request.maxWidth.toString(),
                        isRequired = false,
                    ),
                    ProfileCondition(
                        condition = ProfileConditionType.LESS_THAN_EQUAL,
                        property = ProfileConditionValue.HEIGHT,
                        value = request.maxHeight.toString(),
                        isRequired = false,
                    ),
                ),
                applyConditions = emptyList(),
            )
        },
        subtitleProfiles = emptyList(),
    )
    return PlaybackInfoDto(
        userId = userId,
        maxStreamingBitrate = request.maxBitrate,
        audioStreamIndex = request.audioIndex,
        subtitleStreamIndex = SUBTITLES_OFF,
        maxAudioChannels = request.maxAudioChannels,
        mediaSourceId = version.id,
        deviceProfile = profile,
        enableDirectPlay = false,
        enableDirectStream = true,
        enableTranscoding = true,
        allowVideoStreamCopy = request.allowVideoCopy,
        allowAudioStreamCopy = request.allowAudioCopy,
        autoOpenLiveStream = false,
        alwaysBurnInSubtitleWhenTranscoding = false,
    )
}

/**
 * 服务器选了 fMP4 分段，却要重新编码音频。选分段时它只看编码名，真正转码时还要看声道数和码率：
 * 5.1 声道 24 位的 FLAC 有 3.6 Mbps，总码率上限 20 Mbps 时音频最多 3.5 Mbps，就会重新编码。
 * 重新编码的音频在 fMP4 里开头的时间戳是负数，Media3 播不了，要改用 TS。
 */
internal fun reencodesAudioInFmp4(
    version: MediaVersion,
    request: TranscodeRequest,
    response: PlaybackInfoResponse,
): Boolean {
    val source = response.mediaSources.firstOrNull { it.id == version.id } ?: response.mediaSources.firstOrNull()
    val url = source?.transcodingUrl ?: return false
    fun parameter(name: String) = ServerTranscodeReasons.parameter(url, name)
    if (parameter("SegmentContainer") != "mp4") return false
    val index = request.audioIndex ?: source.defaultAudioStreamIndex
    val audio = source.mediaStreams.orEmpty().firstOrNull {
        it.type == MediaStreamType.AUDIO && it.index == index
    } ?: return true
    // 能原样复制时，服务器只留下原来的编码
    if (!parameter("AudioCodec").equals(audio.codec, ignoreCase = true)) return true
    val maxChannels = parameter("TranscodingMaxAudioChannels")?.toIntOrNull()
    if (maxChannels != null && (audio.channels ?: 0) !in 1..maxChannels) return true
    val maxBitrate = parameter("AudioBitrate")?.toIntOrNull()
    return maxBitrate != null && (audio.bitRate ?: 0) > maxBitrate
}

/**
 * 服务器给的转码地址。地址里带着令牌（ApiKey），去掉后改放在请求头里，
 * 播放列表和分段的地址照着这个地址生成，也就都不带令牌。
 *
 * 片子里的字幕和字体服务器能单独取出来，和外挂字幕一样交给 Koi 渲染；字体只在有 ASS 字幕时才要。
 */
internal fun transcodeSource(
    baseUrl: String,
    itemId: String,
    version: MediaVersion,
    request: TranscodeRequest,
    response: PlaybackInfoResponse,
    authorization: String,
): ServerResult<PlaybackSource> {
    when (response.errorCode) {
        null -> Unit
        PlaybackErrorCode.NOT_ALLOWED -> return ServerResult.Failure(ServerError.TRANSCODE_NOT_ALLOWED)
        PlaybackErrorCode.NO_COMPATIBLE_STREAM,
        PlaybackErrorCode.RATE_LIMIT_EXCEEDED,
        -> return ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE)
    }
    val source = response.mediaSources.firstOrNull { it.id == version.id } ?: response.mediaSources.firstOrNull()
    val path = source?.transcodingUrl ?: return ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE)
    val base = baseUrl.trimEnd('/')
    val sourceId = URLEncoder.encode(version.id, "UTF-8")
    val hasAss = version.subtitleTracks.any { externalSubtitleFormat(it.codec) in ASS_FORMATS }
    return ServerResult.Success(
        PlaybackSource(
            url = base + withoutToken(path),
            headers = mapOf("Authorization" to authorization),
            externalSubtitles = subtitleFiles(base, itemId, sourceId, version, includeEmbedded = true),
            // 视频和音频都原样转发、只换容器时，服务器标为转封装
            method = if (source.supportsDirectStream) KoiPlayMethod.DIRECT_STREAM else KoiPlayMethod.TRANSCODE,
            // HLS 流服务器总是标为转码，原样复制了什么要看地址里的原因
            remux = source.supportsDirectStream ||
                (
                    request.allowVideoCopy && request.allowAudioCopy &&
                        ServerTranscodeReasons.copiesBoth(ServerTranscodeReasons.fromUrl(path))
                    ),
            playSessionId = response.playSessionId,
            audioIndex = request.audioIndex ?: source.defaultAudioStreamIndex ?: version.defaultAudioIndex,
            fonts = if (!hasAss) {
                emptyList()
            } else {
                version.attachments.filter { it.isFont }.map {
                    FontAttachment(
                        url = "$base/Videos/$itemId/$sourceId/Attachments/${it.index}",
                        fileName = it.fileName,
                    )
                }
            },
        ),
    )
}

private val ASS_FORMATS = setOf("ass", "ssa")

/** Koi 只认会跳过的片段；UNKNOWN 不显示跳过按钮。 */
internal fun MediaSegmentType.toSegmentType(): SegmentType? = when (this) {
    MediaSegmentType.INTRO -> SegmentType.INTRO
    MediaSegmentType.OUTRO -> SegmentType.OUTRO
    MediaSegmentType.RECAP -> SegmentType.RECAP
    MediaSegmentType.PREVIEW -> SegmentType.PREVIEW
    MediaSegmentType.COMMERCIAL -> SegmentType.COMMERCIAL
    MediaSegmentType.UNKNOWN -> null
}
