package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LongBackTest {
    private val back = LongBack()
    private var times = 0

    private fun down(repeat: Int = 0) = back.onKey(KeyEvent.KEYCODE_BACK, down = true, repeatCount = repeat)
    private fun up() = back.onKey(KeyEvent.KEYCODE_BACK, down = false, repeatCount = 0)

    @Test
    fun `按一下照常返回`() {
        back.action = { times++ }
        assertFalse(down())
        assertFalse(up())
        assertEquals(0, times)
    }

    @Test
    fun `按住只算一次，松开时不再返回一页，下一次按又照常`() {
        back.action = { times++ }
        assertFalse(down())
        assertTrue(down(1))
        // 回到首页后没有更外层的页面了
        back.action = null
        assertTrue(down(2))
        assertTrue(up())
        assertEquals(1, times)
        assertFalse(down())
        assertFalse(up())
    }

    @Test
    fun `已经在首页时按住和按一下一样`() {
        assertFalse(down())
        assertFalse(down(1))
        assertFalse(up())
    }

    @Test
    fun `页面里开着面板时按住不回首页，松开时关掉面板`() {
        back.action = { times++ }
        back.suspended++
        assertFalse(down())
        assertFalse(down(1))
        assertFalse(up())
        back.suspended--
        down()
        down(1)
        assertEquals(1, times)
    }

    @Test
    fun `按下时不是这里收到的，后面重复的按键不算`() {
        back.action = { times++ }
        assertFalse(down(3))
        assertFalse(up())
        assertEquals(0, times)
    }

    @Test
    fun `别的键不管`() {
        back.action = { times++ }
        assertFalse(back.onKey(KeyEvent.KEYCODE_DPAD_CENTER, down = true, repeatCount = 1))
        assertEquals(0, times)
    }
}
