package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.WakeOnLan
import io.github.gladtbam.koi.core.model.isBaseOf
import io.github.gladtbam.koi.core.model.losesEncryption
import io.github.gladtbam.koi.core.model.serverUrl
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
internal class DefaultServerAddresses(
    private val sessions: SessionRepository,
    private val store: ServerAddressStore,
    private val authenticator: ServerAuthenticator,
    private val certificates: ServerCertificates,
    private val wakeOnLan: WakeOnLan,
    private val elapsedMillis: () -> Long,
    private val log: (String) -> Unit,
    private val localNetwork: LocalNetworkAccess,
    private val routes: ServerRouteTable = ServerRouteTable(Connections.System),
) : ServerAddresses {

    @Inject
    constructor(
        sessions: SessionRepository,
        store: ServerAddressStore,
        authenticator: ServerAuthenticator,
        certificates: ServerCertificates,
        wakeOnLan: WakeOnLan,
        routes: ServerRouteTable,
        localNetwork: LocalNetworkAccess,
    ) : this(
        sessions,
        store,
        authenticator,
        certificates,
        wakeOnLan,
        SystemClock::elapsedRealtime,
        { Log.i(TAG, it) },
        localNetwork,
        routes,
    )

    private val visible = MutableStateFlow(false)

    /** 启动时进首页之前和切到前台时都会选，排队做，后一次发现刚选过就跳过。 */
    private val mutex = Mutex()

    /** 核对过的地址和核对的时间，键是服务器 ID。 */
    private val checked = MutableStateFlow(emptyMap<String, Checked>())

    /** 服务器 ID 对应上次一个都连不上的时间。 */
    private val failedAt = mutableMapOf<String, Long>()

    /** 用户允许连接局域网没有。允许之前局域网地址都连不上，那时选的不算数，见 [select]。 */
    private val localNetworkAllowed: Boolean get() = localNetwork.state.value == LocalNetworkState.ALLOWED

    /** 上次选地址时 [localNetworkAllowed] 的值。 */
    private var selectedWhenAllowed = localNetworkAllowed

    @Volatile
    private var leftAt: Long? = null

    override val checks: Flow<Any> = checked

    private val _unusable = MutableStateFlow(emptySet<String>())
    override val unusable: StateFlow<Set<String>> = _unusable

    private val movedServers = MovedServers(log)
    override val moved: StateFlow<Map<String, MovedAddress>> = movedServers.servers

    private val probe = AddressProbe(authenticator)
    private val newAddresses = NewAddresses(sessions, authenticator, certificates, localNetwork, routes)

    init {
        routes.onUnreachable = ::lost
    }

    override fun isChecked(server: ServerInfo): Boolean =
        server.addresses.size < 2 || checked.value[server.id]?.address == server.baseUrl

    override suspend fun confirm(server: ServerInfo): Boolean {
        if (server.addresses.size >= 2) return isChecked(server)
        if (checked.value[server.id]?.address == server.baseUrl) return true
        val found = answers(server)
        if (found) checked.update { it + (server.id to Checked(server.baseUrl, elapsedMillis())) }
        return found
    }

    override suspend fun answers(server: ServerInfo): Boolean =
        probe.check(server, server.baseUrl) is AddressCheck.Found

    override fun setForeground(visible: Boolean) {
        val away = leftAt?.let { elapsedMillis() - it }
        leftAt = if (visible) null else elapsedMillis()
        if (visible && away != null && away >= ReadySession.AWAY_AFTER_MS) checked.value = emptyMap()
        this.visible.value = visible
    }

    override fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                sessions.activeSession.map { it?.key }.distinctUntilChanged(),
                visible,
                // 允许以后重新来一遍：之前的唤醒没有发出去，局域网地址也没有试成
                localNetwork.state.map { it == LocalNetworkState.ALLOWED }.distinctUntilChanged(),
            ) { key, visible, allowed -> key.takeIf { visible } to allowed }
                .distinctUntilChanged()
                .collectLatest { (key) ->
                    if (key == null) return@collectLatest
                    wake(key)
                    while (!settleOnlyAddress(key)) {
                        delay(RETRY_INTERVAL)
                        wake(key)
                    }
                    while (true) {
                        // 电视刚唤醒时网络可能还没连上：一个都连不上就隔一会儿再试，用户按“重试”时地址已经选好了
                        while (!select(key)) {
                            delay(RETRY_INTERVAL)
                            wake(key)
                        }
                        // 选好以后断了网，页面或者补报进度重新选的时候才会发现都用不了，这时也要接着试
                        unusable.first { unusable ->
                            sessions.sessions.first().any { it.key == key && it.server.id in unusable }
                        }
                        delay(RETRY_INTERVAL)
                    }
                }
        }
    }

    /** 服务器可能休眠了，填过 MAC 地址的发一次唤醒。醒着的不会理会，不用先看连不连得上。 */
    private suspend fun wake(key: String) {
        sessions.sessions.first().firstOrNull { it.key == key }?.server?.macAddress?.let { wakeOnLan.send(it) }
    }

    /**
     * 只有一个地址的服务器不用选，但它可能把这个地址转到了别处：令牌不跟着重定向走，不改用转过去的地址就一直连不上。
     * 还在同一个主机上（换了端口或协议）时直接改；换了主机的记在 [moved] 里，等用户同意。几个地址的在 [select] 里一起看。
     *
     * 服务器没有回应时返回 false，过一会儿再来看：可能要等它启动了才看得出换了地址。
     */
    private suspend fun settleOnlyAddress(key: String): Boolean {
        val server = sessions.sessions.first().firstOrNull { it.key == key }?.server ?: return true
        if (server.addresses.size >= 2 || checked.value[server.id]?.address == server.baseUrl) return true
        val check = probe.check(server, server.baseUrl)
        movedServers.note(server, mapOf(server.baseUrl to check))
        if (check !is AddressCheck.Found) return check is AddressCheck.Moved
        // 只是补上默认端口才连上的不改：原来的端口可能只是暂时不通
        val address = if (check.redirected) check.address else server.baseUrl
        checked.update { it + (server.id to Checked(address, elapsedMillis())) }
        if (address != server.baseUrl) {
            log("服务器的地址换了端口或协议，改用新的")
            store.useAddress(server.id, server.baseUrl, address)
        }
        return true
    }

    override suspend fun follow(server: ServerInfo, moved: MovedAddress): Boolean {
        certificates.forgetRejected(moved.to)
        localNetwork.request(moved.to)
        val check = routes.tryAddress(server.id, moved.to) { probe.check(server, moved.to) }
        if (check !is AddressCheck.Found) return false
        mutex.withLock {
            // 用户在这之前反悔就什么也不改，开始改了就改完
            withContext(NonCancellable) {
                failedAt.remove(server.id)
                store.useAddress(server.id, moved.from, check.address)
                checked.update { it + (server.id to Checked(check.address, elapsedMillis())) }
                _unusable.update { it - server.id }
                movedServers.settle(server.id)
            }
        }
        return true
    }

    override suspend fun prepare(key: String, recheck: Boolean) {
        select(key, force = recheck)
    }

    override suspend fun add(server: ServerInfo, address: String): AddAddressResult =
        newAddresses.check(server, address) { found -> update(server) { it + found } }

    override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) {
        // 原来只有一个地址时一直在用它，加上第二个后不用等核对完，免得连着的手机遥控断开一下
        if (server.addresses.size < 2) checked.update { it + (server.id to Checked(server.baseUrl, elapsedMillis())) }
        store.updateAddresses(server.id, transform)
        movedServers.settle(server.id)
        val key = sessions.sessions.first().firstOrNull { it.server.id == server.id }?.key ?: return
        select(key, force = true)
    }

    /**
     * 请求连不上 [url]，见 [ServerRoutes.findAnother]：它的服务器填了几个地址时重新选一次。几个请求常常一起失败：
     * 前一个已经换好了，或者刚确认过这个地址没有问题时，后面的不再选。
     */
    private suspend fun lost(url: URL) {
        val now = elapsedMillis()
        val session = sessions.sessions.first().filter { it.server.addresses.size >= 2 }.firstOrNull { session ->
            session.server.allAddresses.any { serverUrl(it)?.isBaseOf(url) == true }
        } ?: return
        select(session.key, lostAt = now)
    }

    /**
     * 选好了、不用选时返回 true，几个地址都用不了时返回 false。[lostAt] 是请求连不上的时间：在那以后选过就不再选。
     */
    private suspend fun select(key: String, force: Boolean = false, lostAt: Long? = null): Boolean = mutex.withLock {
        val server = sessions.sessions.first().firstOrNull { it.key == key }?.server ?: return true
        if (server.addresses.size < 2) {
            _unusable.update { it - server.id }
            routes.settled(server, working = emptySet())
            return true
        }
        val allowedSince = localNetworkAllowed && !selectedWhenAllowed
        selectedWhenAllowed = localNetworkAllowed
        if (!force && !allowedSince) {
            checked.value[server.id]?.let {
                val stillGood = if (lostAt == null) elapsedMillis() - it.at < RECENT_MILLIS else it.at >= lostAt
                if (stillGood) return true
            }
            // 启动时后台和首页会一前一后来选，前一次刚等到超时，后一次不用再等一遍
            failedAt[server.id]?.let { if (elapsedMillis() - it < FAILED_RECENTLY_MILLIS) return false }
        }
        val order = server.addressesToTry(store.addressSpeeds(server.id)?.bitsPerSecond)
        val results = probe.checkAll(server, order)
        movedServers.note(server, results)
        val (stored, address) = order.firstNotNullOfOrNull { stored ->
            (results[stored] as? AddressCheck.Found)?.let { stored to it.address }
        } ?: run {
            log("服务器的 ${server.addresses.size} 个地址都用不了")
            failedAt[server.id] = elapsedMillis()
            _unusable.update { it + server.id }
            checked.update { it - server.id }
            // 正在用的地址上是别的设备：先换成一个没有回应的，页面的请求就不会把令牌发给它。
            // 几个地址上都有别的设备回应时（比如酒店网络的登录页）没有更好的可换；不从 https 换成 http 的
            if (results[server.baseUrl] == AddressCheck.OtherServer) {
                server.addresses
                    .firstOrNull { results[it] == AddressCheck.NoAnswer && !losesEncryption(server.baseUrl, it) }
                    ?.let { store.useAddress(server.id, it, it) }
            }
            return false
        }
        // 日志会进错误报告，不写地址
        if (address != server.baseUrl) log("改用服务器的第 ${server.addresses.indexOf(stored) + 1} 个地址")
        // 来问的那次请求可能这时不要了（见 [lost]），开始改了就改完
        withContext(NonCancellable) {
            failedAt.remove(server.id)
            _unusable.update { it - server.id }
            checked.update { it + (server.id to Checked(address, elapsedMillis())) }
            store.useAddress(server.id, stored, address)
            // 也连得上的那几个不动，正在用它们的接着用；没等到结果的当作断了
            routes.settled(server.copy(baseUrl = address), results.filterValues { it is AddressCheck.Found }.keys)
        }
        return true
    }

    private data class Checked(val address: String, val at: Long)

    private companion object {
        const val TAG = "ServerAddresses"
        val RETRY_INTERVAL = 10.seconds

        /** 这么久以内选过就不再选。 */
        const val RECENT_MILLIS = 10_000L

        /** 这么久以内刚发现都用不了，就不再等一遍；要比 [RETRY_INTERVAL] 短。 */
        const val FAILED_RECENTLY_MILLIS = 3_000L
    }
}
