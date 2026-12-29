package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackBarMeterTest {
    private val width = 160
    private val height = 270
    private val meter = BlackBarMeter()
    private var time = 0L

    /** 一张图：[content] 以外是黑的，里面的亮度由 [luma] 定。 */
    private fun frame(
        top: Int = 0,
        bottom: Int = 0,
        left: Int = 0,
        right: Int = 0,
        noise: Boolean = false,
        luma: (row: Int, column: Int) -> Int = { _, _ -> 120 },
    ) = IntArray(width * height) { index ->
        val row = index / width
        val column = index % width
        val inside = row in top until height - bottom && column in left until width - right
        val value = if (inside) {
            luma(row, column)
        } else if (noise && index % 7 == 0) {
            12
        } else {
            0
        }
        (0xff shl 24) or (value shl 16) or (value shl 8) or value
    }

    private fun look(frame: IntArray, times: Int = 1): BlackBarState {
        var state: BlackBarState = BlackBarState.Measuring
        repeat(times) { state = meter.add(width, height, frame, time++) }
        return state
    }

    private fun assertBars(side: Float, vertical: Float, state: BlackBarState) {
        assertTrue("$state", state is BlackBarState.Measured)
        assertEquals(side, state.bars.side, 0.008f)
        assertEquals(vertical, state.bars.vertical, 0.005f)
    }

    @Test
    fun `宽银幕的上下黑边，看三张就量出来`() {
        val frame = frame(top = 34, bottom = 34, noise = true)
        assertEquals(BlackBarState.Measuring, look(frame, times = 2))
        assertBars(0f, 34f / 270, look(frame))
    }

    @Test
    fun `4 比 3 的左右黑边，和四边都有的`() {
        assertBars(20f / 160, 0f, look(frame(left = 20, right = 20), times = 3))
        val both = BlackBarMeter()
        var state: BlackBarState = BlackBarState.Measuring
        repeat(3) { state = both.add(width, height, frame(30, 30, 20, 20), it.toLong()) }
        assertBars(20f / 160, 30f / 270, state)
    }

    @Test
    fun `画面占满时看一张就知道没有黑边`() {
        assertBars(0f, 0f, look(frame()))
    }

    @Test
    fun `同一帧看几次只算一次`() {
        val frame = frame(top = 34, bottom = 34)
        repeat(5) { assertEquals(BlackBarState.Measuring, meter.add(width, height, frame, 7)) }
    }

    @Test
    fun `全黑的和夜景不算数`() {
        look(frame { _, _ -> 0 }, times = 10)
        // 天空往上越来越暗，边缘看不出分界
        val night = frame(top = 34, bottom = 34) { row, _ -> if (row < 135) (row - 34) / 2 else 80 }
        assertEquals(BlackBarState.Measuring, look(night, times = 10))
        assertBars(0f, 34f / 270, look(frame(top = 34, bottom = 34), times = 3))
    }

    @Test
    fun `夜景的边缘比黑边更宽时，亮的画面出来后照亮的算`() {
        look(frame(top = 80, bottom = 80), times = 2)
        assertBars(0f, 34f / 270, look(frame(top = 34, bottom = 34), times = 3))
    }

    @Test
    fun `后来黑边里有了内容就让出来，不再裁回去`() {
        look(frame(top = 34, bottom = 34), times = 3)
        assertBars(0f, 0f, look(frame()))
        assertBars(0f, 0f, look(frame(top = 34, bottom = 34), times = 10))
    }

    @Test
    fun `黑边里有内嵌字幕时不裁到字幕`() {
        look(frame(top = 34, bottom = 34), times = 3)
        val subtitled =
            frame(top = 34, bottom = 10) { row, column -> if (row < height - 34 || column in 60..100) 200 else 0 }
        assertBars(0f, 10f / 270, look(subtitled))
    }

    @Test
    fun `上下不一样宽时按窄的`() {
        assertBars(0f, 20f / 270, look(frame(top = 60, bottom = 20), times = 3))
    }

    @Test
    fun `很窄的黑边不管`() {
        assertBars(0f, 0f, look(frame(top = 2, bottom = 2)))
    }
}
