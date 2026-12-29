package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaAttachment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TranscodeRequest
import java.util.UUID
import org.jellyfin.sdk.model.api.AudioSpatialFormat
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.VideoRange
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinTranscodeTest {

    private val baseUrl = "http://nas:8096/"
    private val authorization = "MediaBrowser Client=\"Koi\", Token=\"secret-token\""

    private fun subtitle(index: Int, codec: String, external: Boolean = false) = SubtitleTrack(
        index = index,
        codec = codec,
        language = "chi",
        title = null,
        isDefault = false,
        isForced = false,
        isExternal = external,
        isHearingImpaired = false,
    )

    private fun version(subtitles: List<SubtitleTrack>) = MediaVersion(
        id = "abc123", name = "1080p", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = listOf(
            AudioTrack(
                index = 1,
                codec = "flac",
                profile = null,
                language = "jpn",
                title = null,
                channels = 2,
                isDefault = true,
            ),
        ),
        subtitleTracks = subtitles,
        defaultAudioIndex = 1,
        defaultSubtitleIndex = null,
        attachments = listOf(
            MediaAttachment(index = 5, fileName = "cover.jpg", mimeType = "image/jpeg"),
            MediaAttachment(index = 6, fileName = "FZLanTing.ttf", mimeType = "application/x-truetype-font"),
            MediaAttachment(index = 7, fileName = "Subset.OTF", mimeType = null),
        ),
    )

    private val request = TranscodeRequest(
        audioIndex = 1,
        videoCodecs = listOf("h264"),
        audioCodecs = listOf("aac", "ac3", "flac"),
        maxWidth = 1920,
        maxHeight = 1080,
        maxBitrate = 20_000_000,
        maxAudioChannels = 6,
    )

    private fun response(
        transcodingUrl: String? = "/videos/item-1/master.m3u8?DeviceId=dev&MediaSourceId=abc123&VideoCodec=h264" +
            "&PlaySessionId=play-1&ApiKey=secret-token&TranscodeReasons=VideoCodecNotSupported",
        errorCode: PlaybackErrorCode? = null,
        directStream: Boolean = false,
        streams: List<MediaStream>? = null,
    ) = PlaybackInfoResponse(
        mediaSources = listOf(
            MediaSourceInfo(
                protocol = MediaProtocol.FILE,
                type = MediaSourceType.DEFAULT,
                id = "abc123",
                isRemote = false,
                readAtNativeFramerate = false,
                ignoreDts = false,
                ignoreIndex = false,
                genPtsInput = false,
                supportsTranscoding = true,
                supportsDirectStream = directStream,
                supportsDirectPlay = false,
                isInfiniteStream = false,
                useMostCompatibleTranscodingProfile = false,
                requiresOpening = false,
                requiresClosing = false,
                requiresLooping = false,
                supportsProbing = true,
                hasSegments = false,
                transcodingSubProtocol = MediaStreamProtocol.HLS,
                transcodingUrl = transcodingUrl,
                mediaStreams = streams,
            ),
        ),
        playSessionId = "play-1",
        errorCode = errorCode,
    )

    private fun transcode(
        version: MediaVersion =
            version(listOf(subtitle(3, "ass"), subtitle(4, "pgssub"), subtitle(8, "subrip", external = true))),
        response: PlaybackInfoResponse = response(),
    ): ServerResult<PlaybackSource> = transcodeSource(baseUrl, "item-1", version, request, response, authorization)

    private fun transcodeSourceFor(url: String, request: TranscodeRequest) =
        transcodeSource(baseUrl, "item-1", version(emptyList()), request, response(transcodingUrl = url), authorization)

    @Test
    fun `请求不直接播放、不烧字幕，TS 分段在前，只转发 TS 装得下的编码`() {
        val dto = transcodePlaybackInfo(UUID.randomUUID(), version(emptyList()), request)

        assertEquals(false, dto.enableDirectPlay)
        assertEquals(true, dto.allowVideoStreamCopy)
        assertEquals(-1, dto.subtitleStreamIndex)
        assertEquals(false, dto.alwaysBurnInSubtitleWhenTranscoding)
        assertEquals(1, dto.audioStreamIndex)
        assertEquals("abc123", dto.mediaSourceId)
        val (ts, fmp4) = checkNotNull(dto.deviceProfile).transcodingProfiles
        assertEquals("ts", ts.container)
        assertEquals("h264", ts.videoCodec)
        assertEquals("aac,ac3", ts.audioCodec)
        assertEquals("6", ts.maxAudioChannels)
        // fMP4 装得下 FLAC，能原样复制无损音轨时服务器会挑它
        assertEquals("mp4", fmp4.container)
        assertEquals("h264", fmp4.videoCodec)
        assertEquals("aac,ac3,flac", fmp4.audioCodec)

        // DTS 只给 fMP4：Jellyfin 的 TS 分段装不下
        val dts =
            transcodePlaybackInfo(
                UUID.randomUUID(),
                version(emptyList()),
                request.copy(audioCodecs = listOf("aac", "dts")),
            )
        val (dtsTs, dtsFmp4) = checkNotNull(dts.deviceProfile).transcodingProfiles
        assertEquals("aac", dtsTs.audioCodec)
        assertEquals("aac,dts", dtsFmp4.audioCodec)
        val profiles = checkNotNull(dto.deviceProfile).codecProfiles
        assertEquals(listOf("h264", "hevc"), profiles.map { it.codec })
        for (limits in profiles.map { it.conditions.orEmpty() }) {
            assertEquals("1920", limits.single { it.property == ProfileConditionValue.WIDTH }.value)
            assertEquals("1080", limits.single { it.property == ProfileConditionValue.HEIGHT }.value)
        }
    }

    @Test
    fun `服务器选了 fMP4 却要重新编码音频时，改成只要 TS`() {
        fun reencodes(query: String, channels: Int? = 6, bitrate: Int? = 3_640_354) = reencodesAudioInFmp4(
            version(emptyList()),
            request,
            response("/videos/item-1/master.m3u8?$query", streams = listOf(flac(channels, bitrate))),
        )

        val copied = "SegmentContainer=mp4&AudioCodec=flac&TranscodingMaxAudioChannels=6&AudioBitrate=3640354"
        assertFalse(reencodes(copied))
        // 总码率上限低时，留给音频的码率不够
        assertTrue(reencodes(copied.replace("3640354", "3584000")))
        assertFalse(reencodes(copied.replace("3640354", "3584000"), bitrate = null))
        // 声道太多或者不知道有几个
        assertTrue(reencodes(copied.replace("Channels=6", "Channels=2")))
        assertTrue(reencodes(copied, channels = null))
        // 不能原样复制时，服务器列出全部能转成的编码
        assertTrue(reencodes(copied.replace("flac", "aac%2Cac3%2Cflac")))
        // TS 没有这个问题；没给转码地址时留给后面报错
        assertFalse(reencodes("SegmentContainer=ts&AudioCodec=aac,ac3"))
        assertFalse(reencodesAudioInFmp4(version(emptyList()), request, response(transcodingUrl = null)))

        val tsOnly = transcodePlaybackInfo(UUID.randomUUID(), version(emptyList()), request, allowFmp4 = false)
        assertEquals("ts", checkNotNull(tsOnly.deviceProfile).transcodingProfiles.single().container)
    }

    private fun flac(channels: Int?, bitrate: Int?) = MediaStream(
        type = MediaStreamType.AUDIO,
        index = 1,
        codec = "flac",
        channels = channels,
        bitRate = bitrate,
        isInterlaced = false,
        isDefault = true,
        isForced = false,
        isHearingImpaired = false,
        isOriginal = false,
        isExternal = true,
        isTextSubtitleStream = false,
        supportsExternalStream = false,
        videoRange = VideoRange.UNKNOWN,
        videoRangeType = VideoRangeType.UNKNOWN,
        audioSpatialFormat = AudioSpatialFormat.NONE,
    )

    @Test
    fun `转码地址去掉令牌，令牌放在请求头里`() {
        val source = (transcode() as ServerResult.Success).value

        assertEquals(PlayMethod.TRANSCODE, source.method)
        assertEquals(
            "http://nas:8096/videos/item-1/master.m3u8?DeviceId=dev&MediaSourceId=abc123&VideoCodec=h264" +
                "&PlaySessionId=play-1&TranscodeReasons=VideoCodecNotSupported",
            source.url,
        )
        assertFalse(source.url.contains("secret-token"))
        assertEquals(authorization, source.headers["Authorization"])
        assertEquals("play-1", source.playSessionId)
        assertEquals(1, source.audioIndex)
    }

    @Test
    fun `片子里的字幕也单独取，和外挂字幕一起交给播放器`() {
        val source = (transcode() as ServerResult.Success).value

        assertEquals(listOf(3, 4, 8), source.externalSubtitles.map { it.index })
        assertEquals("http://nas:8096/Videos/item-1/abc123/Subtitles/3/Stream.ass", source.externalSubtitles[0].url)
        assertEquals("http://nas:8096/Videos/item-1/abc123/Subtitles/4/Stream.sup", source.externalSubtitles[1].url)
    }

    @Test
    fun `有 ASS 字幕时取字体附件，不取图片`() {
        val source = (transcode() as ServerResult.Success).value

        assertEquals(
            listOf(
                "http://nas:8096/Videos/item-1/abc123/Attachments/6",
                "http://nas:8096/Videos/item-1/abc123/Attachments/7",
            ),
            source.fonts.map { it.url },
        )
    }

    @Test
    fun `没有 ASS 字幕时不取字体`() {
        val source = (transcode(version = version(listOf(subtitle(4, "pgssub")))) as ServerResult.Success).value

        assertTrue(source.fonts.isEmpty())
    }

    @Test
    fun `只换容器时是转封装`() {
        val source = (transcode(response = response(directStream = true)) as ServerResult.Success).value

        assertEquals(PlayMethod.DIRECT_STREAM, source.method)
        assertTrue(source.remux)
    }

    @Test
    fun `HLS 流里视频和音频都原样复制时按转封装显示，向服务器报告仍是转码`() {
        fun source(url: String, request: TranscodeRequest = this.request) =
            (transcodeSourceFor(url, request) as ServerResult.Success).value

        val remux = source("/videos/item-1/master.m3u8?VideoCodec=h264&AudioCodec=ac3&TranscodeReasons=DirectPlayError")
        assertEquals(PlayMethod.TRANSCODE, remux.method)
        assertTrue(remux.remux)
        // 逗号可能被编码
        assertTrue(source("/videos/item-1/master.m3u8?TranscodeReasons=DirectPlayError%2CContainerNotSupported").remux)
        // 有视频、音频或码率方面的原因时是转码
        for (reasons in listOf(
            "VideoCodecNotSupported,DirectPlayError",
            "AudioChannelsNotSupported",
            "ContainerBitrateExceedsLimit",
        )) {
            assertFalse(reasons, source("/videos/item-1/master.m3u8?TranscodeReasons=$reasons").remux)
        }
        // 地址里没有原因时不知道，按转码
        assertFalse(source("/videos/item-1/master.m3u8?VideoCodec=h264").remux)
        // Koi 不让原样复制视频时一定是转码
        assertFalse(
            source(
                "/videos/item-1/master.m3u8?TranscodeReasons=DirectPlayErro" +
                    "r",
                request.copy(allowVideoCopy = false),
            ).remux,
        )
    }

    @Test
    fun `服务器不允许转码或转不了时报错`() {
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_NOT_ALLOWED),
            transcode(response = response(errorCode = PlaybackErrorCode.NOT_ALLOWED)),
        )
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE),
            transcode(response = response(errorCode = PlaybackErrorCode.RATE_LIMIT_EXCEEDED)),
        )
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE),
            transcode(response = response(transcodingUrl = null)),
        )
    }
}
