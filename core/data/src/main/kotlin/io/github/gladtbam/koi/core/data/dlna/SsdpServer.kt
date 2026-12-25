package io.github.gladtbam.koi.core.data.dlna

import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException

/** 电视在一个局域网里的地址。 */
internal data class LanAddress(val address: Inet4Address, val prefixLength: Int, val interfaceName: String) {

    /** [other] 在不在这个网段里。 */
    fun contains(other: InetAddress): Boolean {
        val own = address.address
        val theirs = other.address
        if (theirs.size != own.size) return false
        return (0 until prefixLength.coerceIn(0, 32)).all { bit ->
            val mask = 0x80 shr (bit % 8)
            own[bit / 8].toInt() and mask == theirs[bit / 8].toInt() and mask
        }
    }

    companion object {
        /** 现在连着的局域网，有线和无线可能都连着。VPN 这类点对点的不算，广播过不去。 */
        fun current(): List<LanAddress> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && it.supportsMulticast() }
                .flatMap { network ->
                    network.interfaceAddresses.mapNotNull { entry ->
                        val address = entry.address as? Inet4Address ?: return@mapNotNull null
                        if (!address.isSiteLocalAddress && !address.isLinkLocalAddress) return@mapNotNull null
                        LanAddress(address, entry.networkPrefixLength.toInt(), network.name)
                    }
                }
        } catch (e: SocketException) {
            Log.w(TAG, "读不了网络地址", e)
            emptyList()
        }

        /** 告诉 [peer] 该连哪个地址：同一个网段的那个，都不是时用第一个。 */
        fun reachableFrom(peer: InetAddress, addresses: List<LanAddress>): LanAddress? =
            addresses.firstOrNull { it.contains(peer) } ?: addresses.firstOrNull()

        /**
         * [peer] 是私有地址、链路本地地址，或者电视自己。
         * 不用 [io.github.gladtbam.koi.core.data.lan.LanServer] 的判断：那里把 100.64.0.0/10 也算局域网，
         * 有的电视盒子接在运营商的这个网段里，里面可能有别人家的设备，而投屏没有密码。
         */
        fun isPrivate(peer: InetAddress): Boolean =
            peer.isLoopbackAddress || peer.isLinkLocalAddress || peer.isSiteLocalAddress ||
                (peer is Inet6Address && peer.address[0].toInt() and 0xFE == 0xFC)

        private const val TAG = "LanAddress"
    }
}

/**
 * 让局域网里的手机找到电视：回应查找，隔一段时间通告一次，停下时告别。
 *
 * 只有一个线程，平时等在收消息上，到了该通告的时候才醒。
 */
internal class SsdpServer(private val ssdp: Ssdp, private val httpPort: Int, private val addresses: List<LanAddress>) {

    private val group = InetSocketAddress(InetAddress.getByName(Ssdp.GROUP), Ssdp.PORT)

    @Volatile
    private var socket: MulticastSocket? = null

    @Throws(IOException::class)
    fun start() {
        val opened = open()
        socket = opened
        Thread({ run(opened) }, "Koi:Dlna-ssdp").apply { isDaemon = true }.start()
    }

    /** 告别后关掉。会发网络请求，不能在主线程上调用。 */
    fun stop() {
        val opened = socket ?: return
        socket = null
        announce(opened) { ssdp.byebye() }
        opened.close()
    }

    /**
     * 1900 端口常被电视自带的投屏占着。大家都开了 SO_REUSEADDR 时可以一起用，组播的消息每家都收得到。
     * SO_REUSEPORT 只能在同一个应用里共用端口，对这里没有用。
     * 对方没开、绑不上时换一个端口：收不到查找，但还能通告，一直听着的应用仍然看得到电视。
     */
    private fun open(): MulticastSocket {
        val shared = MulticastSocket(null as SocketAddress?)
        try {
            shared.reuseAddress = true
            shared.bind(InetSocketAddress(Ssdp.PORT))
        } catch (e: IOException) {
            Log.w(TAG, "1900 端口被占用，只能通告，不能回应查找", e)
            shared.close()
            return MulticastSocket().apply { timeToLive = TTL }
        }
        shared.timeToLive = TTL
        addresses.mapNotNull { network(it) }.distinct().forEach { network ->
            try {
                shared.joinGroup(group, network)
            } catch (e: IOException) {
                Log.w(TAG, "加不进组播：${network.name}", e)
            }
        }
        return shared
    }

