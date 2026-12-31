package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildLockTest {

    private val lock = ChildLock()

    private fun down(keyCode: Int, repeat: Int = 0) = lock.onKey(KeyInput(keyCode, down = true, repeatCount = repeat))
    private fun up(keyCode: Int) = lock.onKey(KeyInput(keyCode, down = false))
    private fun press(vararg keyCodes: Int) = keyCodes.all { down(it) and up(it) }

    @Test
    fun `没上锁时按键照常`() {
        assertFalse(down(KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(up(KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(lock.onBack())
        assertEquals(0, lock.hints.value)
    }

    @Test
    fun `上锁后什么键都不起作用，按一次提示一次`() {
        lock.lock()
        assertEquals(1, lock.hints.value)
        assertTrue(
            press(
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_STOP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_MENU,
            ),
        )
        assertTrue(lock.onBack())
        assertTrue(lock.active.value)
        assertEquals(7, lock.hints.value)
        // 按住不会一直提示
        down(KeyEvent.KEYCODE_DPAD_LEFT)
        down(KeyEvent.KEYCODE_DPAD_LEFT, repeat = 1)
        down(KeyEvent.KEYCODE_DPAD_LEFT, repeat = 2)
        assertEquals(8, lock.hints.value)
    }

    @Test
    fun `播放中解锁时提示一声，出错和播放结束时直接解开，不提示`() = runTest {
        val stage = stage()
        var told = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { lock.follow(stage.ui) { told++ } }
        lock.lock()
        press(UP, UP, DOWN, DOWN, KeyEvent.KEYCODE_ENTER)
        assertEquals(1, told)

        lock.lock()
        stage.update { it.copy(error = PlayerError.NoMedia) }
        assertFalse(lock.active.value)
        assertEquals(1, told)

        stage.update { it.copy(error = null) }
        lock.lock()
        stage.ui.value = PlayerUiState.Finished
        assertFalse(lock.active.value)
    }

    @Test
    fun `依次按上上下下确认解锁，解锁的那一下不当作按了确认键`() {
        lock.lock()
        assertTrue(press(UP, UP, DOWN, DOWN))
        assertTrue(lock.active.value)
        assertTrue(down(KeyEvent.KEYCODE_ENTER))
        assertFalse(lock.active.value)
        assertTrue(down(KeyEvent.KEYCODE_ENTER, repeat = 1))
        assertTrue(up(KeyEvent.KEYCODE_ENTER))
        assertFalse(down(KeyEvent.KEYCODE_ENTER))
        assertFalse(up(KeyEvent.KEYCODE_ENTER))
    }

    @Test
    fun `前面按过别的键也能解锁，中间多按了要重来`() {
        lock.lock()
        press(DOWN, UP, UP, UP, DOWN, DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(lock.active.value)

        lock.lock()
        press(UP, UP, DOWN, KeyEvent.KEYCODE_DPAD_LEFT, DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(lock.active.value)
        press(UP, UP, DOWN, DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(lock.active.value)
    }

    @Test
    fun `再次上锁时要从头按`() {
        lock.lock()
        press(UP, UP, DOWN, DOWN)
        lock.unlock()
        lock.lock()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(lock.active.value)
    }

    @Test
    fun `用按键上锁时，那个键松开还交给播放页，按住的重复不交`() {
        assertFalse(down(KeyEvent.KEYCODE_PROG_RED))
        lock.lock()
        assertTrue(down(KeyEvent.KEYCODE_PROG_RED, repeat = 1))
        assertFalse(up(KeyEvent.KEYCODE_PROG_RED))
        assertTrue(press(KeyEvent.KEYCODE_PROG_RED))
    }

    @Test
    fun `锁着时触摸也不起作用，按下时提示一次`() {
        assertFalse(lock.onTouch(down = true))
        lock.lock()
        assertTrue(lock.onTouch(down = true))
        assertTrue(lock.onTouch(down = false))
        assertEquals(2, lock.hints.value)
    }

    @Test
    fun `关电视的键不拦`() {
        lock.lock()
        assertFalse(down(KeyEvent.KEYCODE_TV_POWER))
        assertFalse(up(KeyEvent.KEYCODE_TV_POWER))
        assertEquals(1, lock.hints.value)
    }

    private companion object {
        const val UP = KeyEvent.KEYCODE_DPAD_UP
        const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
    }
}
