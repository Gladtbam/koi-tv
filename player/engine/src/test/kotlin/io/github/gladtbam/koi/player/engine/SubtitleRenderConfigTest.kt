package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleRenderConfigTest {

    private fun size(width: Int, height: Int, scale: Float, resolution: SubtitleResolution) =
        SubtitleSize.of(width, height, scale, requireNotNull(resolution.maxPixels))

    @Test
    fun `自动时低档按 720p，其他按 1080p，都不看屏幕输出`() {
        for ((tier, resolution) in listOf(
            DeviceTier.LOW to SubtitleResolution.P720,
            DeviceTier.MID to SubtitleResolution.P1080,
            DeviceTier.HIGH to SubtitleResolution.P1080,
        )) {
            val config = SubtitleRenderConfig.of(tier, SubtitleResolution.AUTO)
            assertEquals(resolution.maxPixels, config.maxPixels)
            assertEquals(resolution.maxPixels, config.usualPixels)
            assertFalse(config.fitsDisplay)
            assertEquals(SubtitlePrerenderConfig.forTier(tier), config.prerender)
        }
    }

    @Test
    fun `低档设备没有 4K，存着 4K 时按自动`() {
        assertFalse(SubtitleResolution.P2160 in DeviceTier.LOW.subtitleResolutions)
        assertTrue(SubtitleResolution.P2160 in DeviceTier.MID.subtitleResolutions)
        assertEquals(
            SubtitleRenderConfig.of(DeviceTier.LOW, SubtitleResolution.AUTO),
            SubtitleRenderConfig.of(DeviceTier.LOW, SubtitleResolution.P2160),
        )
    }

    @Test
    fun `分辨率比平时高时，提前画的帧能多占一些内存`() {
        val mib = 1024L * 1024
        assertEquals(
            12 * mib,
            SubtitleRenderConfig.of(DeviceTier.LOW, SubtitleResolution.P1080).prerender.maxQueueBytes,
        )
        assertEquals(
            48 * mib,
            SubtitleRenderConfig.of(DeviceTier.HIGH, SubtitleResolution.P2160).prerender.maxQueueBytes,
        )
        assertEquals(
            24 * mib,
            SubtitleRenderConfig.of(DeviceTier.HIGH, SubtitleResolution.P720).prerender.maxQueueBytes,
        )
    }

    @Test
    fun `字幕层比限制大时等比例缩小，不大时原样`() {
        assertEquals(SubtitleSize(1280, 720), size(1920, 1080, 1f, SubtitleResolution.P720))
        assertEquals(SubtitleSize(1920, 1080), size(1920, 1080, 1f, SubtitleResolution.P1080))
        // 宽银幕的片子
        assertEquals(SubtitleSize(1920, 803), size(1920, 803, 1f, SubtitleResolution.P1080))
        assertTrue(size(3840, 1606, 1f, SubtitleResolution.P1080).pixels <= 1920 * 1080)
    }

    @Test
    fun `输出 4K、界面 1080p 时，选 4K 按输出的像素渲染`() {
        assertEquals(SubtitleSize(3840, 2160), size(1920, 1080, 2f, SubtitleResolution.P2160))
        assertEquals(SubtitleSize(3840, 1606), size(1920, 803, 2f, SubtitleResolution.P2160))
        // 输出就是 1080p 时没有更多像素可用
        assertEquals(SubtitleSize(1920, 1080), size(1920, 1080, 1f, SubtitleResolution.P2160))
        // 选了 1080p 就不超过它
        assertEquals(SubtitleSize(1920, 1080), size(1920, 1080, 2f, SubtitleResolution.P1080))
        // 界面只有 720p、输出 1080p 的盒子
        assertEquals(SubtitleSize(1920, 1080), size(1280, 720, 1.5f, SubtitleResolution.P1080))
    }
}
