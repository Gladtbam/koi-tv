package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.unused
import java.net.URL
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerPlaybackSettingsTest {
    private val repository = FakePlaybackSettingsRepository(PlaybackSettings(defaultQuality = StreamQuality.P1080_20M))

    private fun server(address: String) =
        ServerInfo(id = "s", name = "NAS", version = "10.11", type = ServerType.JELLYFIN, baseUrl = address)

    private fun session(address: String) = Session(server(address), "u", "用户", "t")

    private suspend fun quality(address: String) =
        ServerPlaybackSettings(repository) { "example" in it.baseUrl }.of(session(address)).defaultQuality

    @Test
    fun `外网地址用单独设的画质，没设时两边一样`() = runTest {
        assertEquals(StreamQuality.P1080_20M, quality("https://example.com"))
        repository.update { it.copy(awayQuality = StreamQuality.P720_3M) }
        assertEquals(StreamQuality.P720_3M, quality("https://example.com"))
        assertEquals(StreamQuality.P1080_20M, quality("http://192.168.1.2:8096"))
        repository.update { it.copy(awayQuality = StreamQuality.AUTO) }
        assertEquals("外网也可以设成原画", StreamQuality.AUTO, quality("https://example.com"))
    }

    @Test
    fun `局域网的 IP 和名字不查 DNS，域名看指到哪里，走代理的都算外网`() = runTest {
        val asked = mutableListOf<String>()
        var proxied: String? = null
        val routes = object : ServerRoutes by unused() {
            override fun proxyFor(server: URL): ServerProxy? =
                if (server.host == proxied) ServerProxy(ProxyType.HTTP, "p.example", 1080) else null
        }
        suspend fun away(address: String) = ServerPlaybackSettings.usesOutsideAddress(server(address), routes) {
            asked += it
            "home" in it
        }
        assertFalse(away("http://192.168.1.2:8096"))
        assertFalse(away("http://nas.local:8096"))
        assertEquals(emptyList<String>(), asked)
        assertFalse("家里的 DNS 指到局域网地址", away("https://home.example.com"))
        assertTrue(away("https://example.com"))
        proxied = "192.168.1.2"
        assertTrue(away("http://192.168.1.2:8096"))
    }

    @Test
    fun `刚查过的地址一分钟内不再查，同时问的只查一次，换了地址要重新查`() = runTest {
        val asked = mutableListOf<String>()
        val time = TestTimeSource()
        val answer = RecentAnswer<String>(time) {
            asked += it
            delay(3_000)
            "home" in it
        }
        assertEquals(listOf(true, true, true), List(3) { async { answer.of("home.example.com") } }.awaitAll())
        assertEquals("同时问的等同一个答案", 3_000L, currentTime)
        time += 59.seconds
        assertTrue(answer.of("home.example.com"))
        assertEquals(1, asked.size)
        assertFalse(answer.of("example.com"))
        time += 61.seconds
        assertFalse(answer.of("example.com"))
        assertEquals(listOf("home.example.com", "example.com", "example.com"), asked)
    }

    @Test
    fun `没查到地址时先当作外网，过几秒就重新查`() = runTest {
        var online = false
        var asked = 0
        val time = TestTimeSource()
        val answer = RecentAnswer<String>(time) {
            asked++
            if (online) true else null
        }
        assertFalse(answer.of("home.example.com"))
        online = true
        time += 5.seconds
        assertFalse("同一次播放里的答案一样", answer.of("home.example.com"))
        assertEquals(1, asked)
        time += 6.seconds
        assertTrue(answer.of("home.example.com"))
    }
}
