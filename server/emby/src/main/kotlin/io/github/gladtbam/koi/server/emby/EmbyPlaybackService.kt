package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerTranscodeReasons
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.server.common.HTTP_FORBIDDEN
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import io.github.gladtbam.koi.server.common.externalSubtitleFormat
import io.github.gladtbam.koi.server.common.onLocalClock
import io.github.gladtbam.koi.server.common.urlEncode
import io.github.gladtbam.koi.server.common.withoutToken
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer

/** Emby 用 -1 表示关闭字幕。 */
private const val SUBTITLES_OFF = -1

@Singleton
internal class EmbyPlaybackService @Inject constructor(private val http: EmbyHttp) : PlaybackService {

    /**
     * 最近一次下载的缩略图文件。一部片子的 BIF 有几 MB，只留一份。
     * 解析不了时也记下来（值为 null），不然拖动时每换一张缩略图都会再下载一次整个文件。
     */
    private val bifLock = Mutex()
    private var cachedBif: Pair<String, BifFile?>? = null

    override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource {
        val base = session.server.baseUrl.trimEnd('/')
        val sourceId = urlEncode(version.id)
        return PlaybackSource(
            // Static=true 让服务器原样返回文件，不转码也不转封装
            url = "$base/Videos/${urlEncode(itemId)}/stream?Static=true&MediaSourceId=$sourceId",
            // 令牌放在请求头里，不放进地址，免得出现在服务器和代理的访问日志里
            headers = http.playbackHeaders(session),
            externalSubtitles = subtitleFiles(base, itemId, sourceId, version, includeEmbedded = false),
        )
    }

