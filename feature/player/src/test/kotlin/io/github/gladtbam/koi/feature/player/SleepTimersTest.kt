package io.github.gladtbam.koi.feature.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `播到九成算这一集看完了，时长未知时不算`() {
        assertTrue(SleepTimers.isEpisodeOver(positionMillis = 1_350_000, durationMillis = 1_500_000))
        assertFalse(SleepTimers.isEpisodeOver(positionMillis = 1_349_999, durationMillis = 1_500_000))
        assertFalse(SleepTimers.isEpisodeOver(positionMillis = 0, durationMillis = C.TIME_UNSET))
    }

    @Test
    fun `按定时找回面板里的选项`() {
        assertEquals(SleepTimerOption.OFF, SleepTimerOption.of(null))
        assertEquals(SleepTimerOption.END_OF_EPISODE, SleepTimerOption.of(SleepTimer.AfterEpisodes(0)))
        assertEquals(SleepTimerOption.TWO_MORE, SleepTimerOption.of(SleepTimer.AfterEpisodes(2)))
        assertEquals(SleepTimerOption.MIN_60, SleepTimerOption.of(SleepTimer.At(minutes = 60, endsAtMillis = 0)))
    }
}
