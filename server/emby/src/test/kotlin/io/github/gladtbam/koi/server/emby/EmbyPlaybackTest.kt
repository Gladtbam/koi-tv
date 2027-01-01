package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.MediaAttachment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.TranscodeRequest
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyPlaybackTest {

    private val base = "https://nas/emby"
    private val headers = mapOf("X-Emby-Token" to "secret-token")

    private fun subtitle(index: Int, codec: String, external: Boolean) = SubtitleTrack(
        index = index,
        codec = codec,
        language = "chi",
        title = null,
        isDefault = false,
        isForced = false,
        isExternal = external,
        isHearingImpaired = false,
    )

    private val version = MediaVersion(
        id = "mediasource_417", name = "S01E01", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = emptyList(),
        subtitleTracks = listOf(
            subtitle(2, "ass", external = false),
            subtitle(3, "subrip", external = true),
            subtitle(5, "PGSSUB", external = true),
            subtitle(6, "dvdsub", external = true),
        ),
        defaultAudioIndex = 1,
        defaultSubtitleIndex = null,
        attachments = listOf(
            MediaAttachment(7, "0R1PFAIO.RQUC3IMT.ttf", "font/ttf"),
            MediaAttachment(8, "cover.jpg", "image/jpeg"),
        ),
    )

    private val session = Session(
        server = ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, base),
        userId = "u1",
        userName = "koi",
        accessToken = "secret-token",
    )

    @Test
    fun `直接播放原文件，令牌只放在请求头里`() {
        val http = EmbyHttp(OkHttpClient(), EmbyClientInfo("Koi", "0.1.0", "dev1") { "TV" })
        val source = EmbyPlaybackService(http).directPlaySource(session, "417", version)
        assertEquals("https://nas/emby/Videos/417/stream?Static=true&MediaSourceId=mediasource_417", source.url)
        assertFalse(source.url.contains("secret-token"))
        assertEquals("secret-token", source.headers["X-Emby-Token"])
        assertTrue(source.headers["X-Emby-Authorization"]!!.contains("Token=\"secret-token\""))
        assertEquals(PlayMethod.DIRECT_PLAY, source.method)
        // 直接播放时片子里的字幕由播放器自己读，只下载外挂的
        assertEquals(listOf(3, 5), source.externalSubtitles.map { it.index })
        assertTrue(source.externalSubtitles.none { it.url.contains("secret-token") })
    }

    @Test
    fun `字幕按原格式下载，PGS 用 pgssub 取回 sup`() {
        val files = subtitleFiles(base, "417", "mediasource_417", version, includeEmbedded = true)
        assertEquals(listOf(2, 3, 5), files.map { it.index })
        assertEquals(listOf("ass", "srt", "sup"), files.map { it.format })
        assertEquals("https://nas/emby/Videos/417/mediasource_417/Subtitles/2/Stream.ass", files[0].url)
        assertEquals("https://nas/emby/Videos/417/mediasource_417/Subtitles/3/Stream.srt", files[1].url)
        assertEquals("https://nas/emby/Videos/417/mediasource_417/Subtitles/5/Stream.pgssub", files[2].url)
    }

    private val request = TranscodeRequest(
        audioIndex = null,
        videoCodecs = listOf("h264", "av1"),
        audioCodecs = listOf("truehd", "flac", "aac", "eac3"),
        maxWidth = 1920,
        maxHeight = 1080,
        maxBitrate = 20_000_000,
        maxAudioChannels = 6,
    )

    @Test
    fun `转码请求：不直接播放也不要直接串流，不烧录字幕，只要 TS 装得下的编码`() {
        val info = transcodePlaybackInfo("u1", version, request)
        assertFalse(info.enableDirectPlay)
        assertFalse(info.enableDirectStream)
        assertTrue(info.enableTranscoding)
        assertEquals(-1, info.subtitleStreamIndex)
        assertEquals("mediasource_417", info.mediaSourceId)
        val profile = info.deviceProfile.transcodingProfiles.single()
        assertEquals("ts", profile.container)
        assertEquals("hls", profile.protocol)
        assertEquals("h264", profile.videoCodec)
        assertEquals("aac,eac3", profile.audioCodec)
        assertEquals("6", profile.maxAudioChannels)
        val json = EmbyJson.encodeToString(PlaybackInfoRequestDto.serializer(), info)
        assertTrue(json, json.contains("\"DeviceProfile\":{\"Name\":\"Koi\""))
        assertTrue(json, json.contains("\"SubtitleStreamIndex\":-1"))
        // 没选音轨时不发这个字段，让服务器用默认音轨
        assertFalse(json, json.contains("AudioStreamIndex"))
    }

    @Test
    fun `先要 HEVC 时排在 H_264 前面，两种都不超过设备的尺寸`() {
        val info = transcodePlaybackInfo("u1", version, request.copy(videoCodecs = listOf("hevc", "h264")))
        assertEquals("hevc,h264", info.deviceProfile.transcodingProfiles.single().videoCodec)
        assertEquals("ts", info.deviceProfile.transcodingProfiles.single().container)
        for (codec in listOf("h264", "hevc")) {
            val limits = info.deviceProfile.codecProfiles.single { it.codec == codec }.conditions
            assertEquals(listOf("Width" to "1920", "Height" to "1080"), limits.map { it.property to it.value })
        }
    }

    @Test
    fun `转码地址接在 emby 路径后面，去掉令牌，片子里的字幕和字体单独下载`() {
        val response = PlaybackInfoResponseDto(
            mediaSources = listOf(
                MediaSourceDto(
                    id = "mediasource_417",
                    transcodingUrl = "/videos/417/master.m3u8?DeviceId=dev1&MediaSourceId=mediasource_417" +
                        "&PlaySessionId=ps1&api_key=secret-token&VideoCodec=h264&AudioStreamIndex=1",
                    defaultAudioStreamIndex = 1,
                ),
            ),
            playSessionId = "ps1",
        )
        val result = transcodeSource(base, "417", version, request, response, headers)
        val source = (result as ServerResult.Success).value
        assertEquals(
            "https://nas/emby/videos/417/master.m3u8?DeviceId=dev1&MediaSourceId=mediasource_417" +
                "&PlaySessionId=ps1&VideoCodec=h264&AudioStreamIndex=1",
            source.url,
        )
        assertEquals(PlayMethod.TRANSCODE, source.method)
        assertEquals("ps1", source.playSessionId)
        assertEquals(1, source.audioIndex)
        assertEquals(headers, source.headers)
        assertEquals(listOf(2, 3, 5), source.externalSubtitles.map { it.index })
        assertEquals(
            listOf("https://nas/emby/Videos/417/mediasource_417/Attachments/7/Stream"),
            source.fonts.map { it.url },
        )
        assertEquals("0R1PFAIO.RQUC3IMT.ttf", source.fonts.single().fileName)
    }

    @Test
    fun `没有 ASS 字幕时不下载字体`() {
        val noAss = version.copy(subtitleTracks = listOf(subtitle(3, "subrip", external = true)))
        val response = PlaybackInfoResponseDto(
            mediaSources = listOf(
                MediaSourceDto(id = "mediasource_417", transcodingUrl = "/videos/417/master.m3u8?a=1"),
            ),
            playSessionId = "ps1",
        )
        val source = (transcodeSource(base, "417", noAss, request, response, headers) as ServerResult.Success).value
        assertEquals(emptyList<Any>(), source.fonts)
        // 地址里没有原因时按转码显示
        assertFalse(source.remux)
    }

    @Test
    fun `地址里的原因说明只换容器时按转封装显示`() {
        fun remux(url: String) = (
            transcodeSource(
                base,
                "417",
                version,
                request,
                PlaybackInfoResponseDto(
                    mediaSources = listOf(MediaSourceDto(id = "mediasource_417", transcodingUrl = url)),
                    playSessionId = "ps1",
                ),
                headers,
            ) as ServerResult.Success
            ).value.remux
        assertTrue(remux("/videos/417/master.m3u8?TranscodeReasons=ContainerNotSupported"))
        assertFalse(remux("/videos/417/master.m3u8?TranscodeReasons=VideoCodecNotSupported,ContainerNotSupported"))
    }

    @Test
    fun `服务器不允许或给不出转码地址`() {
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_NOT_ALLOWED),
            transcodeSource(base, "417", version, request, PlaybackInfoResponseDto(errorCode = "NotAllowed"), headers),
        )
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE),
            transcodeSource(
                base,
                "417",
                version,
                request,
                PlaybackInfoResponseDto(errorCode = "NoCompatibleStream"),
                headers,
            ),
        )
        assertEquals(
            ServerResult.Failure(ServerError.TRANSCODE_UNAVAILABLE),
            transcodeSource(
                base,
                "417",
                version,
                request,
                PlaybackInfoResponseDto(mediaSources = listOf(MediaSourceDto(id = "mediasource_417"))),
                headers,
            ),
        )
    }

    @Test
    fun `从用户信息里读出转封装、转码权限，没写时当作允许`() {
        val limited = EmbyJson.decodeFromString(
            UserDto.serializer(),
            """{"Id":"u1","Policy":{"IsAdministrator":false,"EnablePlaybackRemuxing":true,""" +
                """"EnableVideoPlaybackTranscoding":false,"EnableAudioPlaybackTranscoding":false}}""",
        )
        assertEquals(
            PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = false),
            limited.policy.toPlaybackPermissions(),
        )
        val unknown = EmbyJson.decodeFromString(UserDto.serializer(), """{"Id":"u1","Policy":{}}""")
        assertEquals(PlaybackPermissions.ALL, unknown.policy.toPlaybackPermissions())
        val noPolicy = EmbyJson.decodeFromString(UserDto.serializer(), """{"Id":"u1"}""")
        assertEquals(PlaybackPermissions.ALL, noPolicy.policy.toPlaybackPermissions())
    }

    @Test
    fun `管理员或者允许管理字幕时才能在线搜索字幕`() {
        fun policy(body: String) = EmbyJson.decodeFromString(UserDto.serializer(), """{"Id":"u1","Policy":{$body}}""")
            .policy.toPlaybackPermissions().remoteSubtitles
        assertEquals(true, policy(""""IsAdministrator":true,"EnableSubtitleManagement":false"""))
        assertEquals(true, policy(""""IsAdministrator":false,"EnableSubtitleManagement":true"""))
        assertEquals(false, policy(""""IsAdministrator":false,"EnableSubtitleManagement":false"""))
        assertEquals(false, policy(""))
        val noPolicy = EmbyJson.decodeFromString(UserDto.serializer(), """{"Id":"u1"}""")
        assertEquals(false, noPolicy.policy.toPlaybackPermissions().remoteSubtitles)
    }

    @Test
    fun `搜到的字幕换成 Koi 的模型，下载结果里有新字幕的序号`() {
        val results = EmbyJson.decodeFromString(
            ListSerializer(RemoteSubtitleInfoDto.serializer()),
            """
            [
              {"ThreeLetterISOLanguageName":"chi","Id":"os-42","ProviderName":"Open Subtitles","Name":"异国日记 01.ass",
               "Format":"ass","Author":"字幕组","Comment":"","DateCreated":"2025-01-01T00:00:00.0000000Z",
               "CommunityRating":7.5,"DownloadCount":88,"IsHashMatch":true,"IsForced":false,"IsHearingImpaired":false,
               "Language":"zh"},
              {"Name":"没有编号"}
            ]
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                RemoteSubtitle(
                    id = "os-42",
                    name = "异国日记 01.ass",
                    provider = "Open Subtitles",
                    format = "ass",
                    language = "chi",
                    author = "字幕组",
                    comment = "",
                    downloadCount = 88,
                    rating = 7.5f,
                    hashMatch = true,
                ),
            ),
            results.mapNotNull { it.toRemoteSubtitle() },
        )
        assertEquals(
            7,
            EmbyJson.decodeFromString(SubtitleDownloadResultDto.serializer(), """{"NewIndex":7}""").newIndex,
        )
        assertEquals(null, EmbyJson.decodeFromString(SubtitleDownloadResultDto.serializer(), "{}").newIndex)
    }

    @Test
    fun `进度报告的字段名首字母大写，不发送空字段`() {
        val json = EmbyJson.encodeToString(
            PlaybackProgressDto.serializer(),
            PlaybackProgressDto(
                itemId = "417",
                mediaSourceId = "mediasource_417",
                playSessionId = "ps1",
                positionTicks = 10,
            ),
        )
        assertEquals(
            """{"ItemId":"417","MediaSourceId":"mediasource_417","PlaySessionId":"ps1","PositionTicks":10}""",
            json,
        )
    }
}
