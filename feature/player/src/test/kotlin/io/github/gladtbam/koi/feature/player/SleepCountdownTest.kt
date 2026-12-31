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
    private val volumes = mutableListOf<Float>()

    private fun TestScope.countdown() = SleepCountdown(
        this,
        onChange = { _, seconds -> prompts += seconds },
        setVolume = { volumes += it },
        onTimeUp = { timeUp++ },
        now = { currentTime },
    )

    @Test
    fun `到时间前 60 秒开始提示，没人按键就停止`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        assertEquals(SleepTimer.At(15, 15 * 60_000L), sleep.timer)
        advanceTimeBy(15 * 60_000L - 60_000)
        assertEquals(listOf<Int?>(null), prompts)
        runCurrent()
        assertEquals(60, prompts.last())
        advanceTimeBy(59_001)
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
    fun `提示时声音每秒小一点，停止时不调回去`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        advanceTimeBy(15 * 60_000L - 60_000)
        assertEquals("还没提示时不动音量", emptyList<Float>(), volumes)
        assertEquals(1f, sleep.volume)
        advanceUntilIdle()
        assertEquals("停止以后再播放是原来的音量", 1f, sleep.volume)
        assertEquals(60, volumes.size)
        assertEquals(1f, volumes.first())
        assertEquals(volumes.sortedDescending(), volumes)
        assertEquals("一半的时候小 20 分贝", 0.1f, volumes[30], 0.001f)
        assertTrue("最后几乎听不见", volumes.last() < 0.011f)
    }

    @Test
    fun `取消或者重新选了时间，音量回到原来的`() = runTest {
        val sleep = countdown()
        sleep.set(SleepTimerOption.MIN_15)
        advanceTimeBy(15 * 60_000L - 10_000)
        assertTrue(volumes.last() < 0.05f)
        assertEquals("这时换了播放器也从这个音量开始", volumes.last(), sleep.volume)
        sleep.dismissPrompt()
        assertEquals(1f, volumes.last())
        assertEquals(1f, sleep.volume)
        val count = volumes.size
        advanceUntilIdle()
        assertEquals(count, volumes.size)

        sleep.set(SleepTimerOption.MIN_15)
        advanceTimeBy(15 * 60_000L - 10_000)
        sleep.set(SleepTimerOption.MIN_30)
        assertEquals(1f, volumes.last())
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

    @Test
    fun `再播几集时每换一集少一集，撤销时加回来，数完就和本集结束一样`() = runTest {
        val sleep = countdown()
        sleep.movedOn(1)
        assertEquals(null, sleep.timer)
        sleep.set(SleepTimerOption.TWO_MORE)
        assertTrue(sleep.playsOn)
        assertFalse(sleep.endsWithEpisode)
        sleep.movedOn(1)
        assertEquals(SleepTimer.AfterEpisodes(1), sleep.timer)
        sleep.movedOn(1)
        assertFalse(sleep.playsOn)
        assertTrue(sleep.endsWithEpisode)
        sleep.movedOn(-1)
        assertTrue(sleep.playsOn)
        // 组里连着换了几次，不会数成负的
        sleep.movedOn(5)
        assertTrue(sleep.endsWithEpisode)
        advanceUntilIdle()
        assertEquals(0, timeUp)
    }

    @Test
    fun `倒数时读屏只在出现时和剩 30 秒、10 秒时念`() {
        assertEquals(listOf(60, 30, 10), (60 downTo 1).map { spokenCountdown(60, it) }.distinct())
        assertEquals(listOf(20, 10), (20 downTo 1).map { spokenCountdown(20, it) }.distinct())
        // 刚出现就在这两个数上时不念两遍
        assertEquals(listOf(30, 10), (30 downTo 1).map { spokenCountdown(30, it) }.distinct())
    }
}
