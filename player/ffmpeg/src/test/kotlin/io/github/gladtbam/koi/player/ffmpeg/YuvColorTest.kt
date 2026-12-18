package io.github.gladtbam.koi.player.ffmpeg

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class YuvColorTest {

    private fun toRgb(conversion: YuvToRgb, y: Int, u: Int, v: Int): FloatArray {
        val yuv = floatArrayOf(y / 255f, u / 255f, v / 255f)
        val shifted = FloatArray(3) { yuv[it] - conversion.offset[it] }
        val m = conversion.matrix
        return FloatArray(3) { row -> m[row] * shifted[0] + m[3 + row] * shifted[1] + m[6 + row] * shifted[2] }
    }

    @Test
    fun `BT709 有限范围的系数和标准一致`() {
        val m = YuvToRgb(YuvStandard.BT709, fullRange = false).matrix
        assertEquals(1.164384f, m[0], 1e-5f)
        assertEquals(1.792741f, m[6], 1e-5f) // R 来自 V
        assertEquals(-0.213249f, m[4], 1e-5f) // G 来自 U
        assertEquals(-0.532909f, m[7], 1e-5f) // G 来自 V
        assertEquals(2.112402f, m[5], 1e-5f) // B 来自 U
    }

    @Test
    fun `有限范围的黑白点对到 0 和 1`() {
        val conversion = YuvToRgb(YuvStandard.BT709, fullRange = false)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), toRgb(conversion, 16, 128, 128), 1e-5f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), toRgb(conversion, 235, 128, 128), 1e-5f)
    }

    @Test
    fun `全范围的白点是 255`() {
        val conversion = YuvToRgb(YuvStandard.BT601, fullRange = true)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), toRgb(conversion, 255, 128, 128), 1e-5f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), toRgb(conversion, 0, 128, 128), 1e-5f)
    }

    @Test
    fun `码流标了色彩标准就按它来`() {
        assertEquals(YuvStandard.BT709, YuvColor.standardOf(1, 720, 480))
        assertEquals(YuvStandard.BT601, YuvColor.standardOf(6, 1920, 1080))
        assertEquals(YuvStandard.BT2020, YuvColor.standardOf(9, 1920, 1080))
    }

    @Test
    fun `没标色彩标准时高清用 BT709，标清用 BT601`() {
        val unspecified = 2
        assertEquals(YuvStandard.BT709, YuvColor.standardOf(unspecified, 1920, 1080))
        assertEquals(YuvStandard.BT709, YuvColor.standardOf(unspecified, 1280, 716))
        assertEquals(YuvStandard.BT601, YuvColor.standardOf(unspecified, 704, 576))
        assertEquals(YuvStandard.BT601, YuvColor.standardOf(unspecified, 720, 480))
    }

    @Test
    fun `全范围标记选中全范围的转换`() {
        assertEquals(true, YuvColor.conversionOf(1, 2, 1920, 1080).fullRange)
        assertEquals(false, YuvColor.conversionOf(1, 1, 1920, 1080).fullRange)
        assertEquals(false, YuvColor.conversionOf(1, 0, 1920, 1080).fullRange)
    }

    @Test
    fun `显示宽度优先用容器标的像素宽高比`() {
        // 704x576 按 16:11 拉宽
        assertEquals(1024, YuvColor.displayWidth(704, 16f / 11f, 1, 1))
        // 容器没标（1.0）时用码流的
        assertEquals(1024, YuvColor.displayWidth(704, 1f, 16, 11))
        // 都没标就是原宽
        assertEquals(1920, YuvColor.displayWidth(1920, 1f, 0, 1))
        assertEquals(1440, YuvColor.displayWidth(1440, 1f, 1, 1))
    }
}
