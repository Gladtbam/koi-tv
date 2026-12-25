package io.github.gladtbam.koi.server.common

import android.util.Log
import io.github.gladtbam.koi.core.model.WakeOnLan
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 能广播到的地址：电视连着的每个网络各一个，再加上通用的 255.255.255.255。 */
fun broadcastAddresses(): List<InetAddress> {
    val fromInterfaces = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast }
    } catch (e: IOException) {
        Log.w(TAG, "读取网络接口失败", e)
        emptyList()
    }
    return (fromInterfaces + InetAddress.getByName(LIMITED_BROADCAST)).distinct()
}

/** 用 UDP 广播唤醒。 */
class UdpWakeOnLan(
    private val targets: () -> List<InetAddress> = ::broadcastAddresses,
    private val port: Int = DISCARD_PORT,
) : WakeOnLan {

    override suspend fun send(macAddress: String): Unit = withContext(Dispatchers.IO) {
        val packet = magicPacket(macAddress)
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for (target in targets()) {
                    try {
                        socket.send(DatagramPacket(packet, packet.size, target, port))
                    } catch (e: IOException) {
                        // 出错信息里有电视的网段，只写种类
                        Log.w(TAG, "发送网络唤醒失败：${e.javaClass.simpleName}")
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "发送网络唤醒失败：${e.javaClass.simpleName}")
        }
    }

    private companion object {
        /** 网卡只认包的内容，不看端口；习惯上用 9。 */
        const val DISCARD_PORT = 9
    }
}

/** 网卡认得的内容：6 个 FF，接着把 MAC 地址重复 16 遍。 */
internal fun magicPacket(macAddress: String): ByteArray {
    val address = macAddress.split(':').map { it.toInt(radix = 16).toByte() }
    return (List(6) { 0xFF.toByte() } + List(16) { address }.flatten()).toByteArray()
}

private const val TAG = "LocalBroadcast"
private const val LIMITED_BROADCAST = "255.255.255.255"
