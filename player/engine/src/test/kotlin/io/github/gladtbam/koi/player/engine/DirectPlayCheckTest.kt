package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectPlayCheckTest {

    /** 解得了 H.264 和 8 位 HEVC，解不了 10 位 HEVC；音频除了 WMA 都行。 */
    private val support = object : DecoderSupport {
        override fun canDecodeVideo(video: VideoStream) = video.codec == "h264" || (video.codec == "hevc" && video.bitDepth == 8)
        override fun canDecodeAudio(codec: String?) = codec != "wmav2"
        override val maxTranscodeWidth = 1920
        override val maxTranscodeHeight = 1080
    }

    private fun audio(index: Int, codec: String, channels: Int = 2, external: Boolean = false) = AudioTrack(
        index, codec = codec, profile = null, language = "jpn", title = null, channels = channels,
        isDefault = false, isExternal = external,
    )

    private fun version(
        container: String? = "mkv",
        videoCodec: String = "hevc",
        bitDepth: Int = 8,
        audio: List<AudioTrack> = listOf(audio(1, "flac")),
    ) = MediaVersion(
        id = "v", name = "v", container = container, sizeBytes = null, bitrate = null,
        video = VideoStream(videoCodec, profile = null, width = 1920, height = 1080, bitDepth = bitDepth, frameRate = 23.976f, dynamicRange = DynamicRange.SDR),
        audioTracks = audio, subtitleTracks = emptyList(), defaultAudioIndex = 1, defaultSubtitleIndex = null,
    )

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
        assertEquals(1920, transcode.maxWidth)
        assertEquals(20_000_000, transcode.maxBitrate)
    }

    @Test
    fun `环绕声优先转成 AC-3，能解的音轨原样转发`() {
        val surround = DirectPlayCheck.transcodeRequest(version(audio = listOf(audio(1, "truehd", channels = 8))), 1, support)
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
    fun `外挂音轨不能原样转发`() {
        val request = DirectPlayCheck.transcodeRequest(version(audio = listOf(audio(1, "dts", channels = 6, external = true))), 1, support)

        assertFalse("dts" in request.audioCodecs)
    }
}
