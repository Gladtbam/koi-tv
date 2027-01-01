package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ConnectingProxy
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.KnownServerRoutes
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.isBaseOf
import io.github.gladtbam.koi.core.model.movedTo
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.core.model.with
import io.github.gladtbam.koi.core.model.without
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** 保存着的服务器的自定义请求头。同一台服务器上的几个账号共用。值存下以后不再读出来显示，所以只给出名称。 */
interface CustomHeaders {
    fun headerNames(serverId: String): Flow<List<String>>

    /** 加上 [header]，换掉原来同名的。 */
    suspend fun putHeader(serverId: String, header: ServerHeader)

    suspend fun removeHeader(serverId: String, name: String)
}

/**
 * 登录页上给还没登录的服务器填的自定义请求头，几个登录页面共用。只在内存里：登录成功时和会话一起存下，
 * 离开登录页就丢掉。
 */
interface LoginHeaders {
    /** 填好的请求头的名称。 */
    val names: StateFlow<List<String>>

    fun put(header: ServerHeader)

    fun remove(name: String)

    /** 换成手机上填的这些。 */
    fun replace(headers: List<ServerHeader>)

    /**
     * 开始连接用户输入的 [address]：从现在到登录成功，发给它的请求都带上填好的请求头。返回实际要连的地址：
     * 填了请求头、又没写协议时用 https，不能像平时那样两种都试，把请求头明着发出去。
     */
    fun connectTo(address: String): String

    /**
     * 连上了，之后登录、存下的地址是 [server] 的。它可能从填的地址转到了别的主机：登录也走填的代理，请求头不跟过去，
     * 只发给填的地址。
     */
    fun connected(server: ServerInfo)

    /** 填的请求头是不是正在发给 [address]，见 [connectTo]。 */
    fun isFor(address: String): Boolean

    /** 接下来连接的服务器不带填的请求头：[address] 是手机上填的，照样走填的代理；局域网里发现的为 null，直接连。 */
    fun connectWithout(address: String? = null)

    /**
     * 保存着 [server] 这个 ID 的服务器，但没有用过这个地址。ID 是服务器自己报的，谁都能冒充；而登录以后，保存着的请求头、
     * 同一台服务器上其他账号的令牌也会发到这个地址，所以地址不是在电视上填的时要先问。
     */
    fun isNewAddress(server: ServerInfo): Boolean

    /** 离开登录页或者登录成功。 */
    fun clear()
}

/** 保存着的服务器用的代理。同一台服务器上的几个账号共用。 */
interface ServerProxies {
    fun proxy(serverId: String): Flow<ServerProxy?>

    /** 换成 [proxy]，null 是直接连。 */
    suspend fun setProxy(serverId: String, proxy: ServerProxy?)
}

/** 登录页上给还没登录的服务器填的代理，用于手动输入的地址，登录成功时和会话一起存下。和请求头一起清掉，见 [LoginHeaders.clear]。 */
interface LoginProxy {
    val proxy: StateFlow<ServerProxy?>

    fun setProxy(proxy: ServerProxy?)
}

