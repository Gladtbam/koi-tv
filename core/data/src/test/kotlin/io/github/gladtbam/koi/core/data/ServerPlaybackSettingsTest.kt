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
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
