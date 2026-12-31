package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferingMeterTest {
    private var time = 10_000L
    private val speed = DownloadSpeed { time }

    @Test
    fun `按最近几秒算下载速度`() {
        // 每 100 毫秒 100 KB，也就是每秒 1 MB
        repeat(60) {
            speed.add(100_000)
            time += 100
        }
        assertEquals(1_000_000.0, speed.bytesPerSecond().toDouble(), 100_000.0)
    }

    @Test
    fun `断了以后速度很快降到 0`() {
        speed.add(5_000_000)
        time += DownloadSpeed.WINDOW_MS + 250
        assertEquals(0L, speed.bytesPerSecond())
    }

    @Test
    fun `刚开始缓冲时不拿之前的算，也不会算出很大的数`() {
        speed.add(50_000_000)
        time += 500
        speed.restart()
        speed.add(100_000)
        time += 50
        assertEquals(0L, speed.bytesPerSecond())
        time += 450
        assertEquals(200_000L, speed.bytesPerSecond())
    }

    @Test
    fun `平均速度从这次开始缓冲算起`() {
        speed.add(50_000_000)
        time += 5_000
        speed.restart()
        speed.add(100_000)
        assertEquals(400_000L, speed.average())
        time += 20_000
        assertEquals(5_000L, speed.average())
    }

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
