package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import java.io.File
import java.net.URI
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val LAN = "http://192.168.1.10:8096"
private const val WAN = "https://nas.example.com"
private const val NEW = "https://tv.example.com"

class ServerAddressesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, LAN)
    private val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")

    /** [answers] 里没有的地址一直不回应，和连不上的局域网地址一样。 */
    private class Network(val answers: MutableMap<String, suspend () -> AddressCheck>) : ServerAuthenticator {
        val probed = mutableListOf<String>()
        var connectResult: ServerResult<ServerInfo> = ServerResult.Failure(ServerError.UNREACHABLE)

        override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck {
            probed += address
            return answers[address]?.invoke() ?: awaitCancellation()
        }

        var onConnect: () -> Unit = {}

        override suspend fun connect(address: String): ServerResult<ServerInfo> {
            onConnect()
            return connectResult
        }

        override fun discoverLocalServers(): Flow<DiscoveredServer> = error("用不到")
        override suspend fun authenticateByName(server: ServerInfo, username: String, password: String) = error("用不到")
        override suspend fun isQuickConnectEnabled(server: ServerInfo) = error("用不到")
        override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> = error("用不到")
        override suspend fun approveQuickConnect(session: Session, code: String) = error("用不到")
        override suspend fun logout(session: Session) = error("用不到")
    }

    private val network = Network(mutableMapOf())

    /** 发过的网络唤醒。 */
    private val sent = mutableListOf<String>()
    private val certificates = FakeCertificates()

    private val headers = ServerRouteTable(Connections.System)
    private val localNetwork = FakeLocalNetworkAccess()

    private fun TestScope.repository() = SessionStores(
        DataStoreFactory.create(
            StoredSessionsSerializer,
            scope = backgroundScope,
            produceFile = { File(tmp.root, "sessions.json") },
        ),
        headers,
    )

    private fun TestScope.addresses(repository: SessionStores) =
        DefaultServerAddresses(repository, repository, network, certificates, {
            sent += it
        }, { currentTime }, {}, localNetwork, headers)

    private suspend fun SessionStores.current() = activeSession.first()?.server?.baseUrl

    @Test
    fun `只有一个地址时不去试`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        addresses(repository).prepare(xiaoming.key)
        assertEquals(emptyList<String>(), network.probed)
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `搜索其他服务器前，只有一个地址的也确认一次，离开一会儿再回来重新确认`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        // 换了网络，这个地址上是别的设备
        network.answers[LAN] = { AddressCheck.OtherServer }
        assertFalse(addresses.confirm(server))
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        assertTrue(addresses.confirm(server))
        assertTrue(addresses.confirm(server))
        assertEquals(2, network.probed.size)

        // 确认过之后服务器停了：现在去问的话要如实说没有回应
        network.answers.clear()
        assertFalse(addresses.answers(server))
        assertEquals(3, network.probed.size)
        assertTrue(addresses.confirm(server))

        addresses.setForeground(false)
        delay(ReadySession.AWAY_AFTER_MS)
        addresses.setForeground(true)
        assertFalse(addresses.confirm(server))
    }

    @Test
    fun `只有一个地址、服务器把它转到别的端口时，以后改用转过去的`() = runTest {
        val repository = repository().apply {
            setActive(xiaohong)
            setActive(xiaoming)
        }
        val addresses = addresses(repository)
        // 只是默认端口也连得上：原来的不改
        network.answers[LAN] = { AddressCheck.Found("http://192.168.1.10:9999") }
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        runCurrent()
        assertEquals(LAN, repository.current())

        addresses.setForeground(false)
        delay(ReadySession.AWAY_AFTER_MS)
        network.answers[LAN] = { AddressCheck.Found("https://192.168.1.10:8920", redirected = true) }
        addresses.setForeground(true)
        runCurrent()
        assertEquals(setOf("https://192.168.1.10:8920"), repository.sessions.first().map { it.server.baseUrl }.toSet())
        assertEquals(emptyList<String>(), repository.activeSession.first()!!.server.addresses)
    }

    @Test
    fun `换了域名时先问，同意后才改用新地址，同一台服务器的账号一起改`() = runTest {
        val repository = repository().apply {
            setActive(xiaohong)
            setActive(xiaoming)
        }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Moved(WAN) }
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        runCurrent()
        val moved = MovedAddress(from = LAN, to = WAN)
        assertEquals(mapOf("server-1" to moved), addresses.moved.value)
        assertEquals(LAN, repository.current())

        // 新地址连不上，或者上面是别的服务器：不改，还可以再试
        network.answers[WAN] = { AddressCheck.OtherServer }
        assertFalse(addresses.follow(server, moved))
        assertEquals(LAN, repository.current())
        assertEquals(mapOf("server-1" to moved), addresses.moved.value)

        network.answers[WAN] = { AddressCheck.Found(WAN) }
        assertTrue(addresses.follow(server, moved))
        assertEquals(setOf(WAN), repository.sessions.first().map { it.server.baseUrl }.toSet())
        assertEquals(emptyMap<String, MovedAddress>(), addresses.moved.value)
    }

    @Test
    fun `只有一个地址的服务器没有回应时隔一会儿再看，看出换了域名为止`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        delay(30_000)
        assertEquals(emptyMap<String, MovedAddress>(), addresses.moved.value)
        network.answers[LAN] = { AddressCheck.Moved(WAN) }
        assertEquals(MovedAddress(LAN, WAN), addresses.moved.first { it.isNotEmpty() }["server-1"])

        // 看出来以后不再一直问
        val probes = network.probed.size
        delay(60_000)
        assertEquals(probes, network.probed.size)

        // 手动改了地址就不用问了
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        addresses.update(server) { listOf(WAN) }
        assertEquals(emptyMap<String, MovedAddress>(), addresses.moved.value)
    }

    @Test
    fun `几个地址里有一个能用就不问换域名，都用不了才问`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        network.answers[WAN] = { AddressCheck.Moved(NEW) }
        addresses.prepare(xiaoming.key)
        assertEquals(emptyMap<String, MovedAddress>(), addresses.moved.value)
        assertEquals(LAN, repository.current())

        network.answers[LAN] = { AddressCheck.NoAnswer }
        addresses.prepare(xiaoming.key, recheck = true)
        assertEquals(mapOf("server-1" to MovedAddress(WAN, NEW)), addresses.moved.value)
        // 断网时说不清换没换，不收回
        network.answers[WAN] = { AddressCheck.NoAnswer }
        addresses.prepare(xiaoming.key, recheck = true)
        assertEquals(setOf("server-1"), addresses.moved.value.keys)

        network.answers[NEW] = { AddressCheck.Found(NEW) }
        assertTrue(addresses.follow(server, MovedAddress(WAN, NEW)))
        assertEquals(NEW, repository.current())
        assertEquals(listOf(LAN, NEW), repository.activeSession.first()?.server?.addresses)
        assertEquals(emptySet<String>(), addresses.unusable.value)
    }

    @Test
    fun `局域网地址连得上就用它，即使外网先回应`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
            useAddress("server-1", WAN, WAN)
        }
        network.answers[LAN] = { delay(800).let { AddressCheck.Found(LAN) } }
        network.answers[WAN] = { AddressCheck.Found(WAN) }

        addresses(repository).prepare(xiaoming.key)
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `局域网地址没回应时改用外网，只等一会儿`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[WAN] = { AddressCheck.Found(WAN) }

        val start = currentTime
        addresses(repository).prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
        assertTrue(currentTime - start <= 1_500)
    }

    @Test
    fun `几个地址都用不了时，不从 https 换成 http 的`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming.copy(server = server.copy(baseUrl = WAN)))
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[WAN] = { AddressCheck.OtherServer }
        network.answers[LAN] = { AddressCheck.NoAnswer }
        addresses(repository).prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
    }

    @Test
    fun `同一个地址上是别的服务器时不用`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[LAN] = { AddressCheck.OtherServer }
        network.answers[WAN] = { delay(2_000).let { AddressCheck.Found(WAN) } }

        addresses(repository).prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
    }

    @Test
    fun `都连不上时不换，网络恢复后自己再试`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)
        assertEquals(LAN, repository.current())

        addresses.start(backgroundScope)
        addresses.setForeground(true)
        delay(6_000)
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        assertEquals(WAN, repository.activeSession.first { it?.server?.baseUrl != LAN }?.server?.baseUrl)
    }

    @Test
    fun `允许连接局域网以后重新选，不用等上次选的过期`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        localNetwork.answer(allowed = false)
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        val addresses = addresses(repository)
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        assertEquals(WAN, repository.activeSession.first { it?.server?.baseUrl != LAN }?.server?.baseUrl)

        network.answers[LAN] = { AddressCheck.Found(LAN) }
        localNetwork.answer(allowed = true)
        assertEquals(LAN, repository.activeSession.first { it?.server?.baseUrl != WAN }?.server?.baseUrl)
    }

    @Test
    fun `选好以后断了网，别处发现都用不了后也会接着试`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        val addresses = addresses(repository)
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        addresses.checks.first { addresses.isChecked(repository.activeSession.first()!!.server) }

        // 断网，补报进度时重新选地址
        delay(60_000)
        network.answers.clear()
        addresses.prepare(xiaoming.key)
        assertEquals(setOf("server-1"), addresses.unusable.value)
        // 网络断一下不算没核对过：手机遥控、一起看的组不用断开重来
        assertTrue(addresses.isChecked(repository.activeSession.first()!!.server))

        // 网络恢复
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        addresses.unusable.first { it.isEmpty() }
    }

    @Test
    fun `添加连得上的地址，同一台服务器上的账号都有`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            setActive(xiaohong)
        }
        network.connectResult = ServerResult.Success(server.copy(baseUrl = WAN))
        network.answers[LAN] = { AddressCheck.Found(LAN) }

        assertEquals(AddAddressResult.Added, addresses(repository).add(server, "nas.example.com"))
        assertEquals(List(2) { listOf(LAN, WAN) }, repository.sessions.first().map { it.server.addresses })
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `另一台服务器和重复的地址不加`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)

        network.connectResult = ServerResult.Success(server.copy(id = "server-2", baseUrl = WAN))
        assertEquals(AddAddressResult.OtherServer, addresses.add(server, WAN))
        network.connectResult = ServerResult.Success(server)
        assertEquals(AddAddressResult.Duplicate, addresses.add(server, LAN))
        assertEquals(emptyList<String>(), repository.activeSession.first()?.server?.addresses)
    }

    @Test
    fun `填的地址转到了别的主机时不直接添加，把转到哪里交给用户看`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        network.connectResult = ServerResult.Success(server.copy(baseUrl = NEW))
        assertEquals(AddAddressResult.Redirected(NEW), addresses.add(server, "nas.example.com"))
        assertEquals(emptyList<String>(), repository.activeSession.first()?.server?.addresses)

        // 只补上协议和端口，或者大小写不同的，还是填的那个
        network.connectResult = ServerResult.Success(server.copy(baseUrl = "https://nas.example.com:8920"))
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        assertEquals(AddAddressResult.Added, addresses.add(server, "http://NAS.example.com"))
    }

    @Test
    fun `正在连新地址时反悔，什么也不改`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        network.answers[WAN] = {
            delay(1_000)
            AddressCheck.Found(WAN)
        }
        val following = launch { addresses.follow(server, MovedAddress(from = LAN, to = WAN)) }
        delay(500)
        following.cancel()
        advanceUntilIdle()
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `连不上时，写了协议的地址可以仍然添加`() = runTest {
        val addresses = addresses(repository().apply { setActive(xiaoming) })
        assertEquals(AddAddressResult.Failed(ServerError.UNREACHABLE, WAN), addresses.add(server, " $WAN/ "))
        assertEquals(AddAddressResult.Failed(ServerError.UNREACHABLE, null), addresses.add(server, "nas.example.com"))

        network.connectResult = ServerResult.Failure(ServerError.SECURE_CONNECTION_FAILED)
        assertEquals(AddAddressResult.Failed(ServerError.SECURE_CONNECTION_FAILED, null), addresses.add(server, WAN))
    }

    @Test
    fun `证书没通过验证时带上这次的证书`() = runTest {
        val addresses = addresses(repository().apply { setActive(xiaoming) })
        certificates.reject(testCertificate("nas.example.com:443", sha256 = "以前的"))
        assertEquals(AddAddressResult.Failed(ServerError.UNREACHABLE, WAN), addresses.add(server, WAN))

        val certificate = testCertificate("nas.example.com:443")
        network.onConnect = { certificates.reject(certificate) }
        network.connectResult = ServerResult.Failure(ServerError.SECURE_CONNECTION_FAILED)
        assertEquals(
            AddAddressResult.Failed(ServerError.SECURE_CONNECTION_FAILED, null, certificate),
            addresses.add(server, WAN),
        )
    }

    @Test
    fun `刚发现都用不了时不再等一遍，要求重新选时才选`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[LAN] = { AddressCheck.NoAnswer }
        network.answers[WAN] = { AddressCheck.NoAnswer }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)

        // 刚信任了证书，马上就连得上了
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        addresses.prepare(xiaoming.key)
        assertEquals(LAN, repository.current())
        addresses.prepare(xiaoming.key, recheck = true)
        assertEquals(WAN, repository.current())
    }

    @Test
    fun `几个地址都用不了时记下来，有一个能用后去掉`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)
        assertEquals(setOf("server-1"), addresses.unusable.value)

        network.answers[WAN] = { AddressCheck.Found(WAN) }
        delay(5_000)
        addresses.prepare(xiaoming.key)
        assertEquals(emptySet<String>(), addresses.unusable.value)
    }

    @Test
    fun `删掉正在用的地址后换成剩下的，只剩一个时不再是列表`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        addresses(repository).update(repository.activeSession.first()!!.server) { it - LAN }
        assertEquals(server.copy(baseUrl = WAN), repository.activeSession.first()?.server)
    }

    @Test
    fun `重新登录时沿用填过的地址，加上这次用的`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
            setActive(xiaohong.copy(server = server.copy(baseUrl = "http://nas.local:8096")))
        }
        val saved = repository.activeSession.first()!!.server
        assertEquals("http://nas.local:8096", saved.baseUrl)
        assertEquals(
            List(2) { listOf(LAN, WAN, "http://nas.local:8096") },
            repository.sessions.first().map { it.server.addresses },
        )
        // 另一个账号正在用的地址不变
        assertEquals(LAN, repository.sessions.first().first { it.key == xiaoming.key }.server.baseUrl)
    }

    @Test
    fun `正在用的地址上是别的服务器、别的地址连不上时，换成连不上的那个`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        network.answers[LAN] = { AddressCheck.OtherServer }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
        assertFalse(addresses.isChecked(repository.activeSession.first()!!.server))
    }

    @Test
    fun `核对过才算，离开一会儿再回来要重新核对`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        // 只有一个地址的不核对
        assertTrue(addresses.isChecked(server))

        repository.updateAddresses("server-1") { listOf(LAN, WAN) }
        val saved = repository.activeSession.first()!!.server
        assertFalse(addresses.isChecked(saved))
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        addresses.prepare(xiaoming.key)
        assertTrue(addresses.isChecked(saved))
        assertFalse(addresses.isChecked(saved.copy(baseUrl = WAN)))

        addresses.setForeground(false)
        delay(ReadySession.AWAY_AFTER_MS)
        addresses.setForeground(true)
        assertFalse(addresses.isChecked(saved))
    }

    @Test
    fun `刚发现都连不上时不再等一遍`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)
        val start = currentTime
        addresses.prepare(xiaoming.key)
        assertEquals(start, currentTime)
    }

    @Test
    fun `没写端口的地址第一次连上时补上端口`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf("http://nas.local", WAN) }
        }
        network.answers["http://nas.local"] = { AddressCheck.Found("http://nas.local:8096") }
        addresses(repository).prepare(xiaoming.key)
        val saved = repository.activeSession.first()!!.server
        assertEquals("http://nas.local:8096", saved.baseUrl)
        assertEquals(listOf("http://nas.local:8096", WAN), saved.addresses)
    }

    @Test
    fun `修改时用保存着的列表，不会盖掉同时做的修改`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val before = repository.activeSession.first()!!.server
        val addresses = addresses(repository)
        addresses.update(before) { it - WAN }
        addresses.update(before) { it + "http://nas.local:8096" }
        assertEquals(listOf(LAN, "http://nas.local:8096"), repository.activeSession.first()!!.server.addresses)
    }

    @Test
    fun `切到前台时唤醒服务器，屏保和补报进度选地址时不唤醒`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            setMacAddress("server-1", "00:11:32:AA:BB:CC")
        }
        val addresses = addresses(repository)
        addresses.prepare(xiaoming.key)
        addresses.start(backgroundScope)
        runCurrent()
        assertEquals(emptyList<String>(), sent)

        addresses.setForeground(true)
        runCurrent()
        assertEquals(listOf("00:11:32:AA:BB:CC"), sent)
    }

    @Test
    fun `添加新地址时带上这台服务器的自定义请求头，存下后一直带`() = runTest {
        val key = ServerHeader("X-Key", "secret")
        val repository = repository().apply {
            setActive(xiaoming.copy(server = server.copy(baseUrl = WAN)))
            putHeader("server-1", key)
        }
        fun sent(url: String) = URI(url).toURL().let { headers.headersFor(it, it) }
        val second = "https://second.example.com"
        var during = emptyList<ServerHeader>()
        network.onConnect = { during = sent(second) }
        network.connectResult = ServerResult.Success(server.copy(id = "server-9", baseUrl = second))
        addresses(repository).add(repository.activeSession.first()!!.server, second)
        assertEquals(listOf(key), during)
        // 是另一台服务器，没有加上，以后也不发给它
        assertEquals(emptyList<ServerHeader>(), sent(second))

        network.connectResult = ServerResult.Success(server.copy(baseUrl = second))
        addresses(repository).add(repository.activeSession.first()!!.server, second)
        assertEquals(listOf(key), sent(second))
    }

    /** 请求连不上 [url] 时做的事，返回之后该连哪里。 */
    private suspend fun lost(url: String): String {
        checkNotNull(headers.onUnreachable)(URI(url).toURL())
        return headers.inUse(URI(url).toURL()).toString()
    }

    @Test
    fun `用着的地址断了，换到连得上的那个，几个请求一起失败时只看一次`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        addresses.update(server) { it + WAN }
        assertEquals(LAN, repository.current())
        assertEquals("$LAN/Items", lost("$LAN/Items"))

        // 刚选过也要重新看：请求是在那以后失败的
        delay(1_000)
        network.answers.clear()
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        network.probed.clear()
        val requests = List(3) { async { lost("$LAN/Items?page=$it") } }
        assertEquals(List(3) { "$WAN/Items?page=$it" }, requests.awaitAll())
        assertEquals(listOf(LAN, WAN), network.probed)
        assertEquals(WAN, repository.current())

        // 外网的也断了，局域网的恢复了
        delay(1_000)
        network.answers.clear()
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        assertEquals("$LAN/Items", lost("$WAN/Items"))
        assertEquals("$LAN/Items", headers.inUse(URI("$LAN/Items").toURL()).toString())
    }

    @Test
    fun `只有一个地址、别人的地址和都连不上时不换`() = runTest {
        val repository = repository().apply { setActive(xiaoming) }
        val addresses = addresses(repository)
        assertEquals("$LAN/Items", lost("$LAN/Items"))
        addresses.update(server) { it + WAN }
        network.probed.clear()
        delay(10_000)
        assertEquals("https://other.example.com/a", lost("https://other.example.com/a"))
        assertEquals(emptyList<String>(), network.probed)
        assertEquals("$LAN/Items", lost("$LAN/Items"))
        assertEquals(listOf(LAN, WAN), network.probed)
        // 换成了别的设备的地址不用
        network.answers[WAN] = { AddressCheck.OtherServer }
        delay(10_000)
        assertEquals("$LAN/Items", lost("$LAN/Items"))
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `两个家里的服务器是同一个局域网地址，换了地址也不会发到另一家`() = runTest {
        val friend = Session(server.copy(id = "server-2"), userId = "user-9", userName = "朋友", accessToken = "token-9")
        val repository = repository().apply {
            setActive(friend)
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        // 在朋友家：局域网地址上是朋友的服务器
        network.answers[LAN] = { AddressCheck.OtherServer }
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        addresses.prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
        repository.switchTo(friend.key)
        assertEquals("$LAN/Items", headers.inUse(URI("$LAN/Items").toURL()).toString())
        // 朋友的服务器断了也不去动别人的
        network.probed.clear()
        delay(60_000)
        assertEquals("$LAN/Items", lost("$LAN/Items"))
        assertEquals(emptyList<String>(), network.probed)
    }

    @Test
    fun `局域网地址上换成了别的设备，以前换过的不能又把请求送回去`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        addresses.prepare(xiaoming.key)
        assertEquals("$LAN/Items", headers.inUse(URI("$WAN/Items").toURL()).toString())

        delay(60_000)
        network.answers[LAN] = { AddressCheck.OtherServer }
        network.answers[WAN] = { AddressCheck.NoAnswer }
        addresses.prepare(xiaoming.key)
        assertEquals(WAN, repository.current())
        assertFalse(addresses.isChecked(repository.activeSession.first()!!.server))
        assertEquals("$WAN/Items", headers.inUse(URI("$WAN/Items").toURL()).toString())
        assertEquals("$WAN/Items", headers.inUse(URI("$LAN/Items").toURL()).toString())

        // 两个地址上都是别的设备：哪个都不换，也不把一个换成另一个
        delay(60_000)
        network.answers[WAN] = { AddressCheck.OtherServer }
        addresses.prepare(xiaoming.key)
        assertEquals("$LAN/Items", headers.inUse(URI("$LAN/Items").toURL()).toString())
    }

    @Test
    fun `局域网的断了换到外网以后，恢复了会自己换回来`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        addresses.checks.first { addresses.isChecked(repository.activeSession.first()!!.server) }
        // 用着排在最前面的那个时不用一直看
        network.probed.clear()
        delay(60 * 60_000)
        assertEquals(emptyList<String>(), network.probed)

        network.answers.remove(LAN)
        lost("$LAN/Items")
        assertEquals(WAN, repository.current())
        // 还没恢复时接着用外网的
        delay(6 * 60_000)
        assertEquals(WAN, repository.current())
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        delay(6 * 60_000)
        assertEquals(LAN, repository.current())
        // 正在播放的还从外网的读，不用断开
        assertEquals("$WAN/Items", headers.inUse(URI("$WAN/Items").toURL()).toString())
    }

    @Test
    fun `局域网的断着时外网的换了域名，同意以后，局域网的恢复了也会换回来`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        network.answers[WAN] = { AddressCheck.Moved(NEW) }
        network.answers[NEW] = { AddressCheck.Found(NEW) }
        addresses.start(backgroundScope)
        addresses.setForeground(true)
        delay(60_000)
        assertTrue(addresses.follow(repository.activeSession.first()!!.server, MovedAddress(WAN, NEW)))
        delay(6 * 60_000)
        assertEquals(NEW, repository.current())
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        delay(6 * 60_000)
        assertEquals(LAN, repository.current())
    }

    @Test
    fun `换地址时，一直开着的连接直接换过去，中间不断开`() = runTest {
        val repository = repository().apply {
            setActive(xiaoming)
            updateAddresses("server-1") { listOf(LAN, WAN) }
        }
        val addresses = addresses(repository)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        network.answers[WAN] = { AddressCheck.Found(WAN) }
        val ready = readySession(repository.activeSession, addresses = addresses)
        val seen = mutableListOf<String?>()
        backgroundScope.launch { ready.whileVisible.collect { seen += it?.server?.baseUrl } }
        addresses.start(backgroundScope)
        ready.setForeground(true)
        delay(60_000)
        assertEquals(LAN, seen.last())

        seen.clear()
        network.answers.remove(LAN)
        lost("$LAN/Items")
        delay(60_000)
        network.answers[LAN] = { AddressCheck.Found(LAN) }
        delay(6 * 60_000)
        assertEquals(listOf<String?>(WAN, LAN), seen)
    }

    @Test
    fun `补全地址只认写了协议的`() {
        assertEquals("https://nas.example.com:8920/emby", completeAddress("HTTPS://nas.example.com:8920/emby/"))
        assertNull(completeAddress("nas.example.com:8096"))
        assertNull(completeAddress("ftp://nas.example.com"))
        assertNull(completeAddress("http://"))
    }
}
