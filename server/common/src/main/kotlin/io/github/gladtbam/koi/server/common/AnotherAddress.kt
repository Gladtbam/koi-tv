package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.GATEWAY_FAILURES
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.io.IOException
import java.net.URL
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * 服务器填了几个地址、正在用的断了时，换一个再发一次，见 [ServerRoutes.findAnother]。已经换过的直接发到现在用的那个。
 * 排在最前面：请求头、代理都按实际要连的地址决定，见 [serverUrl]。
 *
 * 读服务器的公开信息（[PUBLIC_INFO]）就是为了看某个地址上是不是它，不换。
 */
internal class AnotherAddress(private val routes: ServerRoutes) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.endsWith(PUBLIC_INFO, ignoreCase = true)) return chain.proceed(request)
        val first = routes.inUse(request.url.toUrl())
        val response = try {
            chain.proceed(request.at(first))
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
            val another = routes.findAnother(first) ?: throw e
            return chain.proceed(request.at(another))
        }
        if (response.code !in GATEWAY_FAILURES) return response
        val another = routes.findAnother(first) ?: return response
        response.close()
        return chain.proceed(request.at(another))
    }

    private fun Request.at(address: URL): Request {
        val target = address.toString().toHttpUrlOrNull() ?: return this
        if (target == url) return this
        return newBuilder().url(target).tag(Moved::class.java, Moved(target)).build()
    }
}

/** 请求换到了 [url]。跟着重定向走时也带着。 */
private class Moved(val url: HttpUrl)

/** 这个请求发给服务器的哪个地址。跟着重定向走时 `chain.request()` 是跳到的地方，这里还是服务器的。 */
internal fun Interceptor.Chain.serverUrl(): HttpUrl = request().tag(Moved::class.java)?.url ?: call().request().url

/** 谁都能读的服务器信息，两种服务器一样。 */
const val PUBLIC_INFO = "/System/Info/Public"