    private fun network(address: LanAddress): NetworkInterface? = try {
        NetworkInterface.getByName(address.interfaceName)
    } catch (_: SocketException) {
        null
    }

    private fun location(address: LanAddress): String =
        "http://${address.address.hostAddress}:$httpPort${RendererDevice.DESCRIPTION_PATH}"

    private fun run(socket: MulticastSocket) {
        val buffer = ByteArray(MAX_PACKET_BYTES)
        val packet = DatagramPacket(buffer, buffer.size)
        var announced = 0
        var nextAnnouncement = System.nanoTime()
        val limiter = RateLimiter(MAX_SEARCHES_PER_SECOND)
        while (!socket.isClosed) {
            val now = System.nanoTime()
            if (now - nextAnnouncement >= 0) {
                announce(socket) { ssdp.alive(location(it)) }
                // UDP 会丢，刚启动时过一秒再通告一次
                nextAnnouncement = now + if (announced++ == 0) REPEAT_NANOS else INTERVAL_NANOS
                continue
            }
            try {
                socket.soTimeout = ((nextAnnouncement - now) / 1_000_000 + 1).toInt()
                packet.setData(buffer, 0, buffer.size)
                socket.receive(packet)
                answer(socket, packet, limiter)
            } catch (_: SocketTimeoutException) {
                // 该通告了
            } catch (e: IOException) {
                if (socket.isClosed) return
                // 网络断开时可能一直出错，歇一下，等网络变化后换新的
                Log.w(TAG, "收发出错", e)
                try {
                    Thread.sleep(ERROR_PAUSE_MS)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun answer(socket: MulticastSocket, packet: DatagramPacket, limiter: RateLimiter) {
        val target = Ssdp.searchTarget(packet.data, packet.length) ?: return
        val peer = packet.address
        if (!LanAddress.isPrivate(peer)) return
        val matches = ssdp.matches(target)
        if (matches.isEmpty() || !limiter.tryAcquire(System.nanoTime())) return
        val location = location(LanAddress.reachableFrom(peer, addresses) ?: return)
        // 规范要求随机等一会儿再回应，免得设备多时一起回；家里没几台，手机上早点看到更好
        matches.forEach { match ->
            val data = ssdp.response(match, location)
            try {
                socket.send(DatagramPacket(data, data.size, packet.socketAddress))
            } catch (_: IOException) {
                // 对方写的地址、端口发不过去（谁都能发来这样的查找），不能因此停下来不理别人
                return
            }
        }
    }

    private fun announce(socket: MulticastSocket, messages: (LanAddress) -> List<ByteArray>) {
        addresses.forEach { address ->
            try {
                socket.networkInterface = network(address) ?: return@forEach
                messages(address).forEach { socket.send(DatagramPacket(it, it.size, group)) }
            } catch (_: IOException) {
                // 这个网络刚断开；连上新的会重新开始
            }
        }
    }

    private companion object {
        const val TAG = "SsdpServer"

        /** 只在家里的网络里传，最多过一层路由。 */
        const val TTL = 2
        const val MAX_PACKET_BYTES = 2048
        const val REPEAT_NANOS = 1_000_000_000L

        /** 手机记着通告 [Ssdp.MAX_AGE_SECONDS] 秒，丢一次也还来得及。 */
        const val INTERVAL_NANOS = 600_000_000_000L
        const val ERROR_PAUSE_MS = 5_000L
        const val MAX_SEARCHES_PER_SECOND = 20
    }
}

/** 每秒最多 [perSecond] 次：UDP 的来源地址可以伪造，不能被人借来往别的设备上灌数据。 */
internal class RateLimiter(private val perSecond: Int) {
    private var windowStart = 0L
    private var used = 0

    fun tryAcquire(nowNanos: Long): Boolean {
        if (used == 0 || nowNanos - windowStart >= 1_000_000_000L) {
            windowStart = nowNanos
            used = 0
        }
        if (used >= perSecond) return false
        used++
        return true
    }
}