    override suspend fun transcodeSource(
        session: Session,
        itemId: String,
        version: MediaVersion,
        request: TranscodeRequest,
    ): ServerResult<PlaybackSource> = callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
        val body = EmbyJson.encodeToString(
            PlaybackInfoRequestDto.serializer(),
            transcodePlaybackInfo(session.userId, version, request),
        )
        val response = http.post(
            session.server.baseUrl,
            "/Items/${urlEncode(itemId)}/PlaybackInfo",
            session.accessToken,
            body,
            query = mapOf("UserId" to session.userId),
        )
        transcodeSource(
            baseUrl = session.server.baseUrl,
            itemId = itemId,
            version = version,
            request = request,
            response = EmbyJson.decodeFromString<PlaybackInfoResponseDto>(response),
            headers = http.playbackHeaders(session),
        )
    }

    override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> = callEmby(TAG) {
        http.delete(
            session.server.baseUrl,
            "/Videos/ActiveEncodings",
            session.accessToken,
            mapOf("DeviceId" to http.info.deviceId, "PlaySessionId" to playSessionId),
        )
        ServerResult.Success(Unit)
    }

    override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> =
        report(session, "/Sessions/Playing", report.toDto(eventName = null))

    override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> =
        report(session, "/Sessions/Playing/Progress", report.toDto(eventName = "TimeUpdate"))

    override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> =
        // 服务器按结束时的位置更新“继续观看”，看到片尾附近会标记为已看
        report(
            session,
            "/Sessions/Playing/Stopped",
            PlaybackProgressDto(
                itemId = report.itemId,
                mediaSourceId = report.mediaSourceId,
                playSessionId = report.playSessionId,
                positionTicks = report.positionMillis * TICKS_PER_MILLISECOND,
            ),
        )

    override suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?> =
        callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
            val path = "/Users/${urlEncode(session.userId)}/Items/${urlEncode(itemId)}"
            val (body, serverDate) = http.getDated(session.server.baseUrl, path, session.accessToken)
            val played = instant(EmbyJson.decodeFromString(BaseItemDto.serializer(), body).userData?.lastPlayedDate)
            ServerResult.Success(played?.onLocalClock(serverDate))
        }

    private suspend fun report(session: Session, path: String, dto: PlaybackProgressDto): ServerResult<Unit> =
        callEmby(TAG) {
            http.post(
                session.server.baseUrl,
                path,
                session.accessToken,
                EmbyJson.encodeToString(PlaybackProgressDto.serializer(), dto),
            )
            ServerResult.Success(Unit)
        }

    /** Emby 没有客户端上传日志的接口。 */
    override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> =
        ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override suspend fun searchRemoteSubtitles(
        session: Session,
        itemId: String,
        version: MediaVersion,
        language: String,
    ): ServerResult<List<RemoteSubtitle>> = callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
        forbiddenAsNotAllowed {
            val body = http.get(
                session.server.baseUrl,
                "/Items/${urlEncode(itemId)}/RemoteSearch/Subtitles/${urlEncode(language)}",
                session.accessToken,
                query = mapOf("MediaSourceId" to version.id),
            )
            val results = EmbyJson.decodeFromString(ListSerializer(RemoteSubtitleInfoDto.serializer()), body)
            ServerResult.Success(results.mapNotNull { it.toRemoteSubtitle() })
        }
    }

    override suspend fun downloadRemoteSubtitle(
        session: Session,
        itemId: String,
        version: MediaVersion,
        subtitleId: String,
    ): ServerResult<Int?> = callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
        forbiddenAsNotAllowed {
            val body = http.post(
                session.server.baseUrl,
                "/Items/${urlEncode(itemId)}/RemoteSearch/Subtitles/${urlEncode(subtitleId)}",
                session.accessToken,
                body = null,
                query = mapOf("MediaSourceId" to version.id),
            )
            // 旧版本可能什么都不返回
            val index = body.takeIf { it.isNotBlank() }
                ?.let { EmbyJson.decodeFromString(SubtitleDownloadResultDto.serializer(), it).newIndex }
            ServerResult.Success(index)
        }
    }

    /** 账号没有管理字幕的权限时服务器返回 403。 */
    private inline fun <T> forbiddenAsNotAllowed(block: () -> ServerResult<T>): ServerResult<T> = try {
        block()
    } catch (e: EmbyStatusException) {
        if (e.status == HTTP_FORBIDDEN) ServerResult.Failure(ServerError.NOT_ALLOWED) else throw e
    }

    override suspend fun account(session: Session): ServerResult<AccountInfo> = callEmby(TAG) {
        val path = "/Users/${urlEncode(session.userId)}"
        val user = EmbyJson.decodeFromString<UserDto>(http.get(session.server.baseUrl, path, session.accessToken))
        ServerResult.Success(
            AccountInfo(
                permissions = user.policy.toPlaybackPermissions(),
                avatarPath = user.primaryImageTag?.let { "$path/Images/Primary?tag=${urlEncode(it)}" },
                syncPlay = SyncPlayAccess.NONE,
                administrator = user.policy?.isAdministrator == true,
            ),
        )
    }

    /** Emby 没有后备字体。 */
    override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> =
        ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override fun fallbackFontFile(session: Session, name: String): RemoteFile =
        throw UnsupportedOperationException("Emby 没有后备字体")

    override fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile = RemoteFile(
        url = "${session.server.baseUrl.trimEnd('/')}/Playback/BitrateTest?Size=$sizeBytes",
        headers = http.playbackHeaders(session),
    )

    /** Emby 把片头片尾标在章节里；没有 Emby Premiere 的服务器不会检测片头，这时是空列表。 */
    override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> =
        callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
            val body =
                http.get(
                    session.server.baseUrl,
                    "/Users/${urlEncode(session.userId)}/Items/${urlEncode(itemId)}",
                    session.accessToken,
                )
            val item = EmbyJson.decodeFromString<BaseItemDto>(body)
            ServerResult.Success(markerSegments(item.markerChapters, item.runTimeTicks))
        }

    override suspend fun trickplay(session: Session, itemId: String): ServerResult<List<TrickplayInfo>> =
        callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
            val body = http.get(
                session.server.baseUrl,
                "/Items/${urlEncode(itemId)}/ThumbnailSet",
                session.accessToken,
                mapOf("Width" to THUMBNAIL_WIDTH),
            )
            ServerResult.Success(
                listOfNotNull(EmbyJson.decodeFromString<ThumbnailSetDto>(body).toTrickplayInfo(THUMBNAIL_WIDTH)),
            )
        }

    /**
     * 缩略图在一个 BIF 文件里，第一次要时整个下载下来，之后都从里面取。
     * 每张“拼图”只有一张缩略图（见 [toTrickplayInfo]），所以 [index] 就是缩略图的序号。
     */
    override suspend fun trickplayTile(
        session: Session,
        itemId: String,
        mediaSourceId: String,
        width: Int,
        index: Int,
    ): ServerResult<ByteArray> = callEmby(TAG, notFound = ServerError.ITEM_NOT_FOUND) {
        val key = "${session.server.id}/$itemId/$mediaSourceId/$width"
        val bif = bifLock.withLock {
            val cached = cachedBif
            if (cached != null && cached.first == key) {
                cached.second
            } else {
                val bytes = http.bytes(
                    session.server.baseUrl,
                    "/Videos/${urlEncode(itemId)}/index.bif",
                    session.accessToken,
                    mapOf("Width" to width, "MediaSourceId" to mediaSourceId),
                )
                BifFile.parse(bytes).also { cachedBif = key to it }
            }
        }
        val image = bif?.image(index) ?: return@callEmby ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
        ServerResult.Success(image)
    }

    private companion object {
        const val TAG = "EmbyPlaybackService"

        /** 拖动预览用的缩略图宽度，像素。 */
        const val THUMBNAIL_WIDTH = 320
    }
}

