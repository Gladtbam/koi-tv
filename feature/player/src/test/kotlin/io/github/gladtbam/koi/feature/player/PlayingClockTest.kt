package io.github.gladtbam.koi.feature.player

import java.util.TimeZone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayingClockTest {
    private val hour = 3_600_000L
    private val noon = 1_798_286_400_000L / hour * hour
    private val china = TimeZone.getTimeZone("Asia/Shanghai")
    private val india = TimeZone.getTimeZone("Asia/Kolkata")

    @Test
    fun `只在整点后的十秒里显示`() {
        assertFalse(isOnTheHour(noon - 1, china))
        assertTrue(isOnTheHour(noon, china))
        assertTrue(isOnTheHour(noon + 9_999, china))
        assertFalse(isOnTheHour(noon + 10_000, china))
        assertFalse(isOnTheHour(noon + hour / 2, china))
    }

    @Test
    fun `差半小时的时区按当地的整点`() {
        assertFalse(isOnTheHour(noon, india))
        assertTrue(isOnTheHour(noon + hour / 2, india))
    }
}
