package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.core.model.qualityForBandwidth
import io.github.gladtbam.koi.core.model.qualityOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectPlayCheckTest {

    /** 解得了 H.264 和 8 位 HEVC，解不了 10 位 HEVC；音频除了 WMA 都行。 */
    private val support = object : DecoderSupport {
        override fun canDecodeVideo(video: VideoStream) =
            video.codec == "h264" || (video.codec == "hevc" && video.bitDepth == 8)
        override fun canDecodeAudio(codec: String?) = codec != "wmav2"
        override val maxTranscodeWidth = 1920
        override val maxTranscodeHeight = 1080
    }

    private fun audio(index: Int, codec: String, channels: Int = 2, external: Boolean = false) = AudioTrack(
        index,
        codec = codec,
        profile = null,
        language = "jpn",
        title = null,
        channels = channels,
        isDefault = false,
        isExternal = external,
    )

    private fun version(
        container: String? = "mkv",
        videoCodec: String = "hevc",
        bitDepth: Int = 8,
        audio: List<AudioTrack> = listOf(audio(1, "flac")),
        width: Int = 1920,
        height: Int = 1080,
        bitrate: Int? = null,
    ) = MediaVersion(
        id = "v", name = "v", container = container, sizeBytes = null, bitrate = bitrate,
        video = VideoStream(
            videoCodec,
            profile = null,
            width = width,
            height = height,
            bitDepth = bitDepth,
            frameRate = 23.976f,
            dynamicRange = DynamicRange.SDR,
        ),
        audioTracks = audio, subtitleTracks = emptyList(), defaultAudioIndex = 1, defaultSubtitleIndex = null,
    )

    @Test
    fun `本机软解跟不上的视频单独标出原因，也要重新编码`() {
        // 记下来的：VC-1 硬解不了，FFmpeg 软解跟不上
        val slow = object : DecoderSupport by support {
            override fun canDecodeVideo(video: VideoStream) = video.codec != "vc1" && support.canDecodeVideo(video)
            override fun softwareTooSlow(video: VideoStream) = video.codec == "vc1"
        }
        assertEquals(TranscodeReason.SLOW_DECODING, DirectPlayCheck.reason(version(videoCodec = "vc1"), 1, slow))
        assertTrue(DirectPlayCheck.reencodesVideo(version(videoCodec = "vc1"), slow))
        // 容器也读不了时先说容器
        assertEquals(
            TranscodeReason.CONTAINER,
            DirectPlayCheck.reason(version(container = "rmvb", videoCodec = "vc1"), 1, slow),
        )
        assertEquals(TranscodeReason.VIDEO, DirectPlayCheck.reason(version(bitDepth = 10), 1, slow))
    }

    @Test
    fun `设置成转为 SDR 时，设备能解的 HDR 视频也交给服务器重新编码`() {
        val sdrOnly = SdrOnlyDecoderSupport(support)
        val hdr10 = version(bitDepth = 8).let { it.copy(video = it.video!!.copy(dynamicRange = DynamicRange.HDR10)) }
        assertNull(DirectPlayCheck.reason(hdr10, 1, support))
        assertEquals(TranscodeReason.HDR_TO_SDR, DirectPlayCheck.reason(hdr10, 1, sdrOnly))
        assertTrue(DirectPlayCheck.reencodesVideo(hdr10, sdrOnly))
        assertFalse(DirectPlayCheck.transcodeRequest(hdr10, 1, sdrOnly).allowVideoCopy)
        // 设备本来就解不了的按原来的原因说；SDR 和兼容层是 SDR 的杜比视界照样直接播放
        val hdr10TenBit = hdr10.copy(video = hdr10.video!!.copy(bitDepth = 10))
        assertEquals(TranscodeReason.VIDEO, DirectPlayCheck.reason(hdr10TenBit, 1, sdrOnly))
        assertNull(DirectPlayCheck.reason(version(), 1, sdrOnly))
        val dvSdr = hdr10.copy(video = hdr10.video!!.copy(dynamicRange = DynamicRange.DOLBY_VISION_SDR))
        assertNull(DirectPlayCheck.reason(dvSdr, 1, sdrOnly))
    }

    @Test
    fun `选了由服务器转码时，设备能解的视频也重新编码`() {
        val server = ServerOnlyDecoderSupport(support)
        assertEquals(TranscodeReason.DECODING_CHOICE, DirectPlayCheck.reason(version(), 1, server))
        assertTrue(DirectPlayCheck.reencodesVideo(version(), server))
        assertFalse(DirectPlayCheck.transcodeRequest(version(), 1, server).allowVideoCopy)
        // 设备本来就解不了的按原来的原因说；音频照样原样复制
        assertEquals(TranscodeReason.VIDEO, DirectPlayCheck.reason(version(bitDepth = 10), 1, server))
        assertTrue("flac" in DirectPlayCheck.transcodeRequest(version(), 1, server).audioCodecs)
        // 同时要转成 SDR 的 HDR 视频，按选的方式说
        val hdr10 = version().let { it.copy(video = it.video!!.copy(dynamicRange = DynamicRange.HDR10)) }
        assertEquals(TranscodeReason.DECODING_CHOICE, DirectPlayCheck.reason(hdr10, 1, SdrOnlyDecoderSupport(server)))
    }

    @Test
    fun `选了软解时只看 FFmpeg 能不能解，不看设备的解码器`() {
        val software = SoftwareOnlyDecoderSupport(support) { video ->
            when (video.codec) {
                "vc1" -> DecodingAbility.OK
                "h264" -> DecodingAbility.TOO_SLOW
                else -> DecodingAbility.UNSUPPORTED
            }
        }
        assertNull(DirectPlayCheck.reason(version(videoCodec = "vc1"), 1, software))
        assertEquals(TranscodeReason.SLOW_DECODING, DirectPlayCheck.reason(version(videoCodec = "h264"), 1, software))
        assertEquals(TranscodeReason.VIDEO, DirectPlayCheck.reason(version(), 1, software))
    }

    @Test
    fun `都能解时直接播放`() {
        assertNull(DirectPlayCheck.reason(version(), audioIndex = 1, support = support))
    }

    @Test
    fun `按容器、视频、音轨的顺序找原因`() {
        assertEquals(TranscodeReason.CONTAINER, DirectPlayCheck.reason(version(container = "rmvb"), 1, support))
        assertEquals(TranscodeReason.VIDEO, DirectPlayCheck.reason(version(bitDepth = 10), 1, support))
        assertEquals(
            TranscodeReason.AUDIO,
            DirectPlayCheck.reason(version(audio = listOf(audio(1, "wmav2"))), 1, support),
        )
        assertEquals(
            TranscodeReason.EXTERNAL_AUDIO,
            DirectPlayCheck.reason(version(audio = listOf(audio(1, "flac", external = true))), 1, support),
        )
    }

    @Test
    fun `容器写成一串时有一个认识就行，不知道时当作能读`() {
        assertTrue(DirectPlayCheck.containerSupported("mov,mp4,m4a,3gp,3g2,mj2"))
        assertTrue(DirectPlayCheck.containerSupported(null))
        assertFalse(DirectPlayCheck.containerSupported("m2ts"))
        assertFalse(DirectPlayCheck.containerSupported("asf"))
    }

    @Test
    fun `视频能解时允许原样转发，解不了时只转成 H264`() {
        val copy = DirectPlayCheck.transcodeRequest(version(container = "rmvb"), 1, support)
        assertEquals(listOf("h264", "hevc"), copy.videoCodecs)

        val transcode = DirectPlayCheck.transcodeRequest(version(bitDepth = 10), 1, support)
        assertEquals(listOf("h264"), transcode.videoCodecs)
        assertFalse(transcode.allowVideoCopy)
        // 原视频是 H.264 也不能原样复制：设备用不了它（这里是软解跟不上的 Hi10P）
        val slowHi10p = object : DecoderSupport by support {
            override fun canDecodeVideo(video: VideoStream) = false
            override fun softwareTooSlow(video: VideoStream) = true
        }
        assertFalse(
            DirectPlayCheck.transcodeRequest(version(videoCodec = "h264", bitDepth = 10), 1, slowHi10p).allowVideoCopy,
        )
        assertTrue(copy.allowVideoCopy)
        assertEquals(1920, transcode.maxWidth)
        assertEquals(20_000_000, transcode.maxBitrate)
    }

    @Test
    fun `环绕声优先转成 AC-3，能解的音轨原样转发`() {
        val surround =
            DirectPlayCheck.transcodeRequest(version(audio = listOf(audio(1, "truehd", channels = 8))), 1, support)
        assertEquals("ac3", surround.audioCodecs.first())
        assertTrue("truehd" in surround.audioCodecs)

        val stereo = DirectPlayCheck.transcodeRequest(version(audio = listOf(audio(1, "wmav2"))), 1, support)
        assertEquals("aac", stereo.audioCodecs.first())
        assertFalse("wmav2" in stereo.audioCodecs)
    }

    @Test
    fun `直接播放时解码出错的那一路一定转码`() {
        val request = DirectPlayCheck.transcodeRequest(version(videoCodec = "h264"), 1, support, failedVideo = true)

        assertFalse(request.allowVideoCopy)
        assertTrue(request.allowAudioCopy)
        assertEquals(listOf("h264"), request.videoCodecs)
    }

    @Test
    fun `视频解不了、解码出错或超过画质时要重新编码，其余只原样复制`() {
        // 外挂音轨、容器读不了：视频原样复制
        assertFalse(DirectPlayCheck.reencodesVideo(version(audio = listOf(audio(1, "flac", external = true))), support))
        assertTrue(DirectPlayCheck.reencodesVideo(version(bitDepth = 10), support))
        assertTrue(DirectPlayCheck.reencodesVideo(version(videoCodec = "h264"), support, failedVideo = true))
        val big = version(bitrate = 12_000_000)
        assertTrue(DirectPlayCheck.reencodesVideo(big, support, quality = StreamQuality.P1080_10M))
        assertFalse(DirectPlayCheck.reencodesVideo(big, support, quality = StreamQuality.P1080_20M))
    }

    @Test
    fun `视频和无损音轨都原样转发时提高码率上限，给音频留够`() {
        fun request(codec: String, failedVideo: Boolean = false, quality: StreamQuality = StreamQuality.AUTO) =
            DirectPlayCheck.transcodeRequest(
                version(audio = listOf(audio(1, codec, external = true))),
                1,
                support,
                failedVideo = failedVideo,
                quality = quality,
            ).maxBitrate

        assertEquals(25_000_000, request("flac"))
        assertEquals(20_000_000, request("aac"))
        // 视频要重新编码时不提高，免得转出来的视频码率变高
        assertEquals(20_000_000, request("flac", failedVideo = true))
        // 限了画质时不超过它
        assertEquals(20_000_000, request("flac", quality = StreamQuality.P1080_20M))
    }

    @Test
    fun `只是降低画质、设备能硬解 HEVC 时先要 HEVC`() {
        val hevc = object : DecoderSupport by support {
            override fun prefersHevc(video: VideoStream) = video.dynamicRange == DynamicRange.SDR
        }
        fun request(
            version: MediaVersion,
            support: DecoderSupport,
            quality: StreamQuality,
            failedVideo: Boolean = false,
            avoidHevc: Boolean = false,
        ) = DirectPlayCheck.transcodeRequest(version, 1, support, failedVideo, quality = quality, avoidHevc = avoidHevc)

        fun codecs(
            version: MediaVersion = version(videoCodec = "h264", bitrate = 12_000_000),
            support: DecoderSupport = hevc,
            quality: StreamQuality = StreamQuality.P720_3M,
            failedVideo: Boolean = false,
            avoidHevc: Boolean = false,
        ) = request(version, support, quality, failedVideo, avoidHevc).videoCodecs

        assertEquals(listOf("hevc", "h264"), codecs())
        assertEquals(listOf("hevc", "h264"), codecs(version(videoCodec = "hevc", bitrate = 12_000_000)))
        assertEquals("片源设备解不了，转出来的可以", listOf("hevc", "h264"), codecs(version(videoCodec = "vc1")))
        assertEquals("设备不能硬解 HEVC", listOf("h264"), codecs(support = support))
        assertEquals("不用重新编码", listOf("h264"), codecs(quality = StreamQuality.AUTO))
        assertEquals("刚才解不了", listOf("h264"), codecs(failedVideo = true))
        assertEquals("服务器转出来的 HEVC 出过错", listOf("h264"), codecs(avoidHevc = true))

        // 出错以后怎么办要看服务器是怎么给的
        fun video(
            codec: String,
            bitrate: Int?,
            quality: StreamQuality,
            support: DecoderSupport = this.support,
            failedVideo: Boolean = false,
            avoidHevc: Boolean = false,
        ): ServerVideo {
            val version = version(videoCodec = codec, bitrate = bitrate)
            return request(version, support, quality, failedVideo, avoidHevc).serverVideo(version.video)
        }
        assertEquals(ServerVideo.COPIED, video("h264", 12_000_000, StreamQuality.AUTO))
        assertEquals("不知道码率", ServerVideo.COPIED, video("h264", null, StreamQuality.P1080_10M))
        assertEquals("片源也是 HEVC", ServerVideo.COPIED, video("hevc", 12_000_000, StreamQuality.P1080_10M))
        assertEquals("画面要缩小", ServerVideo.H264, video("hevc", 12_000_000, StreamQuality.P720_3M))
        assertEquals("解不了", ServerVideo.H264, video("vc1", 12_000_000, StreamQuality.AUTO))
        assertEquals("刚才解不了", ServerVideo.H264, video("h264", null, StreamQuality.P1080_10M, failedVideo = true))
        assertEquals(ServerVideo.HEVC, video("hevc", 12_000_000, StreamQuality.P720_3M, hevc))
        assertEquals(ServerVideo.H264, video("hevc", 12_000_000, StreamQuality.P720_3M, hevc, avoidHevc = true))
        val server = ServerOnlyDecoderSupport(hevc)
        assertEquals("用户选了服务器转码：多半是硬解有毛病", listOf("h264"), codecs(support = server))
        val software = SoftwareOnlyDecoderSupport(hevc) { DecodingAbility.OK }
        assertEquals("用户选了软解", listOf("h264"), codecs(support = software))
    }

    @Test
    fun `视频原样转发时上限容得下原文件，要重新编码时不提高`() {
        val remux =
            version(bitrate = 28_000_000, width = 3840, height = 2160, audio = listOf(audio(1, "ac3", external = true)))
        val copy = DirectPlayCheck.transcodeRequest(remux, 1, support)
        assertEquals(33_000_000, copy.maxBitrate)
        assertEquals(3840, copy.maxWidth)
        assertEquals(2160, copy.maxHeight)

        val failed = DirectPlayCheck.transcodeRequest(remux, 1, support, failedVideo = true)
        assertEquals(20_000_000, failed.maxBitrate)
        assertEquals(1920, failed.maxWidth)
        val limited = DirectPlayCheck.transcodeRequest(remux, 1, support, quality = StreamQuality.P1080_20M)
        assertEquals(20_000_000, limited.maxBitrate)
        assertEquals(1920, limited.maxWidth)
        // 没超过选的画质，只是换容器
        val small =
            DirectPlayCheck.transcodeRequest(
                version(bitrate = 9_800_000),
                1,
                support,
                quality = StreamQuality.P1080_10M,
            )
        assertEquals(14_800_000, small.maxBitrate)
    }

    @Test
    fun `外挂音轨设备能解时原样转发，限了画质时无损的照样转成有损的`() {
        // DTS 不在转码目标里，只有允许原样转发时才会出现在列表里
        val dts = version(audio = listOf(audio(1, "dts", channels = 6, external = true)))
        val request = DirectPlayCheck.transcodeRequest(dts, 1, support)
        assertTrue("dts" in request.audioCodecs)
        assertTrue(request.allowAudioCopy)

        val limited = DirectPlayCheck.transcodeRequest(dts, 1, support, quality = StreamQuality.P720_3M)
        assertFalse("dts" in limited.audioCodecs)

        val failed = DirectPlayCheck.transcodeRequest(dts, 1, support, failedAudio = true)
        assertFalse("dts" in failed.audioCodecs)
        assertFalse(failed.allowAudioCopy)
    }

    @Test
    fun `原文件超过选的画质时转码，没超过时照样直接播放`() {
        val big = version(bitrate = 12_000_000)
        assertNull(DirectPlayCheck.reason(big, 1, support, StreamQuality.P1080_20M))
        assertEquals(TranscodeReason.QUALITY, DirectPlayCheck.reason(big, 1, support, StreamQuality.P1080_10M))
        // 设备的原因优先
        assertEquals(
            TranscodeReason.VIDEO,
            DirectPlayCheck.reason(version(bitDepth = 10, bitrate = 1), 1, support, StreamQuality.P720_3M),
        )
        // 码率不知道时交给服务器
        assertEquals(TranscodeReason.QUALITY, DirectPlayCheck.reason(version(), 1, support, StreamQuality.P1080_20M))
        // 1920x800 的宽银幕片也算 1080p 以内
        assertNull(
            DirectPlayCheck.reason(version(height = 800, bitrate = 8_000_000), 1, support, StreamQuality.P1080_10M),
        )
    }

    @Test
    fun `限了画质时尺寸和码率不超过它，无损音轨转成有损的`() {
        val request = DirectPlayCheck.transcodeRequest(
            version(videoCodec = "h264", audio = listOf(audio(1, "truehd", channels = 8))),
            1,
            support,
            quality = StreamQuality.P720_3M,
        )
        assertEquals(1280, request.maxWidth)
        assertEquals(720, request.maxHeight)
        assertEquals(3_000_000, request.maxBitrate)
        assertEquals(listOf("h264"), request.videoCodecs)
        assertEquals(listOf("ac3", "eac3", "aac", "opus"), request.audioCodecs)

        val lossy =
            DirectPlayCheck.transcodeRequest(
                version(audio = listOf(audio(1, "aac"))),
                1,
                support,
                quality = StreamQuality.P720_3M,
            )
        assertTrue("aac" in lossy.audioCodecs)
        assertFalse("flac" in lossy.audioCodecs)
    }

    @Test
    fun `只列出会比原文件低的画质`() {
        assertEquals(StreamQuality.entries, version().qualityOptions())
        assertEquals(
            listOf(StreamQuality.AUTO, StreamQuality.P720_3M, StreamQuality.P480_1M5),
            version(width = 1280, height = 720, bitrate = 4_000_000).qualityOptions(),
        )
    }

    @Test
    fun `按网速选画质：只算七成，够就不降，不够选放得下的最高一档，都放不下选最低一档`() {
        val remux = version(bitrate = 30_000_000)
        // 50 Mbps 的七成是 35 Mbps，放得下原文件
        assertNull(remux.qualityForBandwidth(Bandwidth(50_000_000)))
        // 七成是 14 Mbps：20M 一档放不下，选 1080p 10M
        assertEquals(StreamQuality.P1080_10M, remux.qualityForBandwidth(Bandwidth(20_000_000)))
        assertEquals(StreamQuality.P720_3M, remux.qualityForBandwidth(Bandwidth(5_000_000)))
        assertEquals(StreamQuality.P480_1M5, remux.qualityForBandwidth(Bandwidth(1_000_000)))
        // 几个连接加起来够读原文件时不降；不够时，转码的流只能用一个连接读
        assertNull(remux.qualityForBandwidth(Bandwidth(total = 50_000_000, single = 5_000_000)))
        assertEquals(
            StreamQuality.P720_3M,
            remux.qualityForBandwidth(Bandwidth(total = 20_000_000, single = 5_000_000)),
        )
        // 720p 4 Mbps 的片子：比它高的档位不列，七成 7 Mbps 时不用降
        val small = version(width = 1280, height = 720, bitrate = 4_000_000)
        assertNull(small.qualityForBandwidth(Bandwidth(10_000_000)))
        assertEquals(StreamQuality.P720_3M, small.qualityForBandwidth(Bandwidth(5_000_000)))
        // 码率不知道时不降
        assertNull(version(bitrate = null).qualityForBandwidth(Bandwidth(1_000_000)))
    }
}
