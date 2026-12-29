package io.github.gladtbam.koi.server.jellyfin

import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinConnectTest {

    private fun candidate(
        address: String,
        millis: Long,
        score: RecommendedServerInfoScore = RecommendedServerInfoScore.GREAT,
    ) = RecommendedServerInfo(address, millis, score, emptyList(), Result.failure(IllegalStateException("用不到")))

    private fun best(vararg candidates: RecommendedServerInfo) = candidates.toList().best()?.address

    @Test
    fun `http 和 https 都能用时用 https，慢一点也一样`() {
        val http = candidate("http://media.example.com:8096", millis = 20)
        val https = candidate("https://media.example.com", millis = 900)
        assertEquals(https.address, best(http, https))
        assertEquals(
            https.address,
            best(http, candidate(https.address, millis = 3_000, RecommendedServerInfoScore.GOOD)),
        )
    }

    @Test
    fun `https 用不了时用 http，同一种里选评分高、快的`() {
        val broken = candidate("https://nas", millis = 1, RecommendedServerInfoScore.BAD)
        assertEquals("http://nas:8096", best(broken, candidate("http://nas", 50), candidate("http://nas:8096", 10)))
        assertEquals(
            "http://nas",
            best(broken, candidate("http://nas", 50), candidate("http://nas:8096", 10, RecommendedServerInfoScore.OK)),
        )
        assertNull(best(broken))
    }
}
