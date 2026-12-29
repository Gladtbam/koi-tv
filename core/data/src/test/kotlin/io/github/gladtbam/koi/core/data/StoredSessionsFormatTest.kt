package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 会话文件的格式：改代码时字段的名字不能变，不然更新以后要全部重新登录，请求头、代理和 PIN 也没了。 */
class StoredSessionsFormatTest {

    private val saved = """
        {
          "sessions": [{
            "server": {
              "id": "s1", "name": "NAS", "version": "10.11", "type": "JELLYFIN", "baseUrl": "http://nas:8096",
              "addresses": ["http://nas:8096", "https://nas.example"], "macAddress": "001122334455",
              "parallelLoading": true, "fastestAddress": true
            },
            "userId": "u1", "userName": "小明", "accessToken": "t1", "nickname": "家里",
            "permissions": {"remux": true, "videoTranscoding": false, "audioTranscoding": true, "remoteSubtitles": true},
            "avatarPath": "/avatar", "syncPlay": "JOIN", "administrator": true
          }],
          "activeKey": "s1/u1",
          "pins": {"s1/u1": {"salt": "ab", "hash": "cd"}},
          "askOnStart": false,
          "settingsPin": {"salt": "ef", "hash": "01"},
          "requestHeaders": {
            "s1": {
              "headers": [{"name": "X-Key", "value": "v"}],
              "proxy": {"type": "SOCKS5", "host": "10.0.0.2", "port": 1080, "user": "a", "password": "b"}
            },
            "s2": {"headers": [{"name": "X-Old", "value": "w"}], "addresses": ["http://old"]}
          },
          "expiredNames": {"s2/u2": "爸妈"},
          "addressSpeeds": {"s1": {"atMillis": 5, "bitsPerSecond": {"http://nas:8096": 900000000}}}
        }
    """.trimIndent()

    @Test
    fun `现在的文件读得出全部内容，再存还是一样`() = runTest {
        val stored = StoredSessionsSerializer.readFrom(saved.byteInputStream())
        val session = stored.sessions.single()
        assertEquals(session.key, stored.activeKey)
        assertEquals(listOf("家里", "001122334455"), listOf(session.nickname, session.server.macAddress))
        assertTrue(session.server.parallelLoading && session.server.fastestAddress && !stored.askOnStart)
        assertEquals(
            PlaybackPermissions(
                remux = true,
                videoTranscoding = false,
                audioTranscoding = true,
                remoteSubtitles = true,
            ),
            session.permissions,
        )
        assertEquals(
            listOf("/avatar", SyncPlayAccess.JOIN, true),
            listOf(session.avatarPath, session.syncPlay, session.administrator),
        )
        assertEquals(
            mapOf("s1" to MeasuredAddresses(5, mapOf("http://nas:8096" to 900_000_000L))),
            stored.addressSpeeds,
        )
        assertEquals(StoredPin("ab", "cd"), stored.pins[session.key])
        assertEquals(StoredPin("ef", "01"), stored.settingsPin)
        assertEquals(
            StoredHeaders(
                listOf(ServerHeader("X-Key", "v")),
                proxy = ServerProxy(ProxyType.SOCKS5, "10.0.0.2", 1080, "a", "b"),
            ),
            stored.requestHeaders["s1"],
        )
        assertEquals(listOf("http://old"), stored.requestHeaders.getValue("s2").addresses)
        assertEquals(mapOf("s2/u2" to "爸妈"), stored.expiredNames)

        val written =
            java.io.ByteArrayOutputStream().also { StoredSessionsSerializer.writeTo(stored, it) }.toString("UTF-8")
        assertEquals(Json.parseToJsonElement(saved), Json.parseToJsonElement(written))
    }
}
