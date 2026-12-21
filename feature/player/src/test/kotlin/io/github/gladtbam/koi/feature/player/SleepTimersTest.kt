package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SleepTimersTest {

    @Test
    fun `不足一分钟算一分钟，到了是 0`() {
        assertEquals(30, SleepTimers.minutesLeft(endsAtMillis = 1_800_000, nowMillis = 0))
        assertEquals(1, SleepTimers.minutesLeft(endsAtMillis = 1_800_000, nowMillis = 1_799_999))
        assertEquals(0, SleepTimers.minutesLeft(endsAtMillis = 1_800_000, nowMillis = 1_800_000))
        assertEquals(0, SleepTimers.minutesLeft(endsAtMillis = 1_800_000, nowMillis = 2_000_000))
    }

    @Test
    fun `按定时找回面板里的选项`() {
        assertEquals(SleepTimerOption.OFF, SleepTimerOption.of(null))
        assertEquals(SleepTimerOption.END_OF_EPISODE, SleepTimerOption.of(SleepTimer.EndOfEpisode))
        assertEquals(SleepTimerOption.MIN_60, SleepTimerOption.of(SleepTimer.At(minutes = 60, endsAtMillis = 0)))
    }
}
