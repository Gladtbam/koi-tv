package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepCountdownTest {
    private val prompts = mutableListOf<Int?>()
    private var timeUp = 0

    private fun TestScope.countdown() = SleepCountdown(
        this,
        onChange = { _, seconds -> prompts += seconds },
        onTimeUp = { timeUp++ },
        now = { currentTime },
    )

    @Test
    fun `到时间前 30 秒开始提示，没人按键就停止`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        assertEquals(SleepTimer.At(15, 15 * 60_000L), sleep.timer)
        advanceTimeBy(15 * 60_000L - 30_000)
        assertEquals(listOf<Int?>(null), prompts)
        runCurrent()
        assertEquals(30, prompts.last())
        advanceTimeBy(29_001)
        assertEquals(1, prompts.last())
        assertEquals(0, timeUp)
        advanceUntilIdle()
        assertEquals(1, timeUp)
        assertEquals(15 * 60_000L, currentTime)
        assertNull(sleep.timer)
    }

    @Test
    fun `提示时按了键就取消，没在提示时按键不影响`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        runCurrent()
        sleep.dismissPrompt()
        assertTrue(sleep.timer is SleepTimer.At)

        advanceTimeBy(15 * 60_000L - 10_000)
        sleep.dismissPrompt()
        assertNull(sleep.timer)
        assertNull(prompts.last())
        advanceUntilIdle()
        assertEquals(0, timeUp)
    }

    @Test
    fun `重新选一个就按新的算`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        advanceTimeBy(10 * 60_000L)
        sleep.set(SleepTimerOption.MIN_30)
        advanceTimeBy(20 * 60_000L)
        assertEquals(0, timeUp)
        advanceUntilIdle()
        assertEquals(1, timeUp)
        assertEquals(40 * 60_000L, currentTime)
    }

    @Test
    fun `本集结束不倒计时`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.END_OF_EPISODE)
        assertTrue(sleep.endsWithEpisode)
        advanceUntilIdle()
        assertEquals(0, timeUp)
        sleep.set(SleepTimerOption.OFF)
        assertFalse(sleep.endsWithEpisode)
    }
}
