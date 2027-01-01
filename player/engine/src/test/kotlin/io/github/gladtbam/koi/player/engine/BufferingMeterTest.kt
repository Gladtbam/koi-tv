package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferingMeterTest {
    @Test
    fun `播着卡住后要攒得更多`() {
        val start = BufferingMeter.percent(bufferedMillis = 500, speed = 1f, rebuffering = false)
        val again = BufferingMeter.percent(bufferedMillis = 500, speed = 1f, rebuffering = true)
        assertTrue("$start $again", again < start)
    }

    @Test
    fun `进度在 0 到 99 之间，倍速播放时要攒得更多`() {
        assertEquals(0, BufferingMeter.percent(bufferedMillis = -300, speed = 1f, rebuffering = false))
        assertEquals(99, BufferingMeter.percent(bufferedMillis = 60_000, speed = 1f, rebuffering = true))
        val normal = BufferingMeter.percent(bufferedMillis = 400, speed = 1f, rebuffering = false)
        assertEquals(
            normal / 2.0,
            BufferingMeter.percent(bufferedMillis = 400, speed = 2f, rebuffering = false).toDouble(),
            1.0,
        )
    }
}
