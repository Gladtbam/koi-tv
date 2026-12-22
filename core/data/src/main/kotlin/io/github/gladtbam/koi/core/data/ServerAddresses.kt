package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** 添加地址的结果。 */
sealed interface AddAddressResult {
    data object Added : AddAddressResult

    /** 列表里已经有这个地址。 */
    data object Duplicate : AddAddressResult

    /** 连上了，但是另一台服务器。 */
    data object OtherServer : AddAddressResult

    /**
     * [unverifiedAddress] 不为 null 时可以不检查就添加：在家里常常连不上自己的外网地址，在外面连不上家里的
     * 局域网地址，或者那个地址上是别的设备。用之前总会核对服务器 ID，填错了也只是用不上。
     */
    data class Failed(val error: ServerError, val unverifiedAddress: String?) : AddAddressResult
}

/**
 * 同一台服务器的几个地址，比如家里用局域网的、在外面用外网的。
 *
 * 打开 Koi（启动或者从后台切回来）时按顺序试，用第一个连得上的，换地址不用重新登录：令牌是服务器给的，
 * 和地址无关。用地址之前先核对服务器 ID，免得在别的网络里把令牌发给碰巧用同一个局域网地址的设备。
 */
interface ServerAddresses {

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope)

    /** 有没有 Koi 的页面在显示。 */
    fun setForeground(visible: Boolean)

    /** 进入会话 [key] 之前选好地址，最多等几秒。只有一个地址或者刚刚选过时马上返回。 */
    suspend fun prepare(key: String)

    /** 连一下 [address]，是同一台服务器时加到列表最后。地址可以省略协议和端口。 */
    suspend fun add(server: ServerInfo, address: String): AddAddressResult

    /** 换成 [addresses]（调整了顺序、删掉了几个或者加上没检查过的），再重新选一次。不能为空。 */
    suspend fun save(server: ServerInfo, addresses: List<String>)
}

/** 会话里保存的服务器地址。同一台服务器上的几个账号一起改。 */
internal interface ServerAddressStore {
    suspend fun setAddresses(serverId: String, addresses: List<String>)

    /** 改用 [address]；它不在列表里时什么也不做。 */
    suspend fun useAddress(serverId: String, address: String)
}

@Singleton
internal class DefaultServerAddresses(
    private val sessions: SessionRepository,
    private val store: ServerAddressStore,
    private val authenticator: ServerAuthenticator,
    private val elapsedMillis: () -> Long,
    private val log: (String) -> Unit,
) : ServerAddresses {

    @Inject
    constructor(sessions: SessionRepository, store: ServerAddressStore, authenticator: ServerAuthenticator) :
        this(sessions, store, authenticator, SystemClock::elapsedRealtime, { Log.i(TAG, it) })

    private val visible = MutableStateFlow(false)

    /** 启动时进首页之前和切到前台时都会选，排队做，后一次发现刚选过就跳过。 */
    private val mutex = Mutex()

    /** 服务器 ID 对应上次选好地址的时间。 */
    private val selectedAt = mutableMapOf<String, Long>()

    override fun setForeground(visible: Boolean) {
        this.visible.value = visible
    }

    override fun start(scope: CoroutineScope) {
        scope.launch {
            combine(sessions.activeSession.map { it?.key }.distinctUntilChanged(), visible) { key, visible -> key.takeIf { visible } }
                .collectLatest { key ->
                    if (key == null) return@collectLatest
                    // 电视刚唤醒时网络可能还没连上：一个都连不上就隔一会儿再试，用户按“重试”时地址已经选好了
                    while (!select(key)) delay(RETRY_INTERVAL)
                }
        }
    }

    override suspend fun prepare(key: String) {
        select(key)
    }

    override suspend fun add(server: ServerInfo, address: String): AddAddressResult =
        when (val result = authenticator.connect(address)) {
            is ServerResult.Success -> when {
                result.value.id != server.id || result.value.type != server.type -> AddAddressResult.OtherServer
                result.value.baseUrl in server.allAddresses -> AddAddressResult.Duplicate
                else -> {
                    save(server, server.allAddresses + result.value.baseUrl)
                    AddAddressResult.Added
                }
            }
            is ServerResult.Failure -> AddAddressResult.Failed(
                error = result.error,
                unverifiedAddress = completeAddress(address)
                    ?.takeIf { result.error in MAY_WORK_ELSEWHERE && it !in server.allAddresses },
            )
        }

    override suspend fun save(server: ServerInfo, addresses: List<String>) {
        require(addresses.isNotEmpty())
        store.setAddresses(server.id, addresses.distinct())
        val key = sessions.sessions.first().firstOrNull { it.server.id == server.id }?.key ?: return
        select(key, force = true)
    }

    /** 选好了、不用选时返回 true，几个地址都连不上时返回 false（接着用原来的）。 */
    private suspend fun select(key: String, force: Boolean = false): Boolean = mutex.withLock {
        val server = sessions.sessions.first().firstOrNull { it.key == key }?.server ?: return true
        if (server.addresses.size < 2) return true
        val last = selectedAt[server.id]
        if (!force && last != null && elapsedMillis() - last < RECENT_MILLIS) return true
        val address = firstReachable(server)
        if (address == null) {
            log("服务器的 ${server.addresses.size} 个地址都连不上")
            return false
        }
        selectedAt[server.id] = elapsedMillis()
        // 日志会进错误报告，不写地址
        if (address != server.baseUrl) log("改用服务器的第 ${server.addresses.indexOf(address) + 1} 个地址")
        store.useAddress(server.id, address)
        return true
    }

    /** 几个地址同时试。排在前面的优先，但最多等它 [PREFER_EARLIER]：连不上的局域网地址要等到超时才知道。 */
    private suspend fun firstReachable(server: ServerInfo): String? = coroutineScope {
        val reachable = MutableStateFlow(emptySet<String>())
        val probes = server.addresses.map { address ->
            launch {
                if (withTimeoutOrNull(PROBE_TIMEOUT) { authenticator.isServerAt(server, address) } == true) {
                    reachable.update { it + address }
                }
            }
        }
        withTimeoutOrNull(PREFER_EARLIER) {
            server.addresses.zip(probes).forEach { (address, probe) ->
                probe.join()
                if (address in reachable.value) return@withTimeoutOrNull
            }
        }
        if (reachable.value.isEmpty()) {
            val any = async { reachable.first { it.isNotEmpty() } }
            val all = launch { probes.joinAll() }
            select {
                any.onAwait {}
                all.onJoin {}
            }
        }
        coroutineContext.cancelChildren()
        server.addresses.firstOrNull { it in reachable.value }
    }

    private companion object {
        const val TAG = "ServerAddresses"
        val PROBE_TIMEOUT = 4.seconds
        val PREFER_EARLIER = 1.5.seconds
        val RETRY_INTERVAL = 10.seconds

        /** 换个网络可能就连得上的失败。 */
        val MAY_WORK_ELSEWHERE = setOf(ServerError.UNREACHABLE, ServerError.NOT_A_SERVER, ServerError.UNKNOWN)

        /** 这么久以内选过就不再选。 */
        const val RECENT_MILLIS = 10_000L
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
