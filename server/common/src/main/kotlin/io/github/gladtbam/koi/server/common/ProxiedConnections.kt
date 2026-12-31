package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.io.IOException
import java.net.Proxy
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * 用户给服务器填了代理时经过它连接，跳转到别的主机时也走它，和 openServerConnection 一样。没填的照旧：系统设了代理就用系统的。
 * SOCKS5 的登录见 core:model 的 ProxyLogins。
 */
internal fun OkHttpClient.Builder.through(routes: ServerRoutes): OkHttpClient.Builder =
    addInterceptor(ServerProxySelection(routes)).addNetworkInterceptor(ProxyLoginGuard)

/**
 * 每个请求各自定下用哪个代理。OkHttp 按代理和它的登录信息区分连接，换了代理以后不会再用原来建好的，
 * 连不上代理时也不会改成直接连。
 */
private class ServerProxySelection(private val routes: ServerRoutes) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val proxy = routes.proxyFor(chain.request().url.toUrl()) ?: return chain.proceed(chain.request())
        val response = throughProxy {
            // 要解析的只有代理自己的域名，由系统解析，和 KoiConnections 一样
            chain.withProxy(proxy.toJavaProxy())
                .withProxyAuthenticator(ProxyLogin(proxy))
                .withDns(Dns.SYSTEM)
                .proceed(chain.request())
        }
        // 去 https 时代理不肯接通，OkHttp 自己就报错；去 http 时代理的回答和服务器的混在一起，要自己认出来
        if (proxy.type != ProxyType.HTTP || response.request.isHttps || response.code !in PROXY_ERRORS) return response
        response.close()
        throw ProxyFailedException(IOException("Response code ${response.code} from the proxy"))
    }
}

/** 用 [proxy] 的用户名和密码回答它的登录要求。是 data class：OkHttp 比较它来决定能不能共用连接。 */
private data class ProxyLogin(private val proxy: ServerProxy) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        // 已经带着还回 407，是用户名或密码不对
        if (response.request.header(PROXY_AUTHORIZATION) != null) return null
        if (proxy.type != ProxyType.HTTP || proxy.user.isEmpty()) return null
        return response.request.newBuilder().header(
            PROXY_AUTHORIZATION,
            Credentials.basic(proxy.user, proxy.password, Charsets.UTF_8),
        ).build()
    }
}

/** 代理的密码只发给代理：登录过以后跟着重定向换到 https 时，请求是在隧道里直接发给对方的，OkHttp 还会带着它。 */
private object ProxyLoginGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val sentToProxy = !request.isHttps && chain.connection()?.route()?.proxy?.type() == Proxy.Type.HTTP
        if (sentToProxy || request.header(PROXY_AUTHORIZATION) == null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().removeHeader(PROXY_AUTHORIZATION).build())
    }
}

/** 要登录，或者说自己连不上服务器。503 不算：多半是服务器自己正在启动。 */
private val PROXY_ERRORS = setOf(407, 502, 504)

private const val PROXY_AUTHORIZATION = "Proxy-Authorization"
