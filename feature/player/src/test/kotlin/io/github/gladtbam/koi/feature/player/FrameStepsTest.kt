package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FrameStepsTest {

    private val host = object : FrameSteps.Host {
        override var hasPlayer = true
        override var inGroup = false

        /** 走完的每一步。 */
        val done = mutableListOf<Boolean>()

        /** 走一步以外的事。 */
        val log = mutableListOf<String>()

        override fun onRefused() {
            log += "一起看时不能"
        }

        override fun pause() {
            log += "暂停"
        }

        override suspend fun step(forward: Boolean) {
            delay(200)
            done += forward
        }

        override fun sync() {
            log += "跟上"
        }

        override fun onClosed() {
            log += "结束"
        }
    }

    private fun TestScope.steps() = FrameSteps(this, host)

    @Test
    fun `按住时一次只走一步，不攒下来`() = runTest {
        val steps = steps()
        val done = host.done
        steps.step(forward = true, held = false)
        assertTrue(done.isEmpty())

        assertTrue(steps.open())
        // 系统每 50 毫秒重复一次
        repeat(10) { count ->
            steps.step(forward = true, held = count > 0)
            advanceTimeBy(50)
        }
        advanceTimeBy(1_000)
        assertEquals(listOf(true, true), done.take(2))
        assertTrue(done.size <= 3)
        steps.step(forward = false, held = false)
        advanceTimeBy(201)
        assertEquals(false, done.last())
    }

    @Test
    fun `一下一下按得快时不丢，最多记三下，结束时不再走`() = runTest {
        val steps = steps()
        val done = host.done
        steps.open()
        steps.step(forward = false, held = false)
        steps.step(forward = false, held = false)
        steps.step(forward = true, held = false)
        advanceTimeBy(1_000)
        assertEquals(listOf(false, false, true), done)

        done.clear()
        repeat(10) { steps.step(forward = true, held = false) }
        advanceTimeBy(2_000)
        assertEquals(4, done.size)

        done.clear()
        repeat(3) { steps.step(forward = true, held = false) }
        advanceTimeBy(201)
        steps.close()
        advanceTimeBy(1_000)
        assertEquals(1, done.size)
    }

    @Test
    fun `打开时暂停，结束时停下这一步，播放器跟到画面上的那一帧`() = runTest {
        val steps = steps()
        steps.close()
        assertEquals(emptyList<String>(), host.log)
        steps.open()
        assertTrue(steps.active)
        steps.step(forward = true, held = false)
        runCurrent()
        steps.close()
        advanceTimeBy(1_000)
        assertEquals(emptyList<Boolean>(), host.done)
        assertFalse(steps.active)
        steps.close()
        assertEquals(listOf("暂停", "跟上", "结束"), host.log)
    }

    @Test
    fun `没有播放器、一起看时不能逐帧看`() = runTest {
        val steps = steps()
        host.hasPlayer = false
        assertFalse(steps.open())
        assertEquals(emptyList<String>(), host.log)

        host.hasPlayer = true
        host.inGroup = true
        assertFalse(steps.open())
        assertEquals(listOf("一起看时不能"), host.log)
        assertFalse(steps.active)

        // 逐帧看的时候跟上了一起看的组
        host.inGroup = false
        steps.open()
        host.inGroup = true
        steps.step(forward = true, held = false)
        advanceTimeBy(1_000)
        assertEquals(emptyList<Boolean>(), host.done)
    }

    @Test
    fun `时间精确到毫秒`() {
        assertEquals("12:34.007", frameTimeText(754_007))
        assertEquals("1:00:00.000", frameTimeText(3_600_000))
    }
}
