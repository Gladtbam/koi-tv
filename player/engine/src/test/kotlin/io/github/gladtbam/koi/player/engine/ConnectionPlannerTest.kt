package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionPlannerTest {
    private var planner = ConnectionPlanner(max = 4)
    private var now = 0L
    private var position = 0L
    private var buffered = 0L

    /** 过 [seconds] 秒，每秒下载 [rate] 秒的画面；[playing] 时照 [speed] 播。 */
    private fun run(seconds: Int, rate: Double, playing: Boolean = true, speed: Float = 1f, loading: Boolean = true) {
        repeat(seconds * 2) {
            now += 500
            buffered += (500 * rate).toLong()
            if (playing) position = minOf(buffered, position + (500 * speed).toLong())
            planner.update(position, buffered, speed, loading, now)
        }
    }

    @Test
    fun `下载够快时一直只用一个`() {
        run(60, rate = 1.5)
        assertEquals(1, planner.wanted)
    }

    @Test
    fun `跟不上时一个一个地加，不超过上限`() {
        run(4, rate = 0.6)
        assertEquals(2, planner.wanted)
        run(3, rate = 0.8)
        assertEquals(3, planner.wanted)
        run(20, rate = 0.8)
        assertEquals(4, planner.wanted)
    }

    @Test
    fun `缓冲还多时不加，够了就回到一个`() {
        buffered = 30_000
        run(10, rate = 0.5)
        assertEquals(1, planner.wanted)
        run(30, rate = 0.5)
        assertTrue(planner.wanted > 1)
        // 加了以后快起来，缓冲到 40 秒前保持不变
        run(20, rate = 2.0)
        assertTrue(planner.wanted > 1)
        run(30, rate = 2.0)
        assertEquals(1, planner.wanted)
    }

    @Test
    fun `码率很高、装满也只有几秒时，用掉一半才加`() {
        buffered = 8_000
        run(1, rate = 1.0, loading = false)
        run(3, rate = 0.8)
        assertEquals(1, planner.wanted)
        run(30, rate = 0.8)
        assertTrue(planner.wanted > 1)
        run(1, rate = 1.0, loading = false)
        assertEquals(1, planner.wanted)
    }

    @Test
    fun `暂停着缓冲时，也看下载得够不够快`() {
        run(4, rate = 1.5, playing = false)
        assertEquals(1, planner.wanted)
        buffered = position
        run(4, rate = 0.5, playing = false)
        assertEquals(2, planner.wanted)
    }

    @Test
    fun `两倍速要下载得更快才算跟得上`() {
        run(8, rate = 1.5, speed = 2f)
        assertTrue(planner.wanted > 1)
    }

    @Test
    fun `服务器拒绝后这次播放不再加`() {
        run(4, rate = 0.5)
        assertTrue(planner.failed(refused = true))
        run(30, rate = 0.5)
        assertEquals(1, planner.wanted)
    }

    @Test
    fun `偶尔出错可以再试，出错两次就不加了`() {
        run(4, rate = 0.5)
        assertFalse(planner.failed(refused = false))
        assertEquals(1, planner.wanted)
        run(5, rate = 0.5)
        assertTrue(planner.wanted > 1)
        assertTrue(planner.failed(refused = false))
        run(30, rate = 0.5)
        assertEquals(1, planner.wanted)
    }

    @Test
    fun `断网时几块一起出错只算一次`() {
        run(8, rate = 0.5)
        repeat(3) { assertFalse(planner.failed(refused = false)) }
        run(5, rate = 0.5)
        assertTrue(planner.wanted > 1)
    }

    @Test
    fun `内存放不下分块时不加`() {
        planner = ConnectionPlanner(max = 4, hasMemory = { false })
        run(30, rate = 0.5)
        assertEquals(1, planner.wanted)
    }
}
