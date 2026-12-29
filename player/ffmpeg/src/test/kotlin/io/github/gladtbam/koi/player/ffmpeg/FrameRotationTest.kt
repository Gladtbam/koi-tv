package io.github.gladtbam.koi.player.ffmpeg

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRotationTest {

    /** 显示出来的 ([x], [y])（左上角是 0, 0，右下角是 1, 1）取的是原图的哪里。 */
    private fun source(degrees: Int, x: Int, y: Int): Pair<Int, Int> {
        val m = FrameRotation.matrix(degrees)
        val u = x - 0.5f
        val v = y - 0.5f
        return (m[0] * u + m[2] * v + 0.5f).toInt() to (m[1] * u + m[3] * v + 0.5f).toInt()
    }

    @Test
    fun `顺时针转过来后，左上角原来在哪`() {
        assertEquals(0 to 0, source(0, 0, 0))
        assertEquals(0 to 1, source(90, 0, 0))
        assertEquals(1 to 1, source(180, 0, 0))
        assertEquals(1 to 0, source(270, 0, 0))
        // 不是镜像：原来的左上角转到右上角，右上角转到右下角
        assertEquals(0 to 0, source(90, 1, 0))
        assertEquals(1 to 0, source(90, 1, 1))
        assertEquals(0 to 0, source(45, 0, 0))
    }

    @Test
    fun `转了四分之一圈时宽高对调`() {
        assertEquals(listOf(false, true, false, true), listOf(0, 90, 180, 270).map(FrameRotation::isSideways))
    }
}
