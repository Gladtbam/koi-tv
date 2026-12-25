package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FrameStepsTest {

    @Test
    fun `按住时一次只走一步，不攒下来`() = runTest {
        val done = mutableListOf<Boolean>()
        val steps = FrameSteps(this, step = { forward ->
            delay(200)
            done += forward
        }, sync = {})
        steps.step(forward = true)
        assertTrue(done.isEmpty())

        steps.open()
        // 系统每 50 毫秒重复一次
        repeat(10) { count ->
            steps.step(forward = true, held = count > 0)
            advanceTimeBy(50)
        }
        advanceTimeBy(1_000)
        assertEquals(listOf(true, true), done.take(2))
        assertTrue(done.size <= 3)
        steps.step(forward = false)
        advanceTimeBy(201)
        assertEquals(false, done.last())
    }

    @Test
    fun `一下一下按得快时不丢，最多记三下，结束时不再走`() = runTest {
        val done = mutableListOf<Boolean>()
        val steps = FrameSteps(this, step = { forward ->
            delay(200)
            done += forward
        }, sync = {})
        steps.open()
        steps.step(forward = false)
        steps.step(forward = false)
        steps.step(forward = true)
        advanceTimeBy(1_000)
        assertEquals(listOf(false, false, true), done)

        done.clear()
        repeat(10) { steps.step(forward = true) }
        advanceTimeBy(2_000)
        assertEquals(4, done.size)

        done.clear()
        repeat(3) { steps.step(forward = true) }
        advanceTimeBy(201)
        steps.close()
        advanceTimeBy(1_000)
        assertEquals(1, done.size)
    }

    @Test
    fun `结束时停下这一步，播放器跟到画面上的那一帧`() = runTest {
        var synced = 0
        var finished = false
        val steps = FrameSteps(this, step = {
            delay(200)
            finished = true
        }, sync = { synced++ })
        assertFalse(steps.close())
        steps.open()
        steps.step(forward = true)
        runCurrent()
        assertTrue(steps.close())
        advanceTimeBy(1_000)
        assertFalse(finished)
        assertEquals(1, synced)
        assertFalse(steps.active)
        assertFalse(steps.close())
    }

    @Test
    fun `时间精确到毫秒`() {
        assertEquals("12:34.007", frameTimeText(754_007))
        assertEquals("1:00:00.000", frameTimeText(3_600_000))
    }
}
