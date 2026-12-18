package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameIntervalEstimatorTest {

    private fun FrameIntervalEstimator.feed(ptsUs: Iterable<Long>) = apply { ptsUs.forEach(::onFrame) }

    @Test
    fun `样本不够时没有估计`() {
        val estimator = FrameIntervalEstimator().feed(listOf(0L, 40_000L, 80_000L, 120_000L))
        assertEquals(C.TIME_UNSET, estimator.intervalUs)
        estimator.onFrame(160_000L)
        assertEquals(40_000L, estimator.intervalUs)
    }

    @Test
    fun `毫秒精度的 23_976 帧时间戳平均出真正的帧间隔`() {
        // MKV 把每帧时间取整到毫秒：0、42、83、125、167…
        val pts = (0 until 40).map { frame -> Math.round(frame * 1001 / 24.0) * 1000 }
        val estimator = FrameIntervalEstimator().feed(pts)
        assertEquals(41_708.0, estimator.intervalUs.toDouble(), 40.0)
    }

    @Test
    fun `丢帧造成的双倍间隔不计入`() {
        val pts = (0 until 20).map { it * 40_000L }.filter { it != 400_000L }
        assertEquals(40_000L, FrameIntervalEstimator().feed(pts).intervalUs)
    }

    @Test
    fun `跳转不影响估计`() {
        val estimator = FrameIntervalEstimator().feed((0 until 10).map { it * 40_000L })
        // 往回跳，再往前跳 200 毫秒
        estimator.feed(listOf(100_000L, 140_000L, 180_000L, 380_000L, 420_000L))
        assertEquals(40_000L, estimator.intervalUs)
    }

    @Test
    fun `帧率变了以后换成新的间隔`() {
        val estimator = FrameIntervalEstimator(window = 8).feed((0 until 9).map { it * 40_000L })
        assertEquals(40_000L, estimator.intervalUs)
        val start = 8 * 40_000L
        estimator.feed((1..8).map { start + it * 16_667L })
        assertEquals(16_667L, estimator.intervalUs)
    }
}
