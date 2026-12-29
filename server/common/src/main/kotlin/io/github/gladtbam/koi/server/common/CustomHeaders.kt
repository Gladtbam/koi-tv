package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerRoutes
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * 给发往服务器的请求加上用户填的请求头。是网络拦截器：每跳转一次都重新问一次 [routes]，
 * 加上的只在这一跳里，不会跟着重定向带到别处，也不会留在应用看到的请求里。
 */
internal class CustomHeaders(private val routes: ServerRoutes) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val server = chain.call().request().url
        val request = chain.request()
        return chain.proceed(request.with(routes.headersFor(server.toUrl(), request.url.toUrl())))
            .withoutProxyChallenge()
    }
}

/** 加上 [headers]；请求里已经有的（登录令牌等）不动。 */
internal fun Request.with(headers: List<ServerHeader>): Request {
    val added = headers.filter { header(it.name) == null }
    if (added.isEmpty()) return this
    return newBuilder().apply { added.forEach { header(it.name, it.value) } }.build()
}

/**
 * 服务器前面的代理要求登录时也回 401，会被当成令牌失效而退出账号，所以换成 403。
 * 代理会在 WWW-Authenticate 里写明用哪种方式登录；Jellyfin 和 Emby 自己不用这几种，浏览器遇到会弹出登录框。
 */
internal fun Response.withoutProxyChallenge(): Response {
    if (code != HTTP_UNAUTHORIZED) return this
    val fromProxy = headers("WWW-Authenticate").any { it.trim().substringBefore(' ').lowercase() in PROXY_SCHEMES }
    return if (fromProxy) newBuilder().code(HTTP_FORBIDDEN).build() else this
}

private val PROXY_SCHEMES = setOf("basic", "digest", "negotiate", "ntlm", "bearer")
