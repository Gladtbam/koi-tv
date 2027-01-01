package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedControlTest {
    private val scope = TestScope()
    private val stage = stage()
    private var following = false
    private var locked = 0
    private val played = mutableListOf<Float>()
    private val speed = SpeedControl(stage, scope, { following }, { locked++ }, { played += it })

    /** 按键停下来了。 */
    private fun settle() {
        scope.advanceTimeBy(SpeedControl.SETTLE_MS)
        scope.runCurrent()
    }

    @Test
    fun `选的速度这次观看内一直用，按住键加速不算选的`() {
        speed.set(1.5f)
        assertEquals(1.5f, speed.chosen)
        assertEquals(1.5f, stage.ready?.playbackSpeed)
        settle()
        speed.holdFast(true)
        assertTrue(stage.ready!!.fastWhileHeld)
        assertEquals(1.5f, speed.chosen)
        speed.holdFast(false)
        assertFalse(stage.ready!!.fastWhileHeld)
        assertEquals("按住时 2 倍，松开回到选的", listOf(1.5f, 2f, 1.5f), played)
        speed.reset()
        assertEquals(1f, speed.chosen)
    }

    @Test
    fun `从正常速度开始按住不放，停下来才换一次`() {
        speed.set(1.1f)
        // 按住后过一会儿系统才开始连发
        scope.advanceTimeBy(KEY_REPEAT_TIMEOUT)
        for (step in listOf(1.2f, 1.3f, 1.4f)) {
            speed.set(step)
            assertEquals(step, stage.ready?.playbackSpeed)
            scope.advanceTimeBy(50)
        }
        assertEquals(emptyList<Float>(), played)
        settle()
        assertEquals(listOf(1.4f), played)
    }

    @Test
    fun `中途经过正常速度时不换成它，停在上面才换`() {
        speed.set(1.1f)
        settle()
        speed.set(1f)
        scope.advanceTimeBy(KEY_REPEAT_TIMEOUT)
        speed.set(0.9f)
        speed.set(0.8f)
        assertEquals("不跨过正常速度的马上换", listOf(1.1f, 0.9f, 0.8f), played)
        speed.set(1f)
        settle()
        assertEquals(1f, played.last())
    }

    @Test
    fun `连着按时播放器晚报了之前的速度，也不漏掉一档`() {
        speed.set(1.1f)
        settle()
        for (late in listOf(1.1f, 1.2f, 1.3f)) {
            speed.step(1)
            speed.onReported(late)
        }
        assertEquals(1.4f, speed.chosen)
        speed.onReported(1.4f)
        assertEquals(1.4f, stage.ready?.playbackSpeed)
        repeat(40) { speed.step(1) }
        assertEquals("最快 3 倍", 3f, speed.chosen)
    }

    @Test
    fun `等按键停下来时，播放器报告的是之前的速度，不显示它`() {
        speed.set(1.3f)
        speed.onReported(1f)
        assertEquals(1.3f, stage.ready?.playbackSpeed)
        settle()
        speed.onReported(1f)
        assertEquals("只能直通的音轨变不了，写实际的", 1f, stage.ready?.playbackSpeed)
    }

    @Test
    fun `还没停下来就按住键加速或者进了组，不会再改回去`() {
        speed.set(1.5f)
        speed.holdFast(true)
        settle()
        assertEquals(listOf(2f), played)
        speed.holdFast(false)
        speed.set(1f)
        speed.reset()
        settle()
        assertEquals(listOf(2f, 1.5f), played)
    }

    @Test
    fun `跟着一起看的组时改不了，按住键也不行，都提示`() {
        following = true
        speed.set(1.5f)
        speed.holdFast(true)
        assertEquals(1f, speed.chosen)
        assertFalse(stage.ready!!.fastWhileHeld)
        assertEquals(2, locked)
        speed.holdFast(false)
        assertEquals("松开时不提示", 2, locked)
    }

    @Test
    fun `速度真的变了才算在加速，只能直通的音轨变不了`() {
        speed.holdFast(true)
        assertFalse(stage.ready!!.playingFast)
        assertTrue(stage.ready!!.copy(playbackSpeed = SpeedControl.HELD_SPEED).playingFast)
    }

    @Test
    fun `按着时进了组，松开还能停下`() {
        speed.holdFast(true)
        following = true
        speed.holdFast(false)
        assertFalse(stage.ready!!.fastWhileHeld)
        assertEquals(0, locked)
    }

    @Test
    fun `按着不松开只改一次，本来就更快时不变慢，也不提示在加速`() {
        speed.set(3f)
        settle()
        repeat(3) { speed.holdFast(true) }
        assertFalse(stage.ready!!.playingFast)
        speed.holdFast(false)
        assertEquals(listOf(3f, 3f, 3f), played)
    }

    private companion object {
        /** Android 按住键后开始连发前等多久。 */
        const val KEY_REPEAT_TIMEOUT = 500L
    }
}
