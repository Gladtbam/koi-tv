package io.github.gladtbam.koi.core.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.WifiAdvice
import io.github.gladtbam.koi.core.model.WifiLink
import io.github.gladtbam.koi.core.model.WifiSignal

/** 现在连着的 Wi-Fi；用网线、没联网时为 null。只看信号和速率，不读网络名称。 */
fun wifiLink(context: Context): WifiLink? = try {
    readWifiLink(context)
} catch (e: RuntimeException) {
    // 有的电视系统改过这些服务。只是多写几个数，不能因为它中断播放
    Log.w(TAG, "读不到 Wi-Fi 的状态：${e.javaClass.simpleName}")
    null
}

private fun readWifiLink(context: Context): WifiLink? {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val network = manager.getNetworkCapabilities(manager.activeNetwork) ?: return null
    if (!network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    ) {
        return null
    }
    val info = wifiInfo(context, network) ?: return WifiLink(null, null, null)
    val receive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.rxLinkSpeedMbps else -1
    return WifiLink.of(info.rssi, info.frequency, receive, info.linkSpeed)
}

@Suppress("DEPRECATION")
private fun wifiInfo(context: Context, network: NetworkCapabilities): WifiInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        network.transportInfo as? WifiInfo
    } else {
        context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo
    }

@Composable
fun wifiSignalText(signal: WifiSignal): String = stringResource(
    when (signal) {
        WifiSignal.STRONG -> R.string.ui_wifi_strong
        WifiSignal.FAIR -> R.string.ui_wifi_fair
        WifiSignal.WEAK -> R.string.ui_wifi_weak
    },
)

@Composable
fun wifiAdviceText(advice: WifiAdvice): String = stringResource(
    when (advice) {
        WifiAdvice.GET_CLOSER -> R.string.ui_wifi_get_closer
        WifiAdvice.USE_5_GHZ -> R.string.ui_wifi_use_5_ghz
    },
)

private const val TAG = "WifiStatus"
