package io.github.gladtbam.koi.core.model

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL

/** 怎么解析域名、打开 http 和 https 连接。这里的都用系统的；用户指定了加密 DNS 时换成 server:common 里的。 */
interface Connections {

    /** 查不到时抛 [java.net.UnknownHostException]。可能要等网络，不在主线程上调用。 */
    fun lookup(host: String): List<InetAddress> = InetAddress.getAllByName(host).toList()

    /** 还没有连上，请求头、超时等由调用的地方设。只用来发 GET 请求。 */
    fun open(url: URL, proxy: Proxy? = null): HttpURLConnection =
        (if (proxy == null) url.openConnection() else url.openConnection(proxy)) as HttpURLConnection

    object System : Connections
}

/** 试一个加密 DNS 能不能用。 */
fun interface DnsCheck {
    suspend fun works(address: String): Boolean
}
