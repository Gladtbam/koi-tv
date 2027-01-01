package io.github.gladtbam.koi.core.model

import java.net.IDN
import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * 怎么连服务器：请求该带哪些自定义请求头（[ServerHeader]），走不走代理（[ServerProxy]）。所有请求服务器的地方每连接一次都来问，
 * 不自己决定：OkHttp 的在 server:common 的 forServer 里，系统的 HttpURLConnection 在 [openServerConnection] 里。
 * 域名怎么解析也在这里，见 [Connections]；正在用的地址断了时换到哪一个也在这里，见 [findAnother]。
 */
fun interface ServerRoutes : Connections {

    /**
     * 发给 [server] 的请求现在要连 [current]：第一次就是它自己，之后是重定向到的地址。
     * 不该带的（别的主机、没填过请求头的服务器）返回空的。
     */
    fun headersFor(server: URL, current: URL): List<ServerHeader>

    /** 连接 [server] 要经过的代理；直接连时为 null。 */
    fun proxyFor(server: URL): ServerProxy? = null

    /**
     * 本来要连 [url]，现在实际该连哪里。它的服务器填了几个地址、这个已经断了而换成了别的时，是换过去以后的，否则就是它自己。
     * 已经打开的页面、正在播放的视频手里还是旧地址，所以每次连接前都要问。
     */
    fun inUse(url: URL): URL = url

    /**
     * 连不上 [url]。它的服务器还填了别的地址、有一个能用时，返回换过去以后的，没有时返回 null。
     * 会等几秒，不在主线程上调用。
     */
    fun findAnother(url: URL): URL? = null

    /**
     * [url] 在 [server] 那台服务器的另一个地址上时，返回那个地址，否则还是 [server]。换过地址以后，
     * HLS 播放列表里的分段可能还在之前那个地址上，也要带令牌。
     */
    fun addressFor(url: URL, server: URL): URL = server

    /** 用着的所有代理，回答它们的登录要求时用，见 [ProxyLogins]。 */
    val proxies: List<ServerProxy> get() = emptyList()
}

/** 连的不是用户的服务器：不带请求头、不走代理，域名照 [connections] 解析。 */
class PlainRoutes(private val connections: Connections) :
    ServerRoutes,
    Connections by connections {
    override fun headersFor(server: URL, current: URL): List<ServerHeader> = emptyList()
}

/** 一台服务器：它的所有地址，发给它的请求头和连接它用的代理。都没填的服务器也算一条，免得把同一个主机上另一台服务器的带给它。 */
class ServerRoute(private val addresses: List<URL>, val headers: List<ServerHeader>, val proxy: ServerProxy? = null) {

    /** 填了 HTTPS 地址的服务器，请求头不在 HTTP 地址上明着传：那多半是局域网里的地址，不经过代理，也可能碰上别的设备。 */
    val httpsOnly: Boolean = addresses.any { it.isHttps }

    /** [url] 在哪个地址下面，返回那个地址的路径有多长；都不是时返回 null。 */
    internal fun match(url: URL): Int? = addresses.filter { it.isBaseOf(url) }.maxOfOrNull { it.basePath.length }

    /** [url] 和其中一个地址是同一台服务器，见 [isSameServer]。 */
    fun isServer(url: URL): Boolean = addresses.any { isSameServer(it, url) }

    /** [url] 的协议、主机和端口和其中一个地址都一样。 */
    internal fun isAt(url: URL): Boolean =
        addresses.any { it.protocol.equals(url.protocol, ignoreCase = true) && isSameServer(it, url) }

    /** 没写端口的地址，连接时还会同时试默认端口上的，见 [defaultServerPort]：[url] 是那样的一个。 */
    internal fun isDefaultPortOf(url: URL): Boolean = addresses.any {
        it.port < 0 && it.protocol.equals(url.protocol, ignoreCase = true) && it.host.equals(
            url.host,
            ignoreCase = true,
        ) &&
            url.port == defaultServerPort(url.protocol)
    }

    /** 用户填了代理、另外还有别处的地址时，局域网地址是在家里直接连的，不走代理；只有局域网地址时，就是要通过代理才到得了。 */
    fun proxyTo(url: URL): ServerProxy? =
        proxy?.takeUnless { url.isLocal && addresses.any { address -> !address.isLocal } }

    /** [url] 在哪个地址上，协议、端口也一样；几个都是时取路径最长的。 */
    fun addressOf(url: URL): URL? = addresses.filter { it.isExactBaseOf(url) }.maxByOrNull { it.basePath.length }

    /** 加上一个还没有存下的地址。 */
    fun withAddress(url: URL) = ServerRoute(addresses + url, headers, proxy)

    internal fun headersTo(url: URL): List<ServerHeader> = if (httpsOnly && !url.isHttps) emptyList() else headers

    private val URL.isHttps: Boolean get() = protocol.equals("https", ignoreCase = true)
}

private val URL.basePath: String get() = path.trimEnd('/')

/** [url] 在这个地址下面。 */
fun URL.isBaseOf(url: URL): Boolean = protocol.equals(url.protocol, ignoreCase = true) && isSameServer(this, url) &&
    (url.path == basePath || url.path.startsWith("$basePath/"))

