package io.github.gladtbam.koi.player.engine

import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.player.engine.DeviceDecoderSupport.Companion.ffmpegCanDecode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDecoderSupportTest {

    private val koiFfmpeg =
        setOf(
            MimeTypes.VIDEO_H264,
            MimeTypes.VIDEO_H265,
            MimeTypes.VIDEO_VC1,
            MimeTypes.VIDEO_MPEG2,
            MimeTypes.VIDEO_MP4V,
        )

    private fun canDecode(
        mimeType: String,
        interlaced: Boolean = false,
        width: Int = 1920,
        height: Int = 1080,
        frameRate: Double = 23.976,
    ) = ffmpegCanDecode(mimeType, interlaced, width, height, frameRate) { it in koiFfmpeg }

    @Test
    fun `设备解不了的 VC-1、MPEG-2、MPEG-4、H_264 和 HEVC 用 FFmpeg 软解`() {
        assertTrue(canDecode(MimeTypes.VIDEO_VC1))
        assertTrue(canDecode(MimeTypes.VIDEO_MPEG2, width = 720, height = 576, frameRate = 25.0))
        assertTrue(canDecode(MimeTypes.VIDEO_MP4V, width = 640, height = 352))
        assertTrue(canDecode(MimeTypes.VIDEO_H264))
        assertTrue(canDecode(MimeTypes.VIDEO_H265))
    }

    @Test
    fun `FFmpeg 没编进去的格式不软解`() {
        assertFalse(canDecode(MimeTypes.VIDEO_AV1))
        assertFalse(canDecode(MimeTypes.VIDEO_VP9))
    }

    @Test
    fun `隔行扫描的不软解，交给服务器转码`() {
        assertFalse(canDecode(MimeTypes.VIDEO_MPEG2, interlaced = true, width = 720, height = 576, frameRate = 25.0))
        assertFalse(canDecode(MimeTypes.VIDEO_VC1, interlaced = true))
    }

    @Test
    fun `超过 1080p30 的不软解`() {
        assertTrue(canDecode(MimeTypes.VIDEO_VC1, frameRate = 30.0))
        assertFalse(canDecode(MimeTypes.VIDEO_VC1, frameRate = 59.94))
        assertFalse(canDecode(MimeTypes.VIDEO_H264, width = 3840, height = 2160, frameRate = 23.976))
        assertFalse(canDecode(MimeTypes.VIDEO_H265, width = 3840, height = 2160, frameRate = 23.976))
        assertFalse(canDecode(MimeTypes.VIDEO_H265, frameRate = 59.94))
    }

    @Test
    fun `服务器的编码名对应到播放器的 MIME 类型`() {
        assertEquals(MimeTypes.VIDEO_VC1, DeviceDecoderSupport.videoMimeType("vc1"))
        assertEquals(MimeTypes.VIDEO_MPEG2, DeviceDecoderSupport.videoMimeType("mpeg2video"))
        assertEquals(MimeTypes.VIDEO_MP4V, DeviceDecoderSupport.videoMimeType("mpeg4"))
        assertEquals(null, DeviceDecoderSupport.videoMimeType("rv40"))
    }

    @Test
    fun `请服务器转成 HEVC 只用于 SDR，片源是 10 位的要解码器支持 10 位`() {
        fun profiles(bitDepth: Int?, range: DynamicRange = DynamicRange.SDR) =
            DeviceDecoderSupport.transcodedHevcProfiles(VideoStream("h264", "High", 1920, 1080, bitDepth, 24f, range))
        assertEquals(emptySet<Int>(), profiles(8))
        assertEquals(emptySet<Int>(), profiles(null))
        assertEquals(DeviceDecoderSupport.HEVC_MAIN_10, profiles(10))
        for (range in DynamicRange.entries - DynamicRange.SDR) assertNull(range.name, profiles(10, range))
    }
}