private fun PlaybackReport.toDto(eventName: String?) = PlaybackProgressDto(
    itemId = itemId,
    mediaSourceId = mediaSourceId,
    playSessionId = playSessionId,
    positionTicks = positionMillis * TICKS_PER_MILLISECOND,
    isPaused = isPaused,
    audioStreamIndex = audioStreamIndex,
    subtitleStreamIndex = subtitleStreamIndex ?: SUBTITLES_OFF,
    playMethod = when (playMethod) {
        PlayMethod.DIRECT_PLAY -> "DirectPlay"
        PlayMethod.DIRECT_STREAM -> "DirectStream"
        PlayMethod.TRANSCODE -> "Transcode"
    },
    canSeek = true,
    eventName = eventName,
)

/**
 * 字幕文件的地址。请求原格式，服务器原样返回，ASS 的样式和字体段都保留。
 * 片子里的字幕（[includeEmbedded]）服务器要先从文件里取出来，第一次请求要等它读完整个文件。
 * PGS 在 Emby 里的格式名是 pgssub，取回来的就是 .sup 文件。
 */
internal fun subtitleFiles(
    base: String,
    itemId: String,
    sourceId: String,
    version: MediaVersion,
    includeEmbedded: Boolean,
): List<ExternalSubtitle> = version.subtitleTracks
    .filter { includeEmbedded || it.isExternal }
    .mapNotNull { track ->
        val format = externalSubtitleFormat(track.codec) ?: return@mapNotNull null
        val requested = if (format == FORMAT_SUP) "pgssub" else format
        ExternalSubtitle(
            index = track.index,
            url = "$base/Videos/${urlEncode(itemId)}/$sourceId/Subtitles/${track.index}/Stream.$requested",
            format = format,
            language = track.language,
            title = track.title,
        )
    }

private const val FORMAT_SUP = "sup"

/**
 * 转码请求：不直接播放（Koi 自己判断过了，能直接播放时不会来问），也不要 Emby 的“直接串流”
 * （那是原样的整个文件，Koi 照样播不了）。视频和音频能原样转发就转发，不能才转码。
 * 分段用 MPEG-TS，转发的编码只留 TS 装得下的。不指定字幕（-1），服务器就不会把字幕烧进画面。
 */
