package io.github.gladtbam.koi.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeEntryTest {

    private fun type(digits: String) = digits.fold("") { typed, digit -> TimeEntry.add(typed, digit.digitToInt()) }

    @Test
    fun `从右往左依次是秒、分、小时`() {
        assertEquals("0:00:00", TimeEntry.text(""))
        assertEquals("0:00:05", TimeEntry.text(type("5")))
        assertEquals("0:05:30", TimeEntry.text(type("530")))
        assertEquals("1:23:45", TimeEntry.text(type("12345")))
        assertEquals("12:34:56", TimeEntry.text(type("123456")))
        assertEquals((3_600 + 23 * 60 + 45) * 1_000L, TimeEntry.millis(type("12345")))
        assertEquals(0L, TimeEntry.millis(""))
    }

    @Test
    fun `秒超过 59 时照算`() {
        assertEquals(90_000L, TimeEntry.millis(type("90")))
        assertEquals((75 * 60 + 80) * 1_000L, TimeEntry.millis(type("7580")))
    }

    @Test
    fun `开头的 0 不算，最多六位，可以删`() {
        assertEquals(type("530"), type("00530"))
        assertEquals("123456", type("1234567"))
        assertEquals("123", TimeEntry.delete(type("1234")))
        assertEquals("", TimeEntry.delete(""))
    }
}
