package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.isSameServer
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/** 请求媒体服务器用的客户端：证书按 [tls] 校验，跟随重定向时登录令牌只发给服务器自己。 */
fun OkHttpClient.Builder.forServer(tls: ServerTls): OkHttpClient.Builder =
    sslSocketFactory(tls.socketFactory, tls.trustManager)
        .hostnameVerifier(tls.hostnameVerifier)
        .addNetworkInterceptor(ServerRedirects)

/** 同上，用来建 WebSocket：OkHttp 建 WebSocket 时不经过网络拦截器，重定向由 [SameServerRedirects] 跟。 */
fun OkHttpClient.Builder.forServerSocket(tls: ServerTls): OkHttpClient.Builder =
    sslSocketFactory(tls.socketFactory, tls.trustManager)
        .hostnameVerifier(tls.hostnameVerifier)
        .followRedirects(false)
        .addInterceptor(SameServerRedirects)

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
 */
internal object ServerRedirects : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.call().request()
        val request = chain.request()
        val onServer = isSameServer(original.url, request.url)
        val response = if (request.url == original.url) {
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
        return if (changes && response.redirectsWithin(original.url)) response.keepingMethod() else response
    }

    private fun Response.redirectsWithin(server: HttpUrl): Boolean {
        val target = header("Location")?.let { request.url.resolve(it) } ?: return false
        return isSameServer(server, target)
    }

    private fun Response.keepingMethod(): Response = when (code) {
        301 -> newBuilder().code(308).build()
        302 -> newBuilder().code(307).build()
        else -> this
    }
}

/** 只跟着跳到同一台服务器的地址，请求头不变；跳到别处的回应原样返回，WebSocket 就建不起来。 */
internal object SameServerRedirects : Interceptor {
    private const val MAX_REDIRECTS = 5

    override fun intercept(chain: Interceptor.Chain): Response {
        val server = chain.request().url
        var response = chain.proceed(chain.request())
        repeat(MAX_REDIRECTS) {
            if (!response.isRedirect) return response
            val target = response.header("Location")?.let { response.request.url.resolve(it) } ?: return response
            if (!isSameServer(server, target)) return response
            response.close()
            response = chain.proceed(chain.request().newBuilder().url(target).build())
        }
        return response
    }
}
