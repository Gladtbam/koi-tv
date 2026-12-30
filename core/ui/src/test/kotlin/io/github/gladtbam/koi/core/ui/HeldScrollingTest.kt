package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalFoundationApi::class)
class HeldScrollingTest {

    private var time = 1_000L
    private var animated = true
    private val held = HeldScrolling({ animated }) { time }

    /** 还差多远由测试说了算。 */
    private val spec = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset
    }

    /** 高 360、一屏 1000 的列表报告还差 [distance]，返回给 Compose 的距离。 */
    private fun report(distance: Float, container: Float = 1_000f): Float =
        held.paced(spec, density = 2f).calculateScrollDistance(distance, 360f, container)

    private fun press() = held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = true, repeatCount = 0)

    /** 过 [after] 毫秒收到一次重复，返回焦点动没动。 */
    private fun repeat(after: Long, count: Int = 1): Boolean {
        time += after
        return !held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = true, repeatCount = count)
    }

    @Test
    fun `只按一下时每次都收，滚动的距离不变`() {
        repeat(3) {
            assertFalse(press())
            time += 20
        }
        assertEquals(900f, report(900f))
        assertFalse(held.isHeld)
    }

    @Test
    fun `按住时等画面快跟上了才走下一步`() {
        press()
        assertTrue(repeat(500))
        assertTrue(held.isHeld)
        time += 16
        report(800f)
        assertFalse(repeat(34))
        time += 40
        report(200f)
        assertTrue(repeat(10))
    }

    @Test
    fun `按住时滚动的距离有上限，松开后剩下的一段也是，再按才恢复`() {
        press()
        repeat(500)
        val limited = report(800f)
        assertTrue(limited in 100f..300f)
        assertEquals(-limited, report(-800f))
        assertEquals(50f, report(50f))

        held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = false, repeatCount = 0)
        assertFalse(held.isHeld)
        assertEquals(limited, report(800f))

        press()
        assertEquals(800f, report(800f))
    }

    @Test
    fun `松开后按了确认键，或者过了一会儿，就不再限制`() {
        fun hold() {
            press()
            repeat(500)
            held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = false, repeatCount = 0)
            assertTrue(report(800f) < 800f)
        }
        hold()
        held.onKey(KeyEvent.KEYCODE_DPAD_CENTER, down = true, repeatCount = 0)
        assertEquals(800f, report(800f))
        hold()
        time += 2_001
        assertEquals(800f, report(800f))
    }

    @Test
    fun `系统关掉了动画时一次滚到位`() {
        animated = false
        press()
        assertTrue(repeat(500))
        assertEquals(800f, report(800f))
    }

    @Test
    fun `不用滚动时也不走得太快`() {
        press()
        assertTrue(repeat(500))
        assertFalse(repeat(50))
        assertTrue(repeat(50))
    }

    @Test
    fun `滚到头以后没有报告了，不一直等`() {
        press()
        repeat(500)
        time += 16
        report(800f)
        assertFalse(repeat(34))
        assertTrue(repeat(50))
    }

    @Test
    fun `滚动一直跟不上时也会走`() {
        press()
        repeat(500)
        val moved = (1..20).map {
            time += 34
            report(800f)
            repeat(16)
        }
        assertEquals(2, moved.count { it })
    }

    @Test
    fun `一行里的卡片到位了，整页还差得远，也要等`() {
        press()
        repeat(500)
        time += 30
        report(800f)
        report(0f, container = 1_800f)
        assertFalse(repeat(20))
    }

    /** 一行 466、一屏 890 的海报墙，焦点平时停在 267。 */
    private fun wall(offset: Float): Float {
        val usual = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - 267f
        }
        return held.paced(usual, density = 2f) { 466 }.calculateScrollDistance(offset, 360f, 890f)
    }

    @Test
    fun `按住往下时焦点停得靠上，轮到下一步时下一行已经露出来`() {
        press()
        assertEquals(0f, wall(267f))
        repeat(500)
        assertTrue(wall(267f) > 100f)
        // 下一行的开头还没露出来时不走
        time += 40
        wall(400f)
        assertFalse(repeat(10))
        time += 24
        wall(890f - 466f - 45f)
        assertTrue(repeat(26))
    }

    @Test
    fun `按住往上时焦点停得靠下，上一行已经露出来`() {
        held.onKey(KeyEvent.KEYCODE_DPAD_UP, down = true, repeatCount = 0)
        time += 500
        held.onKey(KeyEvent.KEYCODE_DPAD_UP, down = true, repeatCount = 1)
        assertTrue(wall(267f) < -100f)
    }

    @Test
    fun `松开时已经滚过了平时的位置，停在那里不往回滚`() {
        press()
        repeat(500)
        held.onKey(KeyEvent.KEYCODE_DPAD_DOWN, down = false, repeatCount = 0)
        assertEquals(0f, wall(150f))
        assertEquals(33f, wall(300f))
    }

    @Test
    fun `确认键不管`() {
        assertFalse(held.onKey(KeyEvent.KEYCODE_DPAD_CENTER, down = true, repeatCount = 5))
        assertFalse(held.isHeld)
    }
}