/** 同 [isBaseOf]，但协议和端口要完全一样：一个主机上可能有几台服务器。 */
fun URL.isExactBaseOf(url: URL): Boolean = isBaseOf(url) && protocol.equals(url.protocol, ignoreCase = true) &&
    (if (port >= 0) port else defaultPort) == (if (url.port >= 0) url.port else url.defaultPort)

/** [this] 在服务器的地址 [from] 下面时，换成另一个地址 [to] 下面同样的位置；不在时返回 null。 */
fun URL.movedTo(from: URL, to: URL): URL? {
    if (!from.isBaseOf(this)) return null
    return URL(to.protocol, to.host, to.port, to.path.trimEnd('/') + file.substring(from.path.trimEnd('/').length))
}

/** 正在添加、登录的服务器用的代理。还不知道实际的协议和端口，几种都会试，所以只按主机认。 */
class ConnectingProxy(private val host: String, val proxy: ServerProxy) {
    fun isFor(url: URL): Boolean = url.host.equals(host, ignoreCase = true)
}

/**
 * [known] 是保存着的服务器，[connecting] 和 [connectingProxy] 是正在添加、登录的那一台的。
 *
 * 和登录令牌用同一条规则（[isSameServer]）：只发给服务器自己，跳到别的主机、别的端口，或者从 https 退回 http 都不带。
 */
class KnownServerRoutes(
    private val known: List<ServerRoute>,
    private val connecting: ServerRoute? = null,
    private val connectingProxy: ConnectingProxy? = null,
) : ServerRoutes {

    override fun headersFor(server: URL, current: URL): List<ServerHeader> {
        if (!isSameServer(server, current)) return emptyList()
        // 同一个主机上可能有几台服务器：跳到了另一台上时，只带那一台自己的
        val route = owner(current) ?: owner(server) ?: connecting?.takeIf { it.isServer(server) }
        return route?.headersTo(current).orEmpty()
    }

    /**
     * 只按协议、主机和端口认，不看路径。同一个主机上的几台服务器各有各的端口：地址正好对得上的优先，它没填代理就是直接连，
     * 不用旁边那台的。
     */
    override fun proxyFor(server: URL): ServerProxy? {
        connectingProxy?.takeIf { it.isFor(server) }?.let { return it.proxy }
        val routes = known.filter { it.isAt(server) }
            .ifEmpty { known.filter { it.isServer(server) } }
            .ifEmpty { known.filter { it.isDefaultPortOf(server) } }
        return routes.firstNotNullOfOrNull { it.proxyTo(server) }
    }

    override val proxies: List<ServerProxy> = listOfNotNull(connectingProxy?.proxy) + known.mapNotNull { it.proxy }

    /** 一个主机上按路径分给几台服务器时，取路径最长的；一样长时，正在登录的刚填，比保存着的新。 */
    private fun owner(url: URL): ServerRoute? =
        (listOfNotNull(connecting) + known).filter { it.match(url) != null }.maxByOrNull { it.match(url) ?: 0 }
}

/** Jellyfin 和 Emby 默认用的端口，HTTP 是 8096，HTTPS 是 8920。 */
fun defaultServerPort(scheme: String): Int? = when (scheme.lowercase()) {
    "http" -> 8096
    "https" -> 8920
    else -> null
}

/** 局域网里的地址。只看写法，不解析域名：在请求的线程上每次都要问。 */
internal val URL.isLocal: Boolean
    get() {
        val name = host.removeSurrounding("[", "]").lowercase()
        return when {
            ':' in name -> name == "::1" || LOCAL_IPV6.containsMatchIn(name)
            name.isNotEmpty() && name.all { it.isDigit() || it == '.' } -> LOCAL_IPV4.containsMatchIn(name)
            else -> isLocalName(name)
        }
    }

/** [address] 的主机是局域网里的，见 [isLocal]。写得不对的不算。 */
fun hasLocalHost(address: String): Boolean = serverUrl(address)?.isLocal == true

/** 只在局域网里有的主机名，如 nas、nas.local。IP 地址不算。 */
fun isLocalName(host: String): Boolean =
    ':' !in host && ('.' !in host || LOCAL_SUFFIXES.any { host.endsWith(it, ignoreCase = true) })

private val LOCAL_IPV4 = Regex("^(10|127|192\\.168|169\\.254|172\\.(1[6-9]|2[0-9]|3[01]))\\.")
private val LOCAL_IPV6 = Regex("^(fe[89ab][0-9a-f]|f[cd][0-9a-f]{2}):")
private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa")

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

/** 用户填的是 [entered]，连上时却被转到了 [reached]，而且换了主机。只补上协议、端口和路径的不算。 */
fun isOnAnotherHost(entered: String, reached: String): Boolean =
    serverUrl(entered)?.host?.lowercase() != serverUrl(reached)?.host?.lowercase()

/** 从 https 的 [from] 换到了不加密的 [to]。 */
fun losesEncryption(from: String, to: String): Boolean =
    from.startsWith("https:", ignoreCase = true) && !to.startsWith("https:", ignoreCase = true)
