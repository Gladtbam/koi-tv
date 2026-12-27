package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/** 用户给服务器填了代理时经过它连接。没填的照旧：系统设了代理就用系统的。SOCKS5 的登录见 core:model 的 ProxyLogins。 */
internal fun OkHttpClient.Builder.through(routes: ServerRoutes): OkHttpClient.Builder {
    val pool = ConnectionPool()
    return connectionPool(pool)
        .proxySelector(ServerProxySelector(routes))
        .proxyAuthenticator(ServerProxyAuthenticator(routes))
        .addInterceptor(ProxyChanges(routes, pool))
}

private class ServerProxySelector(private val routes: ServerRoutes) : ProxySelector() {
    private val system = getDefault()

    override fun select(uri: URI): List<Proxy> =
        // 只给代理这一条路：连不上代理时不能悄悄改成直接连
        routes.proxyFor(uri.toURL())?.let { listOf(it.toJavaProxy()) } ?: system?.select(uri) ?: listOf(Proxy.NO_PROXY)

    override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) {
        if (routes.proxyFor(uri.toURL()) == null) system?.connectFailed(uri, address, failure)
    }
}

private class ServerProxyAuthenticator(private val routes: ServerRoutes) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        // 已经带着还回 407，是用户名或密码不对
        if (response.request.header(PROXY_AUTHORIZATION) != null) return null
        val proxy = routes.proxyFor(response.request.url.toUrl())?.takeIf { it.type == ProxyType.HTTP && it.user.isNotEmpty() } ?: return null
        return response.request.newBuilder().header(PROXY_AUTHORIZATION, Credentials.basic(proxy.user, proxy.password, Charsets.UTF_8)).build()
    }

    private companion object {
        const val PROXY_AUTHORIZATION = "Proxy-Authorization"
    }
}

/** 换了代理以后，不再用原来建好的连接：OkHttp 只按服务器的地址认连接，一直有请求的话会一直用下去。 */
private class ProxyChanges(private val routes: ServerRoutes, private val pool: ConnectionPool) : Interceptor {
    private class Used(val proxy: ServerProxy?)

    private val used = ConcurrentHashMap<String, Used>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val proxy = routes.proxyFor(url.toUrl())
        val before = used.put("${url.scheme}://${url.host}:${url.port}", Used(proxy))
        if (before != null && before.proxy != proxy) pool.evictAll()
        return chain.proceed(chain.request())
    }
}
