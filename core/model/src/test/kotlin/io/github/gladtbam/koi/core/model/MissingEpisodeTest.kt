package io.github.gladtbam.koi.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class MissingEpisodeTest {

    @Test
    fun `首播日期在今天以后才算未播出，没有日期的算缺失`() {
        val today = LocalDate.of(2026, 12, 24)
        val item = MediaItem(id = "e", type = MediaType.EPISODE, name = "")
        val unaired =
            listOf(today.minusDays(1), today, today.plusDays(1), null).map {
                MissingEpisode(item, seasonName = null, airDate = it).isUnaired(today)
            }
        assertEquals(listOf(false, false, true, false), unaired)
    }
}
