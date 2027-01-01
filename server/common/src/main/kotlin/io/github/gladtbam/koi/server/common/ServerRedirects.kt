package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.isSameServer
import java.io.IOException
import java.net.InetAddress
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * 请求媒体服务器用的客户端：证书按 [tls] 校验，跟随重定向时登录令牌只发给服务器自己，
 * 用户给服务器填的请求头（[routes]）也一样，见 [CustomHeaders]；填了代理的走代理，见 [through]；
 * 指定了加密 DNS 时按它解析域名，见 [KoiConnections]；正在用的地址断了时换一个，见 [AnotherAddress]。
 */
fun OkHttpClient.Builder.forServer(tls: ServerTls, routes: ServerRoutes): OkHttpClient.Builder =
    sslSocketFactory(tls.socketFactory, tls.trustManager)
        .hostnameVerifier(tls.hostnameVerifier)
        .dns(RouteDns(routes))
        .addInterceptor(AnotherAddress(routes))
        .through(routes)
        .addNetworkInterceptor(ServerRedirects)
        .addNetworkInterceptor(CustomHeaders(routes))

/** 同上，用来建 WebSocket：OkHttp 建 WebSocket 时不经过网络拦截器，重定向由 [SameServerRedirects] 跟。 */
fun OkHttpClient.Builder.forServerSocket(tls: ServerTls, routes: ServerRoutes): OkHttpClient.Builder =
    sslSocketFactory(tls.socketFactory, tls.trustManager)
        .hostnameVerifier(tls.hostnameVerifier)
        .dns(RouteDns(routes))
        .addInterceptor(AnotherAddress(routes))
        .through(routes)
        .followRedirects(false)
        .addInterceptor(SameServerRedirects(routes))

private class RouteDns(private val routes: ServerRoutes) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = routes.lookup(hostname)
}

/** 放着登录令牌的请求头。 */
private val CREDENTIAL_HEADERS = listOf("Authorization", "X-Emby-Authorization", "X-Emby-Token")

private fun isSameServer(from: HttpUrl, to: HttpUrl): Boolean =
    isSameServer(from.scheme, from.host, from.port, to.scheme, to.host, to.port)

/**
 * OkHttp 跟随重定向时只认得 Authorization：换了主机、端口或协议就去掉它，Emby 的令牌请求头照样带过去。
 * 这里改成按是不是同一台服务器决定（见 [isSameServer]）：
 *
 * - 跳到别的主机：令牌都不带。它返回 401 时抛 [IOException]，不能当成服务器上的令牌失效，那样会退出账号。
 * - 服务器自己从 http 跳到 https：令牌照样带。GET 以外的请求遇到 301、302 时 OkHttp 会改成 GET，
 *   换成意思相同、但保留原请求的 308、307。
 * - GET 以外的请求被转到别的主机时抛 [IOException]：OkHttp 会改成 GET 去取那边的网页，拿到代理的登录页也当作成功，
 *   播放进度、收藏和删除其实都没有送到。
 */
internal object ServerRedirects : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.call().request()
        val server = chain.serverUrl()
        val request = chain.request()
        val onServer = isSameServer(server, request.url)
        val response = if (request.url == server) {
            chain.proceed(request)
        } else {
            val headers = request.newBuilder()
            for (name in CREDENTIAL_HEADERS) {
                headers.removeHeader(name)
                if (onServer) original.header(name)?.let { headers.header(name, it) }
            }
            chain.proceed(headers.build())
        }
        if (!onServer && response.code == HTTP_UNAUTHORIZED) {
            response.close()
            throw IOException("HTTP 401 from the redirect target")
        }
        // 删除（取消收藏、标记没看过）常常没有内容，也要保留
        val changes = request.method != "GET" && request.method != "HEAD"
        if (!changes || !response.isRedirect) return response
        val target = response.header("Location")?.let { request.url.resolve(it) } ?: return response
        if (!isSameServer(server, target)) {
            response.close()
            throw IOException("Redirected away from the server")
        }
        return response.keepingMethod()
    }

    private fun Response.keepingMethod(): Response = when (code) {
        301 -> newBuilder().code(308).build()
        302 -> newBuilder().code(307).build()
        else -> this
    }
}

/** 只跟着跳到同一台服务器的地址，请求头不变；跳到别处的回应原样返回，WebSocket 就建不起来。 */
internal class SameServerRedirects(private val routes: ServerRoutes) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val server = chain.request().url
        var target = server
        repeat(MAX_REDIRECTS) {
            val response = chain.connect(server, target)
            if (!response.isRedirect) return response
            val next = response.header("Location")?.let { response.request.url.resolve(it) } ?: return response
            if (!isSameServer(server, next)) return response
            response.close()
            target = next
        }
        return chain.connect(server, target)
    }

    private fun Interceptor.Chain.connect(server: HttpUrl, target: HttpUrl): Response {
        val request = request().newBuilder().url(target).build()
        return proceed(request.with(routes.headersFor(server.toUrl(), target.toUrl()))).withoutProxyChallenge()
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}
