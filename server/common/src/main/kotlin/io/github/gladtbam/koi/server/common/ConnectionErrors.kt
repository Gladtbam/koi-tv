package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ServerError
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException

/** 经过用户填的代理时没有连上，见 [throughProxy]。 */
internal class ProxyFailedException(cause: IOException) : IOException("Not connected through the proxy", cause)

/** 请求没有得到回应时，从异常里看出原因。证书的问题不在这里，见 [ServerError.SECURE_CONNECTION_FAILED]。 */
fun IOException.toConnectionError(): ServerError {
    val all = withCauses()
    fun mentions(vararg texts: String) =
        all.any { e -> texts.any { e.message.orEmpty().contains(it, ignoreCase = true) } }
    return when {
        all.any { it is ProxyFailedException } -> ServerError.PROXY_FAILED
        all.any { it is UnknownHostException } -> ServerError.HOST_NOT_FOUND
        mentions("ECONNREFUSED", "Connection refused") -> ServerError.CONNECTION_REFUSED
        // 局域网里那台设备没开机时不会等到超时，系统很快就说没有这台设备
        all.any { it is InterruptedIOException } || mentions("EHOSTUNREACH", "No route to host", "ETIMEDOUT") ->
            ServerError.NO_RESPONSE
        else -> ServerError.UNREACHABLE
    }
}

/**
 * 域名有几个 IP 地址时，OkHttp 只抛出第一个的异常，其余的附在上面：第一个多半是电视用不了的 IPv6，
 * 真正的原因在后面，所以都要看。
 */
private fun Throwable.withCauses(): Set<Throwable> {
    val seen = LinkedHashSet<Throwable>()
    fun add(e: Throwable) {
        if (seen.size >= MAX_CAUSES || !seen.add(e)) return
        e.cause?.let(::add)
        e.suppressed.forEach(::add)
    }
    add(this)
    return seen
}

/** 经过代理时，没连上就算代理的问题；连上以后断开、证书不对和取消照旧。 */
internal inline fun <T> throughProxy(block: () -> T): T = try {
    block()
} catch (e: IOException) {
    throw if (e.isBeforeConnected()) ProxyFailedException(e) else e
}

/** 异常类型分不出是在连接还是在读回应，只能看写了什么：系统、OkHttp 和 SOCKS 各有各的写法。 */
private fun IOException.isBeforeConnected(): Boolean = withCauses().any { e ->
    e is UnknownHostException || BEFORE_CONNECTED.any { e.message.orEmpty().contains(it, ignoreCase = true) }
}

private val BEFORE_CONNECTED = listOf(
    // 系统和 OkHttp：连不上代理
    "failed to connect",
    "connect timed out",
    "Connection refused",
    "No route to host",
    // OkHttp：代理要登录，或者不肯接通
    "response code for CONNECT",
    "authenticate with proxy",
    "tunnel connections",
    // SOCKS5：登录不对、接不通
    "SOCKS",
)

private const val MAX_CAUSES = 30
