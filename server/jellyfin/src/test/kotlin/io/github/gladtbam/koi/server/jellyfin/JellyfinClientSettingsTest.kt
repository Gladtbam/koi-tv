package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.FileInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinClientSettingsTest {

    private var answer = """{"SortBy":"SortName","CustomPrefs":{"tvhome":null,"koi.home":"{}"},"Client":"koi"}"""
    private val api = FakeJellyfinApi { answer }
    private val settings = JellyfinClientSettings(api.clients)
    private val session = Session(
        server = ServerInfo("server", "NAS", "10.11.0", ServerType.JELLYFIN, "http://nas"),
        userId = "00000000-0000-0000-0000-000000000099",
        userName = "koi",
        accessToken = "token",
    )

    @Test
    fun `按用户和客户端读，改完整份以 JSON 写回`() = runBlocking {
        val read = (settings.read(session) as ServerResult.Success<ClientSettings>).value
        assertEquals(mapOf("koi.home" to "{}"), read.values)

        assertEquals(
            ServerResult.Success(Unit),
            settings.save(session, read, mapOf("koi.home" to null, "koi.fonts" to "1")),
        )
        val query = "client=koi&userId=00000000-0000-0000-0000-000000000099"
        assertEquals(listOf("GET /DisplayPreferences/koi $query", "POST /DisplayPreferences/koi $query"), api.requests)
        val sent = api.bodies.last() as FileInfo
        assertEquals("application/json", sent.mediaType)
        assertEquals(
            Json.parseToJsonElement(
                """{"SortBy":"SortName","CustomPrefs":{"tvhome":null,"koi.fonts":"1"},"Client":"koi"}""",
            ),
            Json.parseToJsonElement(sent.content.decodeToString()),
        )
    }

    @Test
    fun `返回的不是 JSON 时算失败`() = runBlocking {
        answer = "<html></html>"
        assertEquals(ServerResult.Failure(ServerError.UNKNOWN), settings.read(session))
    }
}
