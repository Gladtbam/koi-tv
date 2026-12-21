package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.feature.player.KeyPressTracker.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyPressTrackerTest {

    private val ok = 23
    private val up = 19

    @Test
    fun `有长按的键按一下在松开时执行`() {
        val tracker = KeyPressTracker()
        assertEquals(Outcome.CONSUME, tracker.onDown(ok, repeatCount = 0, hasLongPress = true))
        assertTrue(tracker.isPending(ok))
        assertEquals(Outcome.PRESS, tracker.onUp(ok))
        assertFalse(tracker.isPending(ok))
    }

    @Test
    fun `按住到第一次重复算长按，只执行一次，松开不再执行按一下`() {
        val tracker = KeyPressTracker()
        tracker.onDown(up, repeatCount = 0, hasLongPress = true)
        assertEquals(Outcome.LONG_PRESS, tracker.onDown(up, repeatCount = 1, hasLongPress = true))
        assertEquals(Outcome.CONSUME, tracker.onDown(up, repeatCount = 2, hasLongPress = true))
        assertEquals(Outcome.CONSUME, tracker.onUp(up))
        // 下一次按一下照常
        tracker.onDown(up, repeatCount = 0, hasLongPress = true)
        assertEquals(Outcome.PRESS, tracker.onUp(up))
    }

    @Test
    fun `没有长按的键按下就执行，按住的重复也交给按一下`() {
        val tracker = KeyPressTracker()
        assertEquals(Outcome.PRESS_NOW, tracker.onDown(ok, repeatCount = 0, hasLongPress = false))
        assertEquals(Outcome.PRESS_NOW, tracker.onDown(ok, repeatCount = 5, hasLongPress = false))
        assertEquals(Outcome.IGNORE, tracker.onUp(ok))
    }

    @Test
    fun `没记下按下的重复不当作长按`() {
        val tracker = KeyPressTracker()
        // 按下时控制栏开着，没交给这里；收起后才收到重复
        assertEquals(Outcome.CONSUME, tracker.onDown(ok, repeatCount = 3, hasLongPress = true))
        assertEquals(Outcome.IGNORE, tracker.onUp(ok))
    }

    @Test
    fun `取消后松开不执行`() {
        val tracker = KeyPressTracker()
        tracker.onDown(ok, repeatCount = 0, hasLongPress = true)
        tracker.cancel()
        assertEquals(Outcome.IGNORE, tracker.onUp(ok))
    }
}