/** 知道现在怎么连哪些地址：保存着的服务器由 [SessionFile] 放进来，正在添加的由登录页给出。域名怎么解析由 [connections] 定。 */
@Singleton
internal class ServerRouteTable @Inject constructor(private val connections: Connections) :
    ServerRoutes,
    LoginHeaders,
    LoginProxy {

    /** 保存着的一台服务器。 */
    class Known(val serverId: String, val route: ServerRoute)

    private val lock = Any()

    /** null 表示还没从文件里读出来。 */
    private var known: List<Known>? = null
    private var connecting: ServerRoute? = null
    private var connectingProxy: ConnectingProxy? = null

    /** 发请求的线程直接读，不用等锁。 */
    @Volatile
    private var routes = KnownServerRoutes(emptyList())

    private val entered = MutableStateFlow(emptyList<ServerHeader>())
    private val _names = MutableStateFlow(emptyList<String>())
    override val names: StateFlow<List<String>> = _names

    private val _proxy = MutableStateFlow<ServerProxy?>(null)
    override val proxy: StateFlow<ServerProxy?> = _proxy

    override fun lookup(host: String): List<InetAddress> = connections.lookup(host)

    override fun open(url: URL, proxy: Proxy?): HttpURLConnection = connections.open(url, proxy)

    override fun headersFor(server: URL, current: URL): List<ServerHeader> = routes.headersFor(server, current)

    override fun proxyFor(server: URL): ServerProxy? = routes.proxyFor(server)

    override val proxies: List<ServerProxy> get() = routes.proxies

    /** 请求连不上时重新选地址，选好后调用 [settled]。由 [ServerAddresses] 给出，不在这里依赖它：它也要用这里。 */
    @Volatile
    var onUnreachable: (suspend (URL) -> Unit)? = null

    /** 断了的 [from] 换成了 [to]。不比较 URL：它的 equals 会去解析域名。 */
    private class Move(val from: URL, val to: URL)

    /** 键是服务器 ID。 */
    private val moves = MutableStateFlow(emptyMap<String, List<Move>>())

    override fun inUse(url: URL): URL = moves.value.values.flatten()
        .filter { it.from.isBaseOf(url) }
        .maxByOrNull { it.from.path.length }
        ?.let { url.movedTo(it.from, it.to) } ?: url

    override fun findAnother(url: URL): URL? {
        fun changed() = inUse(url).takeIf { it.toString() != url.toString() }
        val look = onUnreachable ?: return null
        changed()?.let { return it }
        try {
            runBlocking { withTimeoutOrNull(LOOK_MILLIS) { look(url) } }
        } catch (_: InterruptedException) {
            // 等的时候不要了（停止播放、拖走进度条）
            throw InterruptedIOException()
        }
        return changed()
    }

    /** 重新选过地址了，[server] 现在用的是它的 baseUrl。[working] 里的也连得上，正在用它们的不换；其余的都换成现在用的。 */
    fun settled(server: ServerInfo, working: Set<String>) {
        val current = serverUrl(server.baseUrl) ?: return
        val usable = working + server.baseUrl
        moves.update { all ->
            val before = all[server.id].orEmpty().flatMap { listOf(it.from.toString(), it.to.toString()) }
            val lost = (before + server.addresses).filter { it !in usable }.distinct()
                .mapNotNull { address -> serverUrl(address)?.let { Move(it, current) } }
            if (lost.isEmpty()) all - server.id else all + (server.id to lost)
        }
    }

    override fun setProxy(proxy: ServerProxy?) {
        _proxy.value = proxy
    }

    /** 第一次从文件里读出来时调用；[store] 已经给过更新的时什么也不做。 */
    fun load(servers: List<Known>) = change { if (known == null) known = servers }

    fun store(servers: List<Known>) = change { known = servers }

    override fun put(header: ServerHeader) = enter { it.with(header) }

    override fun remove(name: String) = enter { it.without(name) }

    override fun replace(headers: List<ServerHeader>) = enter { headers }

    override fun connectTo(address: String): String {
        val headers = entered.value
        if (headers.isEmpty()) return address.also { connectWithout(address) }
        connecting(serverUrl(address), headers, _proxy.value)
        return if ("://" in address) address else "https://${address.trim()}"
    }

    override fun connected(server: ServerInfo) = change {
        val url = serverUrl(server.baseUrl)
        if (url != null) connectingProxy = connectingProxy?.let { ConnectingProxy(url.host, it.proxy) }
    }

    override fun isFor(address: String): Boolean =
        serverUrl(address)?.let { url -> synchronized(lock) { connecting?.isServer(url) } } ?: false

    override fun connectWithout(address: String?) = connecting(address?.let(::serverUrl), emptyList(), _proxy.value)

    override fun isNewAddress(server: ServerInfo): Boolean {
        val route =
            synchronized(lock) { known.orEmpty().firstOrNull { it.serverId == server.id }?.route } ?: return false
        return serverUrl(server.baseUrl)?.let(route::isServer) != true
    }

    override fun clear() {
        enter { emptyList() }
        setProxy(null)
        connectWithout()
    }

    /** 登录 [server] 时发给它的请求头，要和会话一起存下；没有填时为 null。 */
    fun entered(server: ServerInfo): List<ServerHeader>? = synchronized(lock) {
        val url = serverUrl(server.baseUrl) ?: return null
        connecting?.takeIf { it.isServer(url) }?.headers
    }

    /** 登录 [server] 时填的代理；没有填时为 null。 */
    fun enteredProxy(server: ServerInfo): ServerProxy? = synchronized(lock) {
        val url = serverUrl(server.baseUrl) ?: return null
        connectingProxy?.takeIf { it.isFor(url) }?.proxy
    }

    /** 现在发给 [server] 的请求头。 */
    fun sentTo(server: ServerInfo): List<ServerHeader> = serverUrl(server.baseUrl)?.let { headersFor(it, it) }.orEmpty()

    /** 现在连 [server] 用的代理。 */
    fun usedBy(server: ServerInfo): ServerProxy? = serverUrl(server.baseUrl)?.let(::proxyFor)

    /**
     * 给保存着的服务器 [serverId] 添加地址 [address] 时，用 [connect] 连一下，带上它的请求头、走它的代理：新地址多半也在同一个反向代理后面。
     * 填过 HTTPS 地址的服务器，请求头这次也只发给 HTTPS，见 [ServerRoute.httpsOnly]。
     */
    suspend fun <T> tryAddress(serverId: String, address: String, connect: suspend () -> T): T {
        val route = synchronized(lock) { known.orEmpty().firstOrNull { it.serverId == serverId }?.route }
        val url = route?.let { serverUrl(address, defaultScheme = if (it.httpsOnly) "https" else "http") }
        if (url == null) return connect()
        connecting(
            url,
            if (route.httpsOnly && url.protocol != "https") emptyList() else route.headers,
            route.withAddress(url).proxyTo(url),
        )
        return try {
            connect()
        } finally {
            connecting(null, emptyList(), null)
        }
    }

    private fun connecting(url: URL?, headers: List<ServerHeader>, proxy: ServerProxy?) = change {
        connecting = url?.takeIf { headers.isNotEmpty() }?.let { ServerRoute(listOf(it), headers) }
        connectingProxy = if (url == null || proxy == null) null else ConnectingProxy(url.host, proxy)
    }

    private fun enter(transform: (List<ServerHeader>) -> List<ServerHeader>) {
        entered.update(transform)
        _names.value = entered.value.map { it.name }
    }

    private fun change(block: () -> Unit) = synchronized(lock) {
        block()
        routes = KnownServerRoutes(known.orEmpty().map { it.route }, connecting, connectingProxy)
    }

    private companion object {
        /** 换地址最多让请求等这么久：看一遍几个地址最多 4 秒，前面可能还有一次正在看。 */
        const val LOOK_MILLIS = 9_000L
    }
}
