package io.github.gladtbam.koi.core.data.dlna

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.gladtbam.koi.core.data.DeviceNameSetting
import io.github.gladtbam.koi.core.data.registeredWith
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** 在局域网里充当投屏的接收端（UPnP AV 的 MediaRenderer:1），手机的指令改到 [renderer] 上。 */
internal class DlnaService(
    private val context: Context,
    private val renderer: CastRenderer,
    private val deviceName: DeviceNameSetting,
) {

    /** 一直运行到取消，取消后端口、锁和线程都放掉。会等网络，要在后台线程上运行。 */
    @Throws(IOException::class)
    suspend fun run(): Unit = coroutineScope {
        val control = RendererControl(renderer, TvVolume(context.getSystemService(AudioManager::class.java)))
        val sender = HttpEventSender()
        val subscriptions = EventSubscriptions(sender, SystemClock::elapsedRealtime)
        val device = device()
        val http = DlnaHttpServer(device, control, subscriptions)
        var discovery: SsdpServer? = null
        // Wi-Fi 省电时会丢掉组播消息，手机就找不到电视
        val multicast = context.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("Koi:Dlna")?.apply { setReferenceCounted(false) }
        try {
            http.start()
            multicast?.acquire()
            // StateFlow 只留最新的状态，发完一次歇一会儿，状态变得再快也不会一直往手机上发
            launch {
                renderer.status.drop(1).collect {
                    subscriptions.publish(UpnpService.AV_TRANSPORT) { control.events(UpnpService.AV_TRANSPORT) }
                    delay(EVENT_GAP_MS)
                }
            }
            launch {
                control.volumeChanges.drop(1).collect {
                    subscriptions.publish(UpnpService.RENDERING_CONTROL) {
                        control.events(UpnpService.RENDERING_CONTROL)
                    }
                    delay(EVENT_GAP_MS)
                }
            }
            networks().collect { addresses ->
                discovery?.stop()
                discovery = null
                val port = http.port
                if (addresses.isNotEmpty() && port != null) discovery = discover(device, port, addresses)
            }
        } finally {
            discovery?.stop()
            http.stop()
            subscriptions.clear()
            // 正在发的事件也断开：对方一直不收的话，上面的协程停不下来，投屏就再也打不开
            sender.close()
            multicast?.release()
        }
    }

    private fun discover(device: RendererDevice, port: Int, addresses: List<LanAddress>): SsdpServer? = try {
        SsdpServer(Ssdp(device), port, addresses).also { it.start() }
    } catch (e: IOException) {
        // 等网络变化，或者下次打开 Koi 时再试
        Log.w(TAG, "自动发现启动失败", e)
        null
    }

    /** 现在连着的局域网，换了网络时变化。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun networks(): Flow<List<LanAddress>> = networkChanges()
        .conflate()
        .transformLatest {
            // 刚连上时系统会接连通知几次
            delay(NETWORK_SETTLE_MS)
            emit(LanAddress.current())
        }
        .distinctUntilChanged()

    private fun networkChanges(): Flow<Unit> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(Unit)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                trySend(Unit)
            }

            override fun onLost(network: Network) {
                trySend(Unit)
            }
        }
        // 不看能不能上网：没连外网的局域网也能投屏
        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val registered = registeredWith { connectivity.registerNetworkCallback(request, callback) }
        trySend(Unit)
        awaitClose { if (registered) connectivity.unregisterNetworkCallback(callback) }
    }

    private fun device(): RendererDevice {
        val name = deviceName.custom.value ?: deviceName.system
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        return RendererDevice(deviceId(), "Koi ($name)", version, Build.VERSION.RELEASE)
    }

    /** 放在不参与备份的目录里，免得恢复到另一台电视上后两台共用一个。 */
    private fun deviceId(): String {
        val file = File(context.noBackupFilesDir, DEVICE_ID_FILE)
        return try {
            val saved = file.takeIf { it.exists() }?.readText()?.trim()
            saved?.takeIf(DEVICE_ID::matches) ?: newDeviceId.also(file::writeText)
        } catch (e: IOException) {
            // 多半是存储空间满了：这次先用着，手机上重新找一次就有
            Log.w(TAG, "投屏的设备 ID 没存下", e)
            newDeviceId
        }
    }

    private companion object {
        const val TAG = "DlnaService"

        /** 没存过时用的，存不下时在关掉 Koi 之前也不变。 */
        val newDeviceId: String by lazy { UUID.randomUUID().toString() }
        const val DEVICE_ID_FILE = "dlna-device-id"
        val DEVICE_ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        /** 规范要求同一个变量的事件至少隔 200 毫秒。 */
        const val EVENT_GAP_MS = 200L
        const val NETWORK_SETTLE_MS = 500L
    }
}
