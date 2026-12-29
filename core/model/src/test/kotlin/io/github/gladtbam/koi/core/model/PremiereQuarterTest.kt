package io.github.gladtbam.koi.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class PremiereQuarterTest {

    @Test
    fun `提前几天开播的算进这一季，一月的从上一年十二月算起`() {
        assertEquals("2024-12-22T00:00:00Z" to "2025-03-21T23:59:59Z", PremiereQuarter.WINTER.premiereDates(2025))
        assertEquals("2025-09-21T00:00:00Z" to "2025-12-21T23:59:59Z", PremiereQuarter.AUTUMN.premiereDates(2025))
    }

    @Test
    fun `相邻两季正好接上，不重叠也不漏`() {
        val ranges = (2023..2025).flatMap { year -> PremiereQuarter.entries.map { it.premiereDates(year) } }
        ranges.zipWithNext { (_, end), (start, _) ->
            assertEquals(Instant.parse(start), Instant.parse(end).plusSeconds(1))
        }
    }
}
