package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.WakeOnLan
import io.github.gladtbam.koi.core.model.isOnAnotherHost
import io.github.gladtbam.koi.core.model.losesEncryption
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.withTimeoutOrNull

/** 添加地址的结果。 */
sealed interface AddAddressResult {
    data object Added : AddAddressResult

    /** 列表里已经有这个地址。 */
    data object Duplicate : AddAddressResult

    /** 连上了，但是另一台服务器。 */
    data object OtherServer : AddAddressResult

    /** 是这台服务器，但被转到了别的主机上的 [address]。没有添加，用户看过以后可以添加它。 */
    data class Redirected(val address: String) : AddAddressResult

    /**
     * [unverifiedAddress] 不为 null 时可以不检查就添加：在家里常常连不上自己的外网地址，在外面连不上家里的
     * 局域网地址，或者那个地址上是别的设备。用之前总会核对服务器 ID，填错了也只是用不上。
     *
     * [certificate] 不为 null 时，是电视验证不了这张证书；用户信任它之后再添加一次。
     */
    data class Failed(
        val error: ServerError,
        val unverifiedAddress: String?,
        val certificate: ServerCertificate? = null,
    ) : AddAddressResult
}

/**
 * 同一台服务器的几个地址，比如家里用局域网的、在外面用外网的。
 *
 * 打开 Koi（启动或者从后台切回来）时按顺序试（自动用最快的地址时按 [addressesToTry]），用第一个连得上的，换地址不用重新登录：令牌是服务器给的，
 * 和地址无关。进首页之前先核对服务器 ID，免得在别的网络里把令牌发给碰巧用同一个局域网地址的设备；
 * 自己连服务器的后台功能要等核对完才开始，见 [ReadySession]。离开一会儿再切回来时，已经打开的页面不等核对。
 */
interface ServerAddresses {

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope)

    /** 有没有 Koi 的页面在显示。 */
    fun setForeground(visible: Boolean)

    /** 进入会话 [key] 之前选好地址，最多等几秒。只有一个地址或者刚刚选过时马上返回；[recheck] 为 true 时刚选过也再选一次。 */
    suspend fun prepare(key: String, recheck: Boolean = false)

    /** 连一下 [address]，是同一台服务器时加到列表最后。地址可以省略协议和端口。 */
    suspend fun add(server: ServerInfo, address: String): AddAddressResult

    /**
     * 修改地址列表（调整顺序、删掉几个或者加上没检查过的），再重新选一次。[transform] 拿到的是保存着的列表，
     * 不能返回空列表。
     */
    suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>)

    /** 核对的结果变了时发出，之后要重新问 [isChecked]。 */
    val checks: Flow<Any>

    /** [server] 现在的地址核对过了，可以带着令牌去连。只有一个地址的服务器不核对。 */
    fun isChecked(server: ServerInfo): Boolean

    /**
     * 不是正在用的服务器，发请求之前确认现在的地址上还是它。几个地址的看 [prepare] 的结果；
     * 只有一个地址的平时不核对，这里去问一次，问过就记着，离开 Koi 一会儿再回来重新问。
     */
    suspend fun confirm(server: ServerInfo): Boolean

    /** 现在去问一次，[server] 的地址上是不是它在回应，不看之前核对的结果。 */
    suspend fun answers(server: ServerInfo): Boolean

    /** 上次选的时候几个地址都用不了的服务器的 ID。只有一个地址的服务器不在里面。 */
    val unusable: StateFlow<Set<String>>

    /**
     * 换到了别的主机上（多半是换了域名）、又没有别的地址可用的服务器，键是服务器 ID。登录后的请求不跟着重定向去别的主机，
     * 不改用新地址就一直连不上；而重定向谁都能伪造，要用户看过新地址、同意了才能改，见 [follow]。
     */
    val moved: StateFlow<Map<String, MovedAddress>>

    /** 用户同意后把 [moved] 的旧地址换成新的。先确认那里就是 [server]，不是或者连不上时什么也不改，返回 false。 */
    suspend fun follow(server: ServerInfo, moved: MovedAddress): Boolean
}

/** 服务器把 [from] 转到了 [to]。 */
data class MovedAddress(val from: String, val to: String)

/** 会话里保存的服务器地址、MAC 地址，允不允许多连接加载、自动用最快的地址，以及各地址的网速。同一台服务器上的几个账号一起改。 */
internal interface ServerAddressStore {
    suspend fun updateAddresses(serverId: String, transform: (List<String>) -> List<String>)