internal fun transcodePlaybackInfo(
    userId: String,
    version: MediaVersion,
    request: TranscodeRequest,
): PlaybackInfoRequestDto {
    val videoCodecs = request.tsVideoCodecs
    val audioCodecs = request.tsAudioCodecs
    val profile = DeviceProfileDto(
        name = "Koi",
        maxStreamingBitrate = request.maxBitrate,
        transcodingProfiles = listOf(
            TranscodingProfileDto(
                container = "ts",
                type = "Video",
                videoCodec = videoCodecs.joinToString(","),
                audioCodec = audioCodecs.joinToString(","),
                protocol = "hls",
                context = "Streaming",
                maxAudioChannels = request.maxAudioChannels.toString(),
                minSegments = 1,
                breakOnNonKeyFrames = true,
                copyTimestamps = false,
            ),
        ),
        // 转出来的视频不超过设备解码器的尺寸
        codecProfiles = listOf("h264", "hevc").map { codec ->
            CodecProfileDto(
                type = "Video",
                codec = codec,
                conditions = listOf(
                    ProfileConditionDto("LessThanEqual", "Width", request.maxWidth.toString(), isRequired = false),
                    ProfileConditionDto("LessThanEqual", "Height", request.maxHeight.toString(), isRequired = false),
                ),
            )
        },
    )
    return PlaybackInfoRequestDto(
        userId = userId,
        maxStreamingBitrate = request.maxBitrate,
        audioStreamIndex = request.audioIndex,
        subtitleStreamIndex = SUBTITLES_OFF,
        maxAudioChannels = request.maxAudioChannels,
        mediaSourceId = version.id,
        deviceProfile = profile,
        enableDirectPlay = false,
        enableDirectStream = false,
        enableTranscoding = true,
        allowVideoStreamCopy = request.allowVideoCopy,
        allowAudioStreamCopy = request.allowAudioCopy,
        isPlayback = true,
        autoOpenLiveStream = false,
    )
}

/**
 * 服务器给的转码地址是相对服务器根目录的（不带 `/emby`），接在 `…/emby` 后面。
 * 地址里带着令牌（api_key），去掉后改放在请求头里，播放列表和分段的地址照着它生成，也就都不带令牌。
 * 片子里的字幕和字体服务器能单独取出来，和外挂字幕一样交给 Koi 渲染；字体只在有 ASS 字幕时才要。
 */
internal fun transcodeSource(
    baseUrl: String,
    itemId: String,
    version: MediaVersion,
    request: TranscodeRequest,
    response: PlaybackInfoResponseDto,
    headers: Map<String, String>,
): ServerResult<PlaybackSource> {
    when (response.errorCode) {
        null -> Unit
        "NotAllowed" -> return ServerResult.Failure(ServerError.TRANSCODE_NOT_ALLOWED)
        else -> return ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE)
    }
    val source = response.mediaSources.firstOrNull { it.id == version.id } ?: response.mediaSources.firstOrNull()
    val path = source?.transcodingUrl?.takeIf {
        it.isNotBlank()
    } ?: return ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE)
    val base = baseUrl.trimEnd('/')
    val sourceId = urlEncode(version.id)
    val hasAss = version.subtitleTracks.any { externalSubtitleFormat(it.codec) in ASS_FORMATS }
    return ServerResult.Success(
        PlaybackSource(
            url = base + withoutToken(path.withLeadingSlash()),
            headers = headers,
            externalSubtitles = subtitleFiles(base, itemId, sourceId, version, includeEmbedded = true),
            method = PlayMethod.TRANSCODE,
            // 原样复制了什么要看地址里的原因；地址里没有原因时按转码显示
            remux = request.allowVideoCopy && request.allowAudioCopy &&
                ServerTranscodeReasons.copiesBoth(ServerTranscodeReasons.fromUrl(path)),
            playSessionId = response.playSessionId,
            audioIndex = request.audioIndex ?: source.defaultAudioStreamIndex ?: version.defaultAudioIndex,
            fonts = if (!hasAss) {
                emptyList()
            } else {
                version.attachments.filter { it.isFont }.map {
                    FontAttachment(
                        url = "$base/Videos/${urlEncode(itemId)}/$sourceId/Attachments/${it.index}/Stream",
                        fileName = it.fileName,
                    )
                }
            },
        ),
    )
}

private val ASS_FORMATS = setOf("ass", "ssa")

private fun String.withLeadingSlash() = if (startsWith('/')) this else "/$this"
