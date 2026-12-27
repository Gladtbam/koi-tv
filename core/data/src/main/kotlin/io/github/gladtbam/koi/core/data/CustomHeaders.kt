package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.HeaderRoute
import io.github.gladtbam.koi.core.model.HeaderRoutes
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerHeaders
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.core.model.with
import io.github.gladtbam.koi.core.model.without
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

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

    /** 填的请求头是不是正在发给 [address]，见 [connectTo]。 */
    fun isFor(address: String): Boolean

    /** 接下来连接的服务器不带填的请求头，比如局域网里发现的。 */
    fun connectWithout()

    /**
     * 保存着 [server] 这个 ID 的服务器，但没有用过这个地址。ID 是服务器自己报的，谁都能冒充；而登录以后，保存着的请求头、
     * 同一台服务器上其他账号的令牌也会发到这个地址，所以地址不是在电视上填的时要先问。
     */
    fun isNewAddress(server: ServerInfo): Boolean

    /** 离开登录页或者登录成功。 */
    fun clear()
}

/** 知道现在该给哪些地址带哪些请求头：保存着的服务器由 [DataStoreSessionRepository] 放进来，正在添加的由登录页给出。 */
@Singleton
internal class RequestHeaders @Inject constructor() : ServerHeaders, LoginHeaders {

    /** 保存着的一台服务器。 */
    class Known(val serverId: String, val route: HeaderRoute)

    private val lock = Any()

    /** null 表示还没从文件里读出来。 */
    private var known: List<Known>? = null
    private var connecting: HeaderRoute? = null

    /** 发请求的线程直接读，不用等锁。 */
    @Volatile
    private var routes = HeaderRoutes(emptyList())

    private val entered = MutableStateFlow(emptyList<ServerHeader>())
    private val _names = MutableStateFlow(emptyList<String>())
    override val names: StateFlow<List<String>> = _names

    override fun headersFor(server: URL, current: URL): List<ServerHeader> = routes.headersFor(server, current)

    /** 第一次从文件里读出来时调用；[store] 已经给过更新的时什么也不做。 */
    fun load(servers: List<Known>) = change { if (known == null) known = servers }

    fun store(servers: List<Known>) = change { known = servers }

    override fun put(header: ServerHeader) = enter { it.with(header) }

    override fun remove(name: String) = enter { it.without(name) }

    override fun replace(headers: List<ServerHeader>) = enter { headers }

    override fun connectTo(address: String): String {
        val headers = entered.value
        if (headers.isEmpty()) return address.also { connectWithout() }
        connecting(serverUrl(address), headers)
        return if ("://" in address) address else "https://${address.trim()}"
    }

    override fun isFor(address: String): Boolean = serverUrl(address)?.let { url -> synchronized(lock) { connecting?.isServer(url) } } ?: false

    override fun connectWithout() = change { connecting = null }

    override fun isNewAddress(server: ServerInfo): Boolean {
        val route = synchronized(lock) { known.orEmpty().firstOrNull { it.serverId == server.id }?.route } ?: return false
        return serverUrl(server.baseUrl)?.let(route::isServer) != true
    }

    override fun clear() {
        enter { emptyList() }
        connectWithout()
    }

    /** 登录 [server] 时发给它的请求头，要和会话一起存下；没有填时为 null。 */
    fun entered(server: ServerInfo): List<ServerHeader>? = synchronized(lock) {
        val url = serverUrl(server.baseUrl) ?: return null
        connecting?.takeIf { it.isServer(url) }?.headers
    }

    /** 现在发给 [server] 的请求头。 */
    fun sentTo(server: ServerInfo): List<ServerHeader> = serverUrl(server.baseUrl)?.let { headersFor(it, it) }.orEmpty()

    /**
     * 给保存着的服务器 [serverId] 添加地址 [address] 时，用 [connect] 连一下，带上它的请求头：新地址多半也在同一个代理后面。
     * 填过 HTTPS 地址的服务器，这次也只发给 HTTPS，见 [HeaderRoute.httpsOnly]。
     */
    suspend fun <T> tryAddress(serverId: String, address: String, connect: suspend () -> T): T {
        val route = synchronized(lock) { known.orEmpty().firstOrNull { it.serverId == serverId }?.route }
        val url = route?.let { serverUrl(address, defaultScheme = if (it.httpsOnly) "https" else "http") }
        if (url == null || route.headers.isEmpty() || (route.httpsOnly && url.protocol != "https")) return connect()
        connecting(url, route.headers)
        return try {
            connect()
        } finally {
            connectWithout()
        }
    }

    private fun connecting(url: URL?, headers: List<ServerHeader>) =
        change { connecting = url?.let { HeaderRoute(listOf(it), headers) } }

    private fun enter(transform: (List<ServerHeader>) -> List<ServerHeader>) {
        entered.update(transform)
        _names.value = entered.value.map { it.name }
    }

    private fun change(block: () -> Unit) = synchronized(lock) {
        block()
        routes = HeaderRoutes(known.orEmpty().map { it.route }, connecting)
    }
}
