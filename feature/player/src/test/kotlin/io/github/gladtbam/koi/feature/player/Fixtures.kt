package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.DecodeOptions
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.PlaybackDevice
import io.github.gladtbam.koi.player.engine.TranscodeReason
import kotlinx.coroutines.CompletableDeferred

internal fun audioTrack(index: Int, language: String) = AudioTrack(
    index = index,
    codec = "aac",
    profile = null,
    language = language,
    title = null,
    channels = 2,
    isDefault = false,
)

internal fun subtitleTrack(index: Int, language: String, external: Boolean = false) = SubtitleTrack(
    index = index,
    codec = "ass",
    language = language,
    title = null,
    isDefault = false,
    isForced = false,
    isExternal = external,
    isHearingImpaired = false,
)

internal fun mediaVersion(audio: List<AudioTrack> = emptyList(), subtitles: List<SubtitleTrack> = emptyList()) =
    MediaVersion(
        id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

internal fun episode(id: String) = MediaItem(id = id, type = MediaType.EPISODE, name = id, seriesId = "series")

internal fun movie(id: String) = MediaItem(id = id, type = MediaType.MOVIE, name = id)

internal fun itemDetail(item: MediaItem, version: MediaVersion = mediaVersion()) = ItemDetail(
    item = item, originalTitle = null, overview = null, genres = emptyList(), officialRating = null,
    communityRating = null,
    endYear = null, continuing = false, backdrop = null, versions = listOf(version),
)

/** [details] 里没有的条目读不到。 */
internal class FakeLibrary : MediaLibraryService by unused() {
    val details = mutableMapOf<String, ServerResult<ItemDetail>>()
    val detailRequests = mutableListOf<String>()
    var nextEpisode: suspend (episodeId: String) -> ServerResult<MediaItem?> = { ServerResult.Success(null) }
    var personItems: suspend (personId: String) -> ServerResult<List<MediaItem>> = { ServerResult.Success(emptyList()) }
    var previousEpisode: suspend (episodeId: String) -> ServerResult<MediaItem?> = { ServerResult.Success(null) }

    /** 按季号列出的单集，[seasons] 和 [episodes] 用。 */
    var episodesBySeason: Map<Int, List<MediaItem>> = emptyMap()

    override suspend fun seasons(session: Session, seriesId: String) = ServerResult.Success(
        episodesBySeason.keys.map { MediaItem("season$it", MediaType.SEASON, "第 $it 季", seasonNumber = it) },
    )

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String) =
        ServerResult.Success(episodesBySeason.getValue(seasonId.removePrefix("season").toInt()))

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> {
        detailRequests += itemId
        return details.getValue(itemId)
    }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String) =
        nextEpisode.invoke(episodeId)

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String) =
        previousEpisode.invoke(episodeId)

    override suspend fun personItems(session: Session, personId: String, limit: Int) = personItems.invoke(personId)
}

internal fun playing(
    item: MediaItem = episode("e1"),
    version: MediaVersion = mediaVersion(),
    timings: SubtitleTimings = SubtitleTimings(),
) = PlayingItem(testSession, item, version, subtitleTimings = timings)

/** 正在播 e1 的播放页。 */
internal fun stage(ready: PlayerUiState.Ready = PlayerUiState.Ready(item = episode("e1"))) = PlayerStage().apply {
    playing = playing()
    show(ready)
}

internal val originalSource = PlaybackSource("http://nas/original", emptyMap(), emptyList())
internal val streamSource =
    PlaybackSource(
        "http://nas/stream",
        emptyMap(),
        emptyList(),
        method = PlayMethod.TRANSCODE,
        playSessionId = "transcode",
    )

/** 判断规则在 player:engine 里测过，这里只看问设备时带上了什么、答案怎么用。[reason] 返回 null 时能直接播放。 */
internal class FakePlaybackDevice : PlaybackDevice {
    var reason: (StreamQuality, DecodeOptions) -> TranscodeReason? = { _, _ -> null }

    /** 服务器一定要重新编码视频。 */
    var reencodes = false

    /** 设备能硬解 HEVC，请服务器转码时先要它。 */
    var hevc = false
    var hdr: (HdrVideoMode, serverAllowed: Boolean) -> HdrOutput = { _, _ -> HdrOutput.ORIGINAL }

    override fun hdrOutput(version: MediaVersion, mode: HdrVideoMode, serverAllowed: Boolean) = hdr(mode, serverAllowed)

    override fun softwareDecoding(version: MediaVersion) = DecodingAbility.OK

    override fun videoDecoding(version: MediaVersion, chosen: VideoDecoding, serverAllowed: Boolean) =
        if (chosen == VideoDecoding.SERVER && !serverAllowed) VideoDecoding.AUTO else chosen

    override fun directPlayReason(
        version: MediaVersion,
        audioIndex: Int?,
        quality: StreamQuality,
        options: DecodeOptions,
    ) = reason(quality, options)

    override fun reencodesVideo(
        version: MediaVersion,
        failedVideo: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
    ) = reencodes

    override fun transcodeRequest(
        version: MediaVersion,
        audioIndex: Int?,
        failedVideo: Boolean,
        failedAudio: Boolean,
        quality: StreamQuality,
        options: DecodeOptions,
        avoidHevc: Boolean,
    ) = TranscodeRequest(
        audioIndex = audioIndex,
        videoCodecs = if (hevc && !avoidHevc) listOf("hevc", "h264") else listOf("h264"),
        audioCodecs = listOf("aac"),
        maxWidth = quality.maxWidth ?: 0,
        maxHeight = 0,
        maxBitrate = 0,
        maxAudioChannels = 2,
        allowVideoCopy = !failedVideo && !reencodes,
        allowAudioCopy = !failedAudio,
    )
}

/** 请求转码时回答 [result]；[gate] 不为 null 时等它放行才回答。 */
internal class FakePlaybackServer : PlaybackService by unused() {
    var result: ServerResult<PlaybackSource> = ServerResult.Success(streamSource)
    var gate: CompletableDeferred<Unit>? = null
    val requests = mutableListOf<TranscodeRequest>()

    override fun directPlaySource(session: Session, itemId: String, version: MediaVersion) = originalSource

    override suspend fun transcodeSource(
        session: Session,
        itemId: String,
        version: MediaVersion,
        request: TranscodeRequest,
    ): ServerResult<PlaybackSource> {
        requests += request
        gate?.await()
        return result
    }
}
