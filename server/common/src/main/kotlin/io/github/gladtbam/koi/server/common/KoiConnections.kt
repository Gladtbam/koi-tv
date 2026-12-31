package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.DnsCheck
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.isLocalName
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.dnsoverhttps.DnsOverHttps

/**
 * 用户填了加密 DNS（[address]）时按它解析域名，没填时都用系统的。
 *
 * 系统的 HttpURLConnection 换不了 DNS，填了以后换成 [OkHttpConnection]。走代理的照旧：域名由代理解析。
 */
class KoiConnections(tls: ServerTls, private val address: () -> String?) : Connections {
    private val dns = KoiDns(address)

    /** 和系统的一样用 HTTP/1.1：多连接加载要的是几个连接，HTTP/2 会合成一个。 */
    private val client by lazy {
        OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, tls.trustManager)
            .hostnameVerifier(tls.hostnameVerifier)
            .protocols(listOf(Protocol.HTTP_1_1))
            .dns(dns)
            .build()
    }

    override fun lookup(host: String): List<InetAddress> = dns.lookup(host)

    override fun open(url: URL, proxy: Proxy?): HttpURLConnection =
        if (address() == null || proxy != null) super.open(url, proxy) else OkHttpConnection(url, client)
}

/** 用一个一定有的域名试。 */
object DnsOverHttpsCheck : DnsCheck {
    override suspend fun works(address: String): Boolean = withContext(Dispatchers.IO) {
        try {
            dnsOverHttps(address).lookup("example.com").isNotEmpty()
        } catch (_: IOException) {
            false
        }
    }
}

/**
 * 局域网里的名字只有电视用的 DNS 知道，一直问系统。加密 DNS 查不到的也再问一次系统：家里的路由器可能另外给了域名。
 * 加密 DNS 自己连不上时先用系统的，过一会儿再试它，免得每次都等。
 *
 * OkHttp 不替加密 DNS 缓存结果，这里记几分钟。
 */
internal class KoiDns(
    private val address: () -> String?,
    private val system: Dns = Dns.SYSTEM,
    private val connect: (address: String) -> Dns = ::dnsOverHttps,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) : Dns {
    private class Answer(val addresses: List<InetAddress>, val atMillis: Long)

    /** 现在填的加密 DNS，换了地址就换一个。 */
    private inner class Server(val address: String) {
        private val dns = connect(address)
        private val answers = ConcurrentHashMap<String, Answer>()

        @Volatile
        private var pausedUntil = Long.MIN_VALUE

        fun lookup(host: String): List<InetAddress> {
            val known = answers[host]
            val now = nowMillis()
            if (known != null && now - known.atMillis < KEEP_MILLIS) return known.addresses
            if (now < pausedUntil) return known?.addresses ?: system.lookup(host)
            try {
                return dns.lookup(host).also { answers[host] = Answer(it, now) }
            } catch (e: UnknownHostException) {
                // 没有原因的是它回答了、没有这个域名
                if (e.cause != null) {
                    pausedUntil = nowMillis() + PAUSE_MILLIS
                    if (known != null) return known.addresses
                }
                return system.lookup(host)
            }
        }
    }

    @Volatile
    private var server: Server? = null

    override fun lookup(hostname: String): List<InetAddress> {
        val address = address()
        if (address == null || isLocalName(hostname)) return system.lookup(hostname)
        val current = server?.takeIf { it.address == address } ?: Server(address).also { server = it }
        return current.lookup(hostname)
    }

    private companion object {
        val KEEP_MILLIS = TimeUnit.MINUTES.toMillis(5)
        val PAUSE_MILLIS = TimeUnit.SECONDS.toMillis(30)
    }
}

private fun dnsOverHttps(address: String): Dns = DnsOverHttps.Builder()
    .client(dnsClient)
    .url(address.toHttpUrl())
    // 域名可以指向家里的地址
    .resolvePrivateAddresses(true)
    .build()

/** 加密 DNS 自己的域名由系统解析。 */
private val dnsClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
}
