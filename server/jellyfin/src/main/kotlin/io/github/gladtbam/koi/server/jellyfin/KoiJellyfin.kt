package io.github.gladtbam.koi.server.jellyfin

import android.content.Context
import io.github.gladtbam.koi.core.model.DeviceName
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.server.common.forServer
import io.github.oshai.kotlinlogging.DirectLoggerFactory
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import io.github.oshai.kotlinlogging.Level
import okhttp3.OkHttpClient
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo

/** 创建 Jellyfin SDK 实例。整个应用只需要一个。 */
object KoiJellyfin {
    const val CLIENT_NAME = "Koi"

    /**
     * SDK 用 kotlin-logging 打日志，它在 Android 上默认交给 slf4j。应用里没有 slf4j，不换掉的话，
     * SDK 第一次打日志就会因为找不到类而崩溃。
     *
     * 只留警告和错误：SDK 每次请求都用 INFO 写下完整的地址，里面有服务器的地址和快速连接的密钥，不能留在系统日志里。
     * 每个类第一次打日志时定下用哪个 logger，所以要在创建 SDK 之前换。
     */
    private fun quietLogging() {
        KotlinLoggingConfiguration.logStartupMessage = false
        KotlinLoggingConfiguration.direct.logLevel = Level.WARN
        KotlinLoggingConfiguration.loggerFactory = DirectLoggerFactory
    }

    fun create(
        context: Context,
        appVersion: String,
        tls: ServerTls,
        routes: ServerRoutes,
        deviceName: DeviceName,
    ): Jellyfin {
        quietLogging()
        return createJellyfin {
            clientInfo = ClientInfo(name = CLIENT_NAME, version = appVersion)
            // 传入 Context 后，SDK 会自动生成设备 ID；设备名另外给，见下面
            this.context = context.applicationContext
            val http = OkHttpFactory(OkHttpClient.Builder().forServer(tls, routes).build())
            apiClientFactory = http.named(deviceName)
            socketConnectionFactory = http
        }
    }
}

/**
 * 建客户端时带上电视现在的名字，用户可能在设置里改过。设备 ID 还用 SDK 的：令牌绑在它上面，变了就要重新登录。
 */
internal fun ApiClientFactory.named(deviceName: DeviceName) =
    ApiClientFactory { baseUrl, accessToken, clientInfo, deviceInfo, options, sockets ->
        create(baseUrl, accessToken, clientInfo, deviceInfo.copy(name = deviceName.current()), options, sockets)
    }
