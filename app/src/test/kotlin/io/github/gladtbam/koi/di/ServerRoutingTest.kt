package io.github.gladtbam.koi.di

import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.testing.unused
import javax.inject.Provider
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerRoutingTest {
    private fun finding(vararg addresses: String): Provider<ServerAuthenticator> = Provider {
        object : ServerAuthenticator by unused() {
            override fun discoverLocalServers() = addresses.map { DiscoveredServer("id", "NAS", it) }.asFlow()
        }
    }

    private suspend fun found(jellyfin: Provider<ServerAuthenticator>, emby: Provider<ServerAuthenticator>) =
        RoutingServerAuthenticator(mapOf(ServerType.JELLYFIN.name to jellyfin, ServerType.EMBY.name to emby))
            .discoverLocalServers().toList().map { it.address }

    @Test
    fun `两种广播都回应的只列一次`() = runTest {
        val address = "http://192.168.1.5:8096"
        assertEquals(listOf(address), found(finding(address), finding(address)))
    }

    @Test
    fun `地址里带着用户名的不要，看着像是另一台`() = runTest {
        val good = "http://192.168.1.5:8096/a@b"
        val disguised = arrayOf(
            "http://192.168.1.5:8096@192.168.1.66:8096",
            // java.net 认不出这是网址，OkHttp 照样连到 .66
            "http://192.168.1.5:8096|@192.168.1.66:8096",
            "192.168.1.5@192.168.1.66",
        )
        assertEquals(listOf(good), found(finding(*disguised), finding(good, *disguised)))
    }
}
