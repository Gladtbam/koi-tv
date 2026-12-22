package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceCapabilitiesTest {

    @Test
    fun `取解得了的最高分辨率和帧率，记下用什么解码`() {
        // 硬件到 4K 30 帧，往下都行
        val hardware = VideoFormat.HEVC_10.capability { video ->
            DecoderKind.HARDWARE.takeIf { video.width!! <= 3840 && video.width!! * video.frameRate!! <= 3840 * 30 }
        }
        assertEquals(VideoCapability(VideoFormat.HEVC_10, VideoLimit.UHD_30, DecoderKind.HARDWARE), hardware)

        // 高分辨率只能软解时，写的是软解能到的
        val software = VideoFormat.VC1.capability { video ->
            DecoderKind.FFMPEG.takeIf { video.height!! <= 1080 && video.frameRate!! <= 30 }
        }
        assertEquals(VideoCapability(VideoFormat.VC1, VideoLimit.FULL_HD_30, DecoderKind.FFMPEG), software)
    }

    @Test
    fun `都解不了的要服务器转码`() {
        val none = VideoFormat.AV1.capability { null }
        assertNull(none.limit)
        assertNull(none.decoder)
    }

    @Test
    fun `按格式给出位深和动态范围`() {
        assertEquals(10, VideoFormat.H264_10.stream(VideoLimit.FULL_HD_30).bitDepth)
        assertEquals(8, VideoFormat.H264.stream(VideoLimit.FULL_HD_30).bitDepth)
        assertEquals(DynamicRange.DOLBY_VISION, VideoFormat.DOLBY_VISION.stream(VideoLimit.UHD_60).dynamicRange)
        assertEquals(DynamicRange.SDR, VideoFormat.HEVC_10.stream(VideoLimit.UHD_60).dynamicRange)
    }
}
