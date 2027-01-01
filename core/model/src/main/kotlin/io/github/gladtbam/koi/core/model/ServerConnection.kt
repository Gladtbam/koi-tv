package io.github.gladtbam.koi.core.model

import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * 请求从 [from] 跳到 [to] 后，还是不是发给同一台服务器：地址没变，或者只是同一个主机从 http 换成了 https
 * （端口也常常跟着变）。登录令牌只能发给服务器自己：媒体服务器前面常有把视频转到网盘、CDN 的代理，
 * 跳过去还带着令牌，等于把账号交给了别人。从 https 退回 http 也不算，令牌会明着传。
 */
fun isSameServer(from: URL, to: URL): Boolean =
    isSameServer(from.protocol, from.host, from.effectivePort, to.protocol, to.host, to.effectivePort)

fun isSameServer(
    fromScheme: String,
    fromHost: String,
    fromPort: Int,
    toScheme: String,
    toHost: String,
    toPort: Int,
): Boolean {
    if (!fromHost.equals(toHost, ignoreCase = true)) return false
    val upgraded = fromScheme.equals("http", ignoreCase = true) && toScheme.equals("https", ignoreCase = true)
    return upgraded || (fromScheme.equals(toScheme, ignoreCase = true) && fromPort == toPort)
}

private val URL.effectivePort: Int get() = if (port >= 0) port else defaultPort

/** [connection] 已经收到响应头。[onServer] 为 false 时，回应来自服务器跳转去的别的主机。 */
class ServerConnection(val connection: HttpURLConnection, val onServer: Boolean)

/**
 * 用 GET 请求服务器上的 [url]，收到响应头后返回。自己跟随重定向，http 和 https 之间也跟：
 * [credentials] 是登录请求头，只发给 [server] 这台服务器自己，见 [isSameServer]；系统的 HttpURLConnection
 * 跟随重定向时只会去掉 Authorization，Emby 的令牌请求头照样带过去。[routes] 给出用户给服务器填的请求头，每跳一次重新问；
 * 填了代理时，跳到别的主机也走它：直接连不上服务器的，多半也连不上它转去的地方。
 *
 * [url] 本身也可能不在服务器上：HLS 的播放列表被转到别的主机后，里面的分段地址就是那台主机的。
 * 每次连接前调 [setUp] 设超时和其他请求头。
 *
 * 连不上时，服务器还有别的地址能用就换过去再来一次，见 [ServerRoutes.findAnother]。要测的就是这个地址时 [exactly] 为 true，不换；
 * 自己断开、已经不要了时 [wanted] 返回 false，也不去找。
 */
fun openServerConnection(
    url: URL,
    credentials: Map<String, String>,
    routes: ServerRoutes,
    server: URL = url,
    exactly: Boolean = false,
    wanted: () -> Boolean = { true },
    setUp: (HttpURLConnection) -> Unit,
): ServerConnection {
    if (exactly) return openAt(url, credentials, routes, server, setUp)
    val first = routes.inUse(url)
    val result = try {
        openAt(first, credentials, routes, routes.inUse(server), setUp)
    } catch (e: IOException) {
        // 读的那边自己停下来了，不是连不上；等超时了也是这一类异常
        val stopped = e is InterruptedIOException && e !is SocketTimeoutException
        if (stopped || !wanted()) throw e
        val another = routes.findAnother(first) ?: throw e
        return openAt(another, credentials, routes, routes.inUse(server), setUp)
    }
    if (result.connection.responseCode !in GATEWAY_FAILURES) return result
    val another = routes.findAnother(first) ?: return result
    result.connection.disconnect()
    return openAt(another, credentials, routes, routes.inUse(server), setUp)
}

private fun openAt(
    url: URL,
    credentials: Map<String, String>,
    routes: ServerRoutes,
    server: URL,
    setUp: (HttpURLConnection) -> Unit,
): ServerConnection {
    var current = url
    val proxy = routes.proxyFor(server)?.toJavaProxy()
    repeat(MAX_REDIRECTS + 1) {
        val connection = routes.open(current, proxy)
        setUp(connection)
        connection.instanceFollowRedirects = false
        val onServer = isSameServer(server, current)
        if (onServer) credentials.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        for (header in routes.headersFor(server, current)) {
            // Koi 自己的登录请求头优先
            if (credentials.keys.none {
                    it.equals(header.name, ignoreCase = true)
                }
            ) {
                connection.setRequestProperty(header.name, header.value)
            }
        }
        try {
            if (connection.responseCode !in REDIRECT_CODES) return ServerConnection(connection, onServer)
            // 异常信息里不写地址：可能进日志和错误报告
            val location = connection.getHeaderField("Location") ?: throw IOException("重定向没有给出地址")
            current = URL(current, location)
        } catch (e: IOException) {
            connection.disconnect()
            throw e
        }
        connection.disconnect()
        if (current.protocol != "http" && current.protocol != "https") throw IOException("重定向到了 ${current.protocol} 地址")
    }
    throw IOException("重定向次数太多")
}

private const val MAX_REDIRECTS = 20

/** 前面的反向代理还在，但它连不上服务器了；52x 是 Cloudflare 用的。503 不算：多半是服务器自己正在启动。 */
val GATEWAY_FAILURES: Set<Int> = setOf(502, 504) + (520..530)

/** 300 也算：有的服务器用它给出另一个地址，Media3 也照着跳。 */
private val REDIRECT_CODES = setOf(300, 301, 302, 303, 307, 308)
