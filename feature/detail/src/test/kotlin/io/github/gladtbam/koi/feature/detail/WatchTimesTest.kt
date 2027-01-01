package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchTimesTest {

    private val film = MediaItem(id = "m", type = MediaType.MOVIE, name = "电影", runTimeMillis = 6_000_000)
    private val date: Instant = Instant.parse("2026-12-28T12:00:00Z")

    @Test
    fun `看了一半的只算剩下的，不知道片长或者记的位置过了结尾时不写`() {
        assertEquals(6_000_000L, film.remainingMillis)
        assertEquals(1_000_000L, film.copy(resumePositionMillis = 5_000_000).remainingMillis)
        assertNull(film.copy(resumePositionMillis = 6_000_001).remainingMillis)
        assertNull(film.copy(runTimeMillis = null).remainingMillis)
        assertNull("只知道第一段的", film.copy(inParts = true).remainingMillis)
    }

    @Test
    fun `标为没看过以后不写以前的观看日期`() {
        fun watched(item: MediaItem) = detail(item, emptyList()).copy(lastPlayed = date).lastWatched
        assertEquals(date, watched(film.copy(played = true)))
        assertEquals(date, watched(film.copy(resumePositionMillis = 1)))
        assertNull(watched(film))
    }
}
