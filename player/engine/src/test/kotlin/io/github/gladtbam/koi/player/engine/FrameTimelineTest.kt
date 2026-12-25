package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameTimelineTest {

    private val timeline = FrameTimeline(capacity = 8)

    private fun read(vararg times: Long) = times.forEach { timeline.add(it * 1000) }

    private fun previous(timeMs: Long) = timeline.previous(timeMs * 1000)?.let { it / 1000 }

    @Test
    fun `按显示顺序找上一帧，读到的先后没关系`() {
        read(0, 160, 80, 40, 120, 320, 240)
        timeline.onShown(160_000)
        assertEquals(120L, previous(160))
        assertEquals(40L, previous(80))
        assertNull(previous(0))
    }

    @Test
    fun `还没显示的帧前面可能缺着，不算知道`() {
        read(0, 40, 320)
        timeline.onShown(40_000)
        assertNull(previous(320))
    }

    @Test
    fun `时间差一点点也认得出是同一帧`() {
        read(0, 40, 80)
        timeline.onShown(80_300)
        assertEquals(40L, timeline.previous(80_300)?.let { it / 1000 })
        assertEquals(40L, timeline.previous(79_700)?.let { it / 1000 })
    }

    @Test
    fun `跳到别处后重新记，跳回这一段里面的接着用`() {
        read(1000, 1040, 1080, 1120)
        timeline.onShown(1_120_000)

        timeline.restart()
        read(1040, 1080, 1120, 1160)
        timeline.onShown(1_080_000)
        assertEquals(1000L, previous(1040))

        timeline.restart()
        read(5000, 5040)
        timeline.onShown(5_040_000)
        assertEquals(5000L, previous(5040))
        assertNull(previous(5000))
    }

    @Test
    fun `跳到前面时，和后面这一段之间可能有不知道的帧`() {
        read(1000, 1040)
        timeline.onShown(1_040_000)
        timeline.restart()
        read(0, 40)
        timeline.onShown(40_000)
        assertNull(previous(1000))
        assertEquals(0L, previous(40))
    }

    @Test
    fun `只留最近的`() {
        read(*LongArray(20) { it * 40L })
        timeline.onShown(760_000)
        assertEquals(720L, previous(760))
        assertNull(previous(12 * 40))
        assertEquals(12 * 40L, previous(13 * 40))
    }

    @Test
    fun `平均的帧间隔`() {
        assertNull(timeline.intervalUs())
        read(0, 42, 84, 125, 167)
        assertEquals(41_750L, timeline.intervalUs())
    }
}
