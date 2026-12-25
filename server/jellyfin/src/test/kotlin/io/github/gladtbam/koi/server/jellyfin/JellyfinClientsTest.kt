package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinClientsTest {

    private val session = Session(
        server = ServerInfo("s1", "Jellyfin", "10.11.0", ServerType.JELLYFIN, "http://nas"),
        userId = "0f8fad5bd9cb469fa16570867728950e",
        userName = "koi",
        accessToken = "token",
    )

    /** 请求回了 401，再读公开信息时发生 [publicInfo]。返回最后的结果。 */
    private fun unauthorized(publicInfo: () -> String): ServerResult<Unit> = runBlocking {
        val clients = FakeJellyfinApi { publicInfo() }.clients
        clients.call(session, "Test") { throw InvalidStatusException(401) }
    }

    @Test
    fun `服务器自己回 401 是令牌失效，前面的代理回的不是`() {
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), unauthorized { "{}" })
        assertEquals(ServerResult.Failure(ServerError.UNKNOWN), unauthorized { throw InvalidStatusException(401) })
        assertEquals(ServerResult.Failure(ServerError.UNKNOWN), unauthorized { throw InvalidStatusException(403) })
    }

    @Test
    fun `公开信息读不到但不是被拒绝时，照样当成令牌失效`() {
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), unauthorized { throw InvalidStatusException(502) })
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), unauthorized { throw TimeoutException() })
    }
}
