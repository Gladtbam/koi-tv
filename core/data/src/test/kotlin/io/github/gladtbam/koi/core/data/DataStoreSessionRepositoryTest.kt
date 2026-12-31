package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSessionRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo(
        id = "server-1",
        name = "家里的服务器",
        version = "12.0.0",
        type = ServerType.JELLYFIN,
        baseUrl = "http://192.168.1.10:8096",
    )
    private val session = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")

    private fun file() = File(tmp.root, "sessions.json")

    private val headers = ServerRouteTable(Connections.System)

    private fun repository(scope: CoroutineScope, file: File = file(), headers: ServerRouteTable = this.headers) =
        SessionStores(
            DataStoreFactory.create(serializer = StoredSessionsSerializer, scope = scope, produceFile = { file }),
            headers,
        )

    @Test
    fun `没有登录时当前会话为空`() = runTest {
        assertNull(repository(backgroundScope).activeSession.first())
    }

    @Test
    fun `保存后能读到当前会话`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `同一用户再次登录时替换旧会话`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        val renewed = session.copy(accessToken = "token-2")
        repository.setActive(renewed)
        assertEquals(renewed, repository.activeSession.first())

        // 旧令牌不能留在文件里
        repository.expire(renewed)
        assertNull(repository.activeSession.first())
    }

    @Test
    fun `退出登录后当前会话为空`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.expire(session)
        assertNull(repository.activeSession.first())
    }

    @Test
    fun `会话在重新打开文件后仍然存在`() = runTest {
        val firstScope = CoroutineScope(coroutineContext + Job())
        repository(firstScope).setActive(session)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        assertEquals(session, repository(backgroundScope).activeSession.first())
    }

    private val other = Session(server, userId = "user-2", userName = "小红", accessToken = "token-3")

    @Test
    fun `可以保存多个账号并在其间切换`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        assertEquals(listOf(session, other), repository.sessions.first())
        assertEquals(other, repository.activeSession.first())

        repository.switchTo(session.key)
        assertEquals(session, repository.activeSession.first())

        // 没保存过的账号不能切换过去
        repository.switchTo("server-1/nobody")
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `删除当前账号时改用指定的账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(other.key, next = session.key)
        assertEquals(listOf(session), repository.sessions.first())
        assertEquals(session, repository.activeSession.first())
    }

    @Test
    fun `删除当前账号且没有指定下一个时回到未登录`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(other.key)
        assertNull(repository.activeSession.first())
        assertEquals(listOf(session), repository.sessions.first())
    }

    @Test
    fun `删除其他账号不影响当前账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.remove(session.key, next = "server-1/nobody")
        assertEquals(other, repository.activeSession.first())
        assertEquals(listOf(other), repository.sessions.first())
    }

    @Test
    fun `令牌失效时只删失效的那个账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.expire(other)
        assertNull(repository.activeSession.first())
        assertEquals(listOf(session), repository.sessions.first())
    }

    @Test
    fun `换了账号以后，旧账号的令牌失效不影响新账号`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.setActive(other)
        repository.expire(session)
        assertEquals(other, repository.activeSession.first())
        assertEquals(listOf(other), repository.sessions.first())
    }

    @Test
    fun `记下转码权限只改那个账号，不切换当前账号`() = runTest {
        val repository = repository(backgroundScope)
        val other = session.copy(userId = "user-2", userName = "小红", accessToken = "token-2")
        repository.setActive(other)
        repository.setActive(session)

        repository.update(other.key) { it.copy(permissions = PlaybackPermissions.NONE) }
        assertEquals(session, repository.activeSession.first())
        assertEquals(listOf(other.copy(permissions = PlaybackPermissions.NONE), session), repository.sessions.first())

        // 没有这个账号时什么也不做
        repository.update("server-1/没有这个人") { it.copy(permissions = PlaybackPermissions.ALL) }
        assertEquals(listOf(other.copy(permissions = PlaybackPermissions.NONE), session), repository.sessions.first())
    }

    @Test
    fun `重新登录同一账号时沿用记下的转码权限，直到读到新的`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.update(session.key) { it.copy(permissions = PlaybackPermissions.NONE) }

        val renewed = session.copy(accessToken = "token-2")
        repository.setActive(renewed)
        assertEquals(renewed.copy(permissions = PlaybackPermissions.NONE), repository.activeSession.first())

        repository.setActive(renewed.copy(permissions = PlaybackPermissions.ALL))
        assertEquals(PlaybackPermissions.ALL, repository.activeSession.first()?.permissions)
    }

    @Test
    fun `移动账号到头为止，重新登录后名字和位置不变`() = runTest {
        val repository = repository(backgroundScope)
        val third = session.copy(userId = "user-3", userName = "小刚")
        listOf(session, other, third).forEach { repository.setActive(it) }
        suspend fun order() = repository.sessions.first().map { it.userId }

        repository.move(third.key, -1)
        assertEquals(listOf("user-1", "user-3", "user-2"), order())
        repository.move(third.key, -5)
        assertEquals(listOf("user-3", "user-1", "user-2"), order())
        repository.move("server-1/没有这个人", 1)
        repository.move(other.key, 1)
        assertEquals(listOf("user-3", "user-1", "user-2"), order())

        repository.update(third.key) { it.copy(nickname = "爸妈") }
        repository.setActive(third.copy(accessToken = "token-9"))
        assertEquals(listOf("user-3", "user-1", "user-2"), order())
        assertEquals("爸妈", repository.activeSession.first()?.displayName)
    }

    @Test
    fun `令牌失效后重新登录，起的名字还在，自己退出的就没有了`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        repository.update(session.key) { it.copy(nickname = "爸妈") }
        repository.expire(session)
        repository.setActive(session)
        assertEquals("爸妈", repository.activeSession.first()?.nickname)

        // 正在退出时令牌又失效了，后面那次删除也要清掉名字
        repository.expire(session)
        repository.remove(session.key)
        repository.setActive(session)
        assertNull(repository.activeSession.first()?.nickname)
    }

    @Test
    fun `旧版本保存的会话没有转码权限，读出来为 null`() = runTest {
        val old = """{"sessions":[{"server":{"id":"server-1","name":"家里的服务器","version":"12.0.0",""" +
            """"type":"JELLYFIN","baseUrl":"http://192.168.1.10:8096"},"userId":"user-1","userName":"小明",""" +
            """"accessToken":"token-1"}],"activeKey":"server-1/user-1"}"""
        file().writeText(old)
        val repository = repository(backgroundScope)
        val read = repository.activeSession.first()
        assertEquals(session, read)
        assertNull(read?.permissions)
        assertEquals(emptyList<String>(), repository.headerNames("server-1").first())
    }

    private val key = ServerHeader("X-Key", "secret-value")
    private val homeUrl = "http://192.168.1.10:8096"

    private fun ServerRouteTable.sent(url: String) = URI(url).toURL().let { headersFor(it, it) }

    /** 在登录页填了 [entered] 再登录。 */
    private suspend fun SessionStores.signIn(session: Session, vararg entered: ServerHeader) {
        entered.forEach(headers::put)
        headers.connectTo(session.server.baseUrl)
        setActive(session)
    }

    @Test
    fun `登录时填的请求头跟着服务器存下，重新打开后照样发`() = runTest {
        val firstScope = CoroutineScope(coroutineContext + Job())
        val repository = repository(firstScope)
        repository.signIn(session, key)
        assertEquals(listOf("X-Key"), repository.headerNames("server-1").first())
        assertEquals(listOf(key), headers.sent(homeUrl))
        // 登录页上填的已经用掉，不会带给下一台服务器
        assertEquals(emptyList<String>(), headers.names.value)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val reopened = ServerRouteTable(Connections.System)
        assertEquals(session, repository(backgroundScope, headers = reopened).activeSession.first())
        assertEquals(listOf(key), reopened.sent("$homeUrl/Items"))
        assertEquals(emptyList<ServerHeader>(), reopened.sent("http://192.168.1.11:8096/Items"))
    }

    @Test
    fun `再次登录同一台服务器时，没填就沿用，填了就换掉`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        repository.signIn(other)
        assertEquals(listOf(key), headers.sent(homeUrl))

        val renewed = ServerHeader("X-New", "new-value")
        repository.signIn(session, renewed)
        assertEquals(listOf(renewed), headers.sent(homeUrl))
    }

    @Test
    fun `令牌失效后重新登录不用再填，退出登录时一起删掉`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        repository.expire(session)
        // 登录页要先连上服务器
        assertEquals(listOf(key), headers.sent(homeUrl))
        repository.signIn(session)
        assertEquals(listOf(key), headers.sent(homeUrl))

        repository.remove(session.key)
        assertEquals(emptyList<ServerHeader>(), headers.sent(homeUrl))
        assertFalse("secret-value" in file().readText())
    }

    @Test
    fun `服务器上还有别的账号时，退出一个不删请求头`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        repository.signIn(other)
        repository.remove(session.key)
        assertEquals(listOf(key), headers.sent(homeUrl))
        repository.remove(other.key)
        assertEquals(emptyList<ServerHeader>(), headers.sent(homeUrl))
    }

    @Test
    fun `登录别的服务器时，删掉已经没有账号的服务器的请求头`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        repository.expire(session)
        repository.signIn(session.copy(server = server.copy(id = "server-2", baseUrl = "http://friend:8096")))
        assertEquals(emptyList<ServerHeader>(), headers.sent(homeUrl))
        assertEquals(emptyList<ServerHeader>(), headers.sent("http://friend:8096"))
        assertFalse("secret-value" in file().readText())
    }

    @Test
    fun `在设置里添加、删除，马上生效，只影响这台服务器`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session)
        repository.signIn(session.copy(server = server.copy(id = "server-2", baseUrl = "http://friend:8096")))
        repository.putHeader("server-1", key)
        repository.putHeader("server-1", key.copy(name = "x-key", value = "newer"))
        assertEquals(listOf("x-key"), repository.headerNames("server-1").first())
        assertEquals(listOf("newer"), headers.sent(homeUrl).map { it.value })
        assertEquals(emptyList<ServerHeader>(), headers.sent("http://friend:8096"))

        repository.removeHeader("server-1", "X-KEY")
        assertEquals(emptyList<ServerHeader>(), headers.sent(homeUrl))
        // 没有这台服务器时什么也不做
        repository.putHeader("nobody", key)
        assertFalse("secret-value" in file().readText())
    }

    @Test
    fun `登录后才知道是 Jellyfin，填的 Authorization 不留`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key, ServerHeader("Authorization", "Basic abc"))
        assertEquals(listOf(key), headers.sent(homeUrl))

        val emby =
            session.copy(server = server.copy(id = "server-2", type = ServerType.EMBY, baseUrl = "http://emby:8096"))
        repository.signIn(emby, ServerHeader("Authorization", "Basic abc"))
        assertEquals(listOf("Authorization"), headers.sent("http://emby:8096").map { it.name })
    }

    @Test
    fun `文件被改过时，不合法的请求头不发`() = runTest {
        val stored = """{"sessions":[{"server":{"id":"server-1","name":"NAS","version":"12.0.0","type":"JELLYFIN",""" +
            """"baseUrl":"$homeUrl"},"userId":"user-1","userName":"小明","accessToken":"token-1"}],""" +
            """"activeKey":"server-1/user-1","requestHeaders":{"server-1":{"headers":[{"name":"X-Key",""" +
            """"value":"a\r\nHost: b"},""" +
            """{"name":"Host","value":"evil"},{"name":"X-Ok","value":"ok"}]}}}"""
        file().writeText(stored)
        assertEquals("server-1/user-1", repository(backgroundScope).activeSession.first()?.key)
        assertEquals(listOf(ServerHeader("X-Ok", "ok")), headers.sent(homeUrl))
    }

    @Test
    fun `会话和存着的内容的文字描述里都不含请求头的值`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        assertFalse("secret-value" in repository.activeSession.first().toString())
        val stored = StoredSessionsSerializer.readFrom(file().inputStream())
        assertFalse("secret-value" in stored.toString())
        assertEquals(listOf(key), stored.requestHeaders.getValue("server-1").headers)
    }

    @Test(expected = CorruptionException::class)
    fun `文件内容损坏时报告损坏而不是崩溃`() = runTest {
        StoredSessionsSerializer.readFrom("不是 JSON".byteInputStream())
    }

    @Test
    fun `会话的文字描述里不含令牌`() {
        assertFalse(session.toString().contains(session.accessToken))
    }

    private val proxy = ServerProxy(ProxyType.SOCKS5, "192.168.1.2", 1080, "koi", "proxy-secret")

    private fun ServerRouteTable.proxy(url: String) = proxyFor(URI(url).toURL())

    @Test
    fun `登录时填的代理跟着服务器存下，重新打开后照样用，令牌失效后也留着，退出时删掉`() = runTest {
        val firstScope = CoroutineScope(coroutineContext + Job())
        val first = repository(firstScope)
        headers.setProxy(proxy)
        first.signIn(session)
        assertEquals(proxy, first.proxy("server-1").first())
        assertNull(headers.proxy.value)
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val reopened = ServerRouteTable(Connections.System)
        val repository = repository(backgroundScope, headers = reopened)
        assertEquals(session, repository.activeSession.first())
        assertEquals(proxy, reopened.proxy("$homeUrl/Items"))

        repository.expire(session)
        assertEquals(proxy, reopened.proxy(homeUrl))
        repository.setActive(session)
        assertEquals(proxy, repository.proxy("server-1").first())

        repository.remove(session.key)
        assertNull(reopened.proxy(homeUrl))
        assertFalse("proxy-secret" in file().readText())
    }

    @Test
    fun `几台服务器用同一个代理和用户名时，改了密码都跟着改`() = runTest {
        val repository = repository(backgroundScope)
        val friend = session.copy(server = session.server.copy(id = "server-2", baseUrl = "https://friend.example.com"))
        val away = session.copy(server = session.server.copy(id = "server-3", baseUrl = "https://away.example.com"))
        listOf(session, friend, away).forEach { repository.setActive(it) }
        val someoneElse = proxy.copy(user = "someone")
        repository.setProxy("server-1", proxy)
        repository.setProxy("server-3", someoneElse)

        val changed = proxy.copy(password = "changed")
        repository.setProxy("server-2", changed)
        assertEquals(changed, repository.proxy("server-1").first())
        assertEquals(someoneElse, repository.proxy("server-3").first())

        // 登录时填的也一样
        headers.setProxy(proxy)
        headers.connectTo(friend.server.baseUrl)
        repository.signIn(friend)
        assertEquals(proxy, repository.proxy("server-1").first())
        assertEquals(proxy, repository.proxy("server-2").first())
    }

    @Test
    fun `在设置里改代理不影响请求头，反过来也一样`() = runTest {
        val repository = repository(backgroundScope)
        repository.signIn(session, key)
        repository.setProxy("server-1", proxy)
        assertEquals(proxy, headers.proxy(homeUrl))
        assertEquals(listOf(key), headers.sent(homeUrl))

        repository.removeHeader("server-1", "X-Key")
        assertEquals(proxy, repository.proxy("server-1").first())
        repository.setProxy("server-1", null)
        assertNull(headers.proxy(homeUrl))
        assertFalse("proxy-secret" in file().readText())
        // 没有这台服务器时什么也不做
        repository.setProxy("nobody", proxy)
        assertNull(repository.proxy("nobody").first())
    }

    @Test
    fun `最后一个账号的令牌失效后重新登录，服务器的几个地址和其他设置还在`() = runTest {
        val repository = repository(backgroundScope)
        val outside = "https://nas.example.com"
        repository.setActive(
            session.copy(
                server = server.copy(
                    addresses = listOf(homeUrl, outside),
                    macAddress = "00:11:22:33:44:55",
                    parallelLoading = true,
                    fastestAddress = true,
                ),
            ),
        )
        repository.expire(repository.activeSession.first()!!)
        assertEquals(emptyList<Session>(), repository.sessions.first())
        // 还没重新登录时也认得这台服务器，别的地址自称是它时要问
        assertFalse(headers.isNewAddress(server.copy(baseUrl = outside)))
        assertTrue(headers.isNewAddress(server.copy(baseUrl = "http://192.168.1.66:8096")))

        repository.setActive(session.copy(accessToken = "token-9"))
        val restored = repository.activeSession.first()!!.server
        assertEquals(listOf(homeUrl, outside), restored.addresses)
        assertEquals("00:11:22:33:44:55", restored.macAddress)
        assertTrue(restored.parallelLoading)
        assertTrue(restored.fastestAddress)

        // 自己退出的就不留了
        repository.remove(session.key)
        repository.setActive(session)
        assertEquals(session.server, repository.activeSession.first()?.server)
    }

    @Test
    fun `登录别的服务器时，不再留着令牌失效的那台服务器`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session.copy(server = server.copy(macAddress = "00:11:22:33:44:55")))
        repository.expire(session)
        repository.setActive(session.copy(server = server.copy(id = "server-2", baseUrl = "http://friend:8096")))
        assertFalse("00:11:22:33:44:55" in file().readText())
    }

    @Test
    fun `已经重新登录后，旧令牌的请求才回来说失效，不删新的`() = runTest {
        val repository = repository(backgroundScope)
        repository.setActive(session)
        val renewed = session.copy(accessToken = "token-9")
        repository.setActive(renewed)
        repository.expire(session)
        assertEquals(renewed, repository.activeSession.first())
    }
}
