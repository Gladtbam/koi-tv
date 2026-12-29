package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class NightScheduleTest {
    @Test
    fun `可以跨过零点`() {
        val night = NightSchedule(startHour = 22, endHour = 7)
        assertEquals(listOf(22, 23) + (0..6), (22..23).filter(night::covers) + (0..21).filter(night::covers))
        val late = NightSchedule(startHour = 1, endHour = 5)
        assertEquals((1..4).toList(), (0..23).filter(late::covers))
    }

    @Test
    fun `能选的时间怎么搭配都有一段，也不会是一整天`() {
        for (start in NightSchedule.STARTS) {
            for (end in NightSchedule.ENDS) {
                val hours = (0..23).count(NightSchedule(startHour = start, endHour = end)::covers)
                assertEquals("$start 到 $end", (end - start + 24) % 24, hours)
            }
        }
    }

    @Test
    fun `别处读来的不合适时改到范围里`() {
        assertEquals(
            NightSchedule(brightnessPercent = 20),
            NightSchedule(startHour = 12, endHour = 99, brightnessPercent = 0).coerced(),
        )
    }
}
