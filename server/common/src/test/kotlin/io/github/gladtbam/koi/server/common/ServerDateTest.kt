package io.github.gladtbam.koi.server.common

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerDateTest {

    private val played = Instant.parse("2026-12-25T01:00:00Z")
    private val serverNow = "Fri, 25 Dec 2026 01:30:00 GMT"

    @Test
    fun `电视的时钟慢或快时，换算成电视上的时刻`() {
        assertEquals(
            Instant.parse("2026-12-25T00:50:00Z"),
            played.onLocalClock(serverNow, now = Instant.parse("2026-12-25T01:20:00Z")),
        )
        assertEquals(
            Instant.parse("2026-12-25T03:00:00Z"),
            played.onLocalClock(serverNow, now = Instant.parse("2026-12-25T03:30:00Z")),
        )
    }

    @Test
    fun `不知道服务器现在几点时，当作两边一样`() {
        assertEquals(played, played.onLocalClock(null, now = Instant.parse("2026-12-25T05:00:00Z")))
        assertEquals(played, played.onLocalClock("昨天", now = Instant.parse("2026-12-25T05:00:00Z")))
    }
}
