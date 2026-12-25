package io.github.gladtbam.koi.core.model

import java.net.IDN
import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * 发往服务器的请求该带哪些自定义请求头（[ServerHeader]）。所有请求服务器的地方每连接一次都来问，
 * 不自己决定：OkHttp 的在 server:common 的拦截器里，系统的 HttpURLConnection 在 [openServerConnection] 里。
 */
fun interface ServerHeaders {

    /**
     * 发给 [server] 的请求现在要连 [current]：第一次就是它自己，之后是重定向到的地址。
     * 不该带的（别的主机、没填过请求头的服务器）返回空的。
     */
    fun headersFor(server: URL, current: URL): List<ServerHeader>
}

/** 一台服务器：它的所有地址，和发给它的请求头。没填请求头的服务器也算一条，免得把同一个主机上另一台服务器的带给它。 */
class HeaderRoute(private val addresses: List<URL>, val headers: List<ServerHeader>) {

    /** 填了 HTTPS 地址的服务器，请求头不在 HTTP 地址上明着传：那多半是局域网里的地址，不经过代理，也可能碰上别的设备。 */
    val httpsOnly: Boolean = addresses.any { it.isHttps }

    /** [url] 在哪个地址下面，返回那个地址的路径有多长；都不是时返回 null。 */
    internal fun match(url: URL): Int? = addresses.filter { it.isBaseOf(url) }.maxOfOrNull { it.basePath.length }

    /** [url] 和其中一个地址是同一台服务器，见 [isSameServer]。 */
    fun isServer(url: URL): Boolean = addresses.any { isSameServer(it, url) }

    internal fun headersTo(url: URL): List<ServerHeader> = if (httpsOnly && !url.isHttps) emptyList() else headers

    private val URL.isHttps: Boolean get() = protocol.equals("https", ignoreCase = true)

    private val URL.basePath: String get() = path.trimEnd('/')

    private fun URL.isBaseOf(url: URL): Boolean =
        protocol.equals(url.protocol, ignoreCase = true) && isSameServer(this, url) &&
            (url.path == basePath || url.path.startsWith("$basePath/"))
}

/**
 * [known] 是保存着的服务器，[connecting] 是正在添加、登录的那一台。
 *
 * 和登录令牌用同一条规则（[isSameServer]）：只发给服务器自己，跳到别的主机、别的端口，或者从 https 退回 http 都不带。
 */
class HeaderRoutes(private val known: List<HeaderRoute>, private val connecting: HeaderRoute? = null) : ServerHeaders {

    override fun headersFor(server: URL, current: URL): List<ServerHeader> {
        if (!isSameServer(server, current)) return emptyList()
        // 同一个主机上可能有几台服务器：跳到了另一台上时，只带那一台自己的
        val route = owner(current) ?: owner(server) ?: connecting?.takeIf { it.isServer(server) }
        return route?.headersTo(current).orEmpty()
    }

    /** 一个主机上按路径分给几台服务器时，取路径最长的；一样长时，正在登录的刚填，比保存着的新。 */
    private fun owner(url: URL): HeaderRoute? =
        (listOfNotNull(connecting) + known).filter { it.match(url) != null }.maxByOrNull { it.match(url) ?: 0 }
}

/** 用户输入的或者保存着的服务器地址；没写协议时按 [defaultScheme]。写得不对时返回 null。 */
fun serverUrl(address: String, defaultScheme: String = "https"): URL? {
    val trimmed = address.trim()
    return try {
        val text = if ("://" in trimmed) trimmed else "$defaultScheme://$trimmed"
        val url = URI(text).toURL()
        when {
            url.host.isEmpty() -> null
            url.host.all { it.code < 128 } -> url
            // 域名里的中文等字符，请求时会换成 ASCII 的写法，这里也换，才对得上
            else -> URI(text.replaceFirst(url.host, IDN.toASCII(url.host))).toURL()
        }
    } catch (_: URISyntaxException) {
        null
    } catch (_: MalformedURLException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
