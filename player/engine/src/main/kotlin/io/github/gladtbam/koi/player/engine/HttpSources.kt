package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import io.github.gladtbam.koi.core.model.PlainRoutes
import io.github.gladtbam.koi.core.model.ServerRoutes
import java.net.InetAddress

/**
 * 播一部片时怎么向服务器读：超时、登录和代理都在这里定。[headers] 是登录请求头，只发给 [serverUrl] 这台服务器。
 * [networkOnly] 见 [KoiPlayerFactory.create]。
 */
internal class HttpSources(
    private val context: Context,
    serverRoutes: ServerRoutes,
    private val serverUrl: String?,
    private val headers: Map<String, String>,
    private val networkOnly: Boolean = false,
) {
    // 别的设备给的地址不带用户给服务器填的请求头、不走代理，哪怕正好指着那台服务器
    private val routes = if (networkOnly) PlainRoutes(serverRoutes) else serverRoutes

    /** 视频，[listener] 知道下载了多少。 */
    fun video(listener: TransferListener? = null): ServerHttpDataSource.Factory = factory(READ_TIMEOUT_MS, listener)

    /** 片子里的字幕、字体：服务器第一次取时要先读一遍整个文件才开始返回，等得久一些。 */
    fun attachments(): ServerHttpDataSource.Factory = factory(ATTACHMENT_READ_TIMEOUT_MS)

    /** 外层再包一层，本地文件和 content:// 地址也能播。 */
    fun withLocalFiles(source: DataSource.Factory): DataSource.Factory =
        if (networkOnly) source else DefaultDataSource.Factory(context, source)

    private fun factory(readTimeoutMs: Int, listener: TransferListener? = null) = ServerHttpDataSource.Factory(
        serverUrl = serverUrl,
        credentials = headers,
        serverRoutes = routes,
        userAgent = Util.getUserAgent(context, USER_AGENT_NAME),
        connectTimeoutMs = CONNECT_TIMEOUT_MS,
        readTimeoutMs = readTimeoutMs,
        listener = listener,
        refusesThisDevice = networkOnly,
    )

    private companion object {
        const val USER_AGENT_NAME = "Koi"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val ATTACHMENT_READ_TIMEOUT_MS = 120_000
    }
}

/** [host] 是不是这台设备自己。域名也可能指向本机，所以要解析出来再看；写法再怪的 IP 也一样。 */
internal fun pointsToThisDevice(host: String, lookup: (String) -> List<InetAddress>): Boolean =
    lookup(host.removeSurrounding("[", "]")).any { it.isLoopbackAddress || it.isAnyLocalAddress }
