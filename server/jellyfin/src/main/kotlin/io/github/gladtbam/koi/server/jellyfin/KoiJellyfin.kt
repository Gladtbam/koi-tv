package io.github.gladtbam.koi.server.jellyfin

import android.content.Context
import io.github.gladtbam.koi.core.model.ServerTls
import okhttp3.OkHttpClient
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo

/** 创建 Jellyfin SDK 实例。整个应用只需要一个。 */
object KoiJellyfin {
    const val CLIENT_NAME = "Koi"

    /*
     * SDK 用 kotlin-logging 打日志，它在 Android 上默认交给 slf4j。应用里没有 slf4j，
     * 不设这个开关的话，SDK 第一次打日志就会因为找不到类而崩溃。
     * 必须在 kotlin-logging 第一次被用到之前设置，所以放在创建 SDK 之前。
     */
    private const val ANDROID_NATIVE_LOGGING = "kotlin-logging-to-android-native"

    fun create(context: Context, appVersion: String, tls: ServerTls): Jellyfin {
        System.setProperty(ANDROID_NATIVE_LOGGING, "true")
        return createJellyfin {
            clientInfo = ClientInfo(name = CLIENT_NAME, version = appVersion)
            // 传入 Context 后，SDK 会自动生成设备名和设备 ID
            this.context = context.applicationContext
            val http = OkHttpFactory(OkHttpClient.Builder().serverTls(tls).build())
            apiClientFactory = http
            socketConnectionFactory = http
        }
    }
}

internal fun OkHttpClient.Builder.serverTls(tls: ServerTls): OkHttpClient.Builder =
    sslSocketFactory(tls.socketFactory, tls.trustManager).hostnameVerifier(tls.hostnameVerifier)