    /** 改用列表里的 [stored]，它不在列表里时什么也不做。[address] 和它不同时（补上了端口）替换掉它。 */
    suspend fun useAddress(serverId: String, stored: String, address: String)

    suspend fun setMacAddress(serverId: String, macAddress: String?)

    suspend fun setParallelLoading(serverId: String, enabled: Boolean)

    suspend fun setFastestAddress(serverId: String, enabled: Boolean)

    /** 上次测的几个地址的网速，没测过时为 null。 */
    suspend fun addressSpeeds(serverId: String): MeasuredAddresses?

    suspend fun saveAddressSpeeds(serverId: String, speeds: MeasuredAddresses)
}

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

    private val _moved = MutableStateFlow(emptyMap<String, MovedAddress>())
    override val moved: StateFlow<Map<String, MovedAddress>> = _moved

    override fun isChecked(server: ServerInfo): Boolean =
        server.addresses.size < 2 || checked.value[server.id]?.address == server.baseUrl

    override suspend fun confirm(server: ServerInfo): Boolean {
        if (server.addresses.size >= 2) return isChecked(server)
        if (checked.value[server.id]?.address == server.baseUrl) return true
        val found = answers(server)
        if (found) checked.update { it + (server.id to Checked(server.baseUrl, elapsedMillis())) }
        return found
    }

    override suspend fun answers(server: ServerInfo): Boolean = withTimeoutOrNull(PROBE_TIMEOUT) {
        authenticator.checkAddress(server, server.baseUrl)
    } is AddressCheck.Found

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
        val check = withTimeoutOrNull(PROBE_TIMEOUT) { authenticator.checkAddress(server, server.baseUrl) }
        noteMoved(server, mapOf(server.baseUrl to check))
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

    /** 按 [results] 更新 [moved]。有一个地址能用，或者没有哪个转到了别处时，就没有要问的。 */
    private fun noteMoved(server: ServerInfo, results: Map<String, AddressCheck?>) {
        val found = results.values.any { it is AddressCheck.Found }
        val moved = server.allAddresses.firstNotNullOfOrNull { address ->
            (results[address] as? AddressCheck.Moved)?.let { MovedAddress(from = address, to = it.address) }
        }.takeUnless { found }
        // 没有回应的说不清换没换：上次看到换了的，网络断一下还是要问
        if (moved == null && !found && results.values.all { it == null || it == AddressCheck.NoAnswer }) return
        if (moved != null && _moved.value[server.id] != moved) log("服务器转到了别的主机，要问用户改不改用新地址")
        _moved.update { if (moved == null) it - server.id else it + (server.id to moved) }
    }

    override suspend fun follow(server: ServerInfo, moved: MovedAddress): Boolean {
        certificates.forgetRejected(moved.to)
        localNetwork.request(moved.to)
        val check = withTimeoutOrNull(PROBE_TIMEOUT) {
            routes.tryAddress(server.id, moved.to) { authenticator.checkAddress(server, moved.to) }
        }
        if (check !is AddressCheck.Found) return false
        mutex.withLock {
            // 用户在这之前反悔就什么也不改，开始改了就改完
            withContext(NonCancellable) {
                failedAt.remove(server.id)
                store.useAddress(server.id, moved.from, check.address)
                checked.update { it + (server.id to Checked(check.address, elapsedMillis())) }
                _unusable.update { it - server.id }
                _moved.update { it - server.id }
            }
        }
        return true
    }

    override suspend fun prepare(key: String, recheck: Boolean) {
        select(key, force = recheck)
    }

    override suspend fun add(server: ServerInfo, address: String): AddAddressResult {
        certificates.forgetRejected(address)
        localNetwork.request(address)
        return when (val result = routes.tryAddress(server.id, address) { authenticator.connect(address) }) {
            is ServerResult.Success -> when {
                result.value.id != server.id || result.value.type != server.type -> AddAddressResult.OtherServer
                result.value.baseUrl in known(server) -> AddAddressResult.Duplicate
                // 重定向谁都能伪造，添加后各账号的令牌可能会发过去，要用户看过才行
                isOnAnotherHost(address, result.value.baseUrl) -> AddAddressResult.Redirected(result.value.baseUrl)
                else -> {
                    update(server) { it + result.value.baseUrl }
                    AddAddressResult.Added
                }
            }
            is ServerResult.Failure -> AddAddressResult.Failed(
                error = result.error,
                unverifiedAddress = completeAddress(address)?.takeIf {
                    result.error.isTemporary && it !in known(server)
                },
                certificate = certificates.rejectedAt(address),
            )
        }
    }

    override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) {
        // 原来只有一个地址时一直在用它，加上第二个后不用等核对完，免得连着的手机遥控断开一下
        if (server.addresses.size < 2) checked.update { it + (server.id to Checked(server.baseUrl, elapsedMillis())) }
        store.updateAddresses(server.id, transform)
        _moved.update { it - server.id }
        val key = sessions.sessions.first().firstOrNull { it.server.id == server.id }?.key ?: return
        select(key, force = true)
    }

    private suspend fun known(server: ServerInfo): List<String> =
        sessions.sessions.first().filter { it.server.id == server.id }.flatMap { it.server.allAddresses }

    /** 选好了、不用选时返回 true，几个地址都用不了时返回 false。 */
    private suspend fun select(key: String, force: Boolean = false): Boolean = mutex.withLock {
        val server = sessions.sessions.first().firstOrNull { it.key == key }?.server ?: return true
        if (server.addresses.size < 2) {
            _unusable.update { it - server.id }
            return true
        }
        val allowedSince = localNetworkAllowed && !selectedWhenAllowed
        selectedWhenAllowed = localNetworkAllowed
        if (!force && !allowedSince) {
            checked.value[server.id]?.let { if (elapsedMillis() - it.at < RECENT_MILLIS) return true }
            // 启动时后台和首页会一前一后来选，前一次刚等到超时，后一次不用再等一遍
            failedAt[server.id]?.let { if (elapsedMillis() - it < FAILED_RECENTLY_MILLIS) return false }
        }
        val order = server.addressesToTry(store.addressSpeeds(server.id)?.bitsPerSecond)
        val results = checkAll(server, order)
        noteMoved(server, results)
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
        failedAt.remove(server.id)
        _unusable.update { it - server.id }
        // 日志会进错误报告，不写地址
        if (address != server.baseUrl) log("改用服务器的第 ${server.addresses.indexOf(stored) + 1} 个地址")
        checked.update { it + (server.id to Checked(address, elapsedMillis())) }
        store.useAddress(server.id, stored, address)
        return true
    }

    /**
     * [addresses] 同时检查，有结果就返回，还没结果的不在里面。排在前面的优先，但最多等它 [PREFER_EARLIER]：
     * 连不上的局域网地址要等到超时才知道。
     */
    private suspend fun checkAll(server: ServerInfo, addresses: List<String>): Map<String, AddressCheck> =
        coroutineScope {
            val results = MutableStateFlow(emptyMap<String, AddressCheck>())
            val probes = addresses.map { address ->
                launch {
                    val result =
                        withTimeoutOrNull(PROBE_TIMEOUT) { authenticator.checkAddress(server, address) }
                            ?: AddressCheck.NoAnswer
                    results.update { it + (address to result) }
                }
            }
            withTimeoutOrNull(PREFER_EARLIER) {
                addresses.zip(probes).forEach { (address, probe) ->
                    probe.join()
                    if (results.value[address] is AddressCheck.Found) return@withTimeoutOrNull
                }
            }
            val decided =
                results.first { found -> found.size == addresses.size || found.values.any { it is AddressCheck.Found } }
            coroutineContext.cancelChildren()
            decided
        }

    private data class Checked(val address: String, val at: Long)

    private companion object {
        const val TAG = "ServerAddresses"
        val PROBE_TIMEOUT = 4.seconds
        val PREFER_EARLIER = 1.5.seconds
        val RETRY_INTERVAL = 10.seconds

        /** 这么久以内选过就不再选。 */
        const val RECENT_MILLIS = 10_000L

        /** 这么久以内刚发现都用不了，就不再等一遍；要比 [RETRY_INTERVAL] 短。 */
        const val FAILED_RECENTLY_MILLIS = 3_000L
    }
}

/** 用户写的是带协议的完整地址时，去掉末尾的斜杠返回；省略了协议的不知道该用哪种，返回 null。 */
internal fun completeAddress(text: String): String? {
    val uri = try {
        URI(text.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val scheme = uri.scheme?.lowercase()
    if ((scheme != "http" && scheme != "https") || uri.host == null) return null
    return "$scheme://${uri.rawAuthority}${uri.rawPath.orEmpty().trimEnd('/')}"
}
