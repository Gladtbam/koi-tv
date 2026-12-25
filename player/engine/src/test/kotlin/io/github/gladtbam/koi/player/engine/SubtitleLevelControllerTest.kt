package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleLevelControllerTest {

    private val frameNs = 41_708_333L
    private val controller = SubtitleLevelController(usualPixels = 1920 * 1080)
    private var nowNs = 0L

    /**
     * 按 24 帧的节奏放 [seconds] 秒视频。满分辨率下画一帧要 [fullCost] 个帧间隔；
     * 降分辨率后代价按像素数减少，隔帧画时一次渲染覆盖两帧。
     */
    private fun play(seconds: Double, fullCost: Double) {
        var frames = (seconds * 24).toInt()
        while (frames > 0) {
            val span = if (controller.halfRate) 2 else 1
            val cost = fullCost * controller.scale * controller.scale
            nowNs += frameNs * span
            controller.onRendered((frameNs * cost).toLong(), frameNs * span, nowNs)
            frames -= span
        }
    }

    private fun miss(times: Int) {
        repeat(times) {
            nowNs += frameNs
            controller.onMissed(nowNs)
        }
    }

    @Test
    fun `负载低时保持满分辨率`() {
        play(20.0, fullCost = 0.3)
        assertEquals(0, controller.level)
        assertEquals(1f, controller.scale)
        assertFalse(controller.halfRate)
    }

    @Test
    fun `持续跟不上时降到较低分辨率并稳定下来`() {
        play(10.0, fullCost = 1.2)
        assertEquals(1, controller.level)
        assertEquals(2f / 3f, controller.scale)
    }

    @Test
    fun `降档后至少等一秒才再降`() {
        play(1.2, fullCost = 3.0)
        assertEquals(1, controller.level)
        play(0.8, fullCost = 3.0)
        assertEquals(1, controller.level)
        play(0.5, fullCost = 3.0)
        assertEquals(2, controller.level)
        assertTrue(controller.halfRate)
    }

    @Test
    fun `负载降下来并保持五秒后升回去`() {
        play(2.0, fullCost = 1.2)
        assertEquals(1, controller.level)
        play(4.0, fullCost = 0.1)
        assertEquals(1, controller.level)
        play(1.5, fullCost = 0.1)
        assertEquals(0, controller.level)
    }

    @Test
    fun `按升档后的代价估计仍然偏高就不升`() {
        play(2.0, fullCost = 1.2)
        assertEquals(1, controller.level)
        // 满分辨率下占用率 0.6，没有足够余量
        play(20.0, fullCost = 0.6)
        assertEquals(1, controller.level)
    }

    @Test
    fun `刚升档又降档时下次升档要等更久`() {
        play(2.0, fullCost = 1.2)
        play(5.5, fullCost = 0.1)
        assertEquals(0, controller.level)
        play(2.0, fullCost = 1.2)
        assertEquals(1, controller.level)
        // 这次要等 10 秒
        play(8.0, fullCost = 0.1)
        assertEquals(1, controller.level)
        play(3.0, fullCost = 0.1)
        assertEquals(0, controller.level)
    }

    @Test
    fun `占用率不低又连续漏帧时降档`() {
        play(1.5, fullCost = 0.6)
        assertEquals(0, controller.level)
        miss(3)
        assertEquals(1, controller.level)
    }

    @Test
    fun `占用率很低时漏帧不降档`() {
        play(1.5, fullCost = 0.2)
        miss(5)
        assertEquals(0, controller.level)
    }

    @Test
    fun `最多降到隔帧画`() {
        play(10.0, fullCost = 3.0)
        assertEquals(SubtitleLevelController.MAX_LEVEL, controller.level)
        assertTrue(controller.halfRate)
    }

    @Test
    fun `缓冲区不超过平时的大小时，档位不变`() {
        controller.onOutputPixels(1920L * 800)
        play(3.0, fullCost = 1.2)
        assertEquals(2f / 3f, controller.scale)
        // 播放中尺寸变了也留在这一档
        controller.onOutputPixels(1920L * 1080)
        assertEquals(1, controller.level)
        play(5.0, fullCost = 3.0)
        assertTrue(controller.halfRate)
    }

    @Test
    fun `选了更高的分辨率时一步步降到和自动时一样低，再隔帧画`() {
        controller.onOutputPixels(3840L * 2160)
        val scales = mutableListOf(controller.scale)
        while (!controller.halfRate) {
            play(0.2, fullCost = 20.0)
            if (controller.scale != scales.last()) {
                scales += controller.scale
                assertEquals(1, controller.level)
            }
        }
        assertEquals(4, scales.size)
        listOf(2160, 1440, 960, 720).zip(scales) { lines, scale -> assertEquals(lines.toFloat(), 2160 * scale, 1f) }
        assertEquals(2, controller.level)
        // 负载没了，一步步升回去
        play(120.0, fullCost = 0.05)
        assertEquals(1f, controller.scale)
        assertEquals(0, controller.level)
    }

    @Test
    fun `缓冲区变小后没有那么多步可降`() {
        controller.onOutputPixels(3840L * 2160)
        play(8.0, fullCost = 20.0)
        assertTrue(controller.halfRate)
        // 换成 1080p 输出：还是隔帧画，分辨率按新的比例
        controller.onOutputPixels(1920L * 1080)
        assertTrue(controller.halfRate)
        assertEquals(2f / 3f, controller.scale)
    }
}
