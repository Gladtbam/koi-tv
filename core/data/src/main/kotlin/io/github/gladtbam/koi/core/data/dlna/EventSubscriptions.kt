package io.github.gladtbam.koi.core.data.dlna

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 事件发到哪里：订阅的那台设备自己的 [address]。 */
internal data class EventCallback(val address: InetAddress, val port: Int, val path: String) {

    companion object {
        private const val MAX_LENGTH = 1024

        /** 只有 http，主机只能写 IPv4 地址；后面的部分不能有空白和控制字符，不然能往请求里塞别的内容。 */
        private val URL =
            Regex("""http://(\d{1,3}(?:\.\d{1,3}){3})(?::(\d{1,5}))?(/[\x21-\x7E]*)?""", RegexOption.IGNORE_CASE)

        /**
         * `CALLBACK` 头里第一个能用的地址；没有时返回 null。
         * 只能是订阅的设备 [peer] 自己：不然谁都能让电视替他往别的设备发请求。
         */
        fun parse(header: String, peer: InetAddress): EventCallback? {
            if (header.length > MAX_LENGTH) return null
            return header.split('<').drop(1).firstNotNullOfOrNull { part ->
                val match = URL.matchEntire(part.substringBefore('>', "")) ?: return@firstNotNullOfOrNull null
                val (host, port, path) = match.destructured
                val portNumber = if (port.isEmpty()) 80 else port.toInt()
                if (host != peer.hostAddress || portNumber !in 1..65535) return@firstNotNullOfOrNull null
                EventCallback(peer, portNumber, path.ifEmpty { "/" })
            }
        }
    }
}

/** 把事件发出去，返回对方收到了没有。 */
internal fun interface EventSender {
    fun send(callback: EventCallback, headers: Map<String, String>, body: ByteArray): Boolean
}

/**
 * 手机订阅的事件（GENA）。订阅有时限，到期没续就当作手机走了；总数和每台设备的个数有上限。
 *
 * 不用定时清理：有人订阅、要发事件时顺便去掉到期的。
 */
internal class EventSubscriptions(
    private val sender: EventSender,
    private val elapsedMillis: () -> Long,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    internal class Subscription(val id: String, val service: UpnpService, val callback: EventCallback) {
        @Volatile
        var expiresAt = 0L

        /** 下一个事件的编号，手机靠它发现漏了事件。 */
        var sequence = 0L

        /** 连着几次没发到。 */
        var failures = 0

        /** 第一个事件（全部状态）要在回应订阅之后发，在那之前不发别的。 */
        var started = false
    }

    private val subscriptions = mutableListOf<Subscription>()

    /** 新订阅；太多时返回 null。回应手机之后要调 [sendInitial]。 */
    @Synchronized
    fun subscribe(service: UpnpService, callback: EventCallback, timeoutSeconds: Int): Subscription? {
        removeExpired()
        // 应用重新打开后又订阅，原来的没退订：换掉，不然几次就满了
        subscriptions.removeAll { it.service == service && it.callback == callback }
        if (subscriptions.size >= MAX_TOTAL || subscriptions.count {
                it.callback.address == callback.address
            } >= MAX_PER_DEVICE
        ) {
            return null
        }
        return Subscription("uuid:${newId()}", service, callback).also {
            it.expiresAt = elapsedMillis() + timeoutSeconds * 1000L
            subscriptions += it
        }
    }

    /** 续订；[id] 不在，或者不是 [peer] 订的时返回 false。 */
    @Synchronized
    fun renew(service: UpnpService, id: String, peer: InetAddress, timeoutSeconds: Int): Boolean {
        removeExpired()
        val subscription = find(service, id, peer) ?: return false
        subscription.expiresAt = elapsedMillis() + timeoutSeconds * 1000L
        return true
    }

    @Synchronized
    fun unsubscribe(service: UpnpService, id: String, peer: InetAddress): Boolean =
        find(service, id, peer)?.let(subscriptions::remove) ?: false

    @Synchronized
    fun clear() = subscriptions.clear()

    private fun find(service: UpnpService, id: String, peer: InetAddress): Subscription? =
        subscriptions.firstOrNull { it.service == service && it.id == id && it.callback.address == peer }

    private fun removeExpired() {
        val now = elapsedMillis()
        subscriptions.removeAll { it.expiresAt <= now }
    }

    @Synchronized
    private fun current(service: UpnpService): List<Subscription> {
        removeExpired()
        return subscriptions.filter { it.service == service }
    }

    @Synchronized
    private fun remove(subscription: Subscription) {
        subscriptions.remove(subscription)
    }

    /** 订阅成功后的第一个事件。[values] 是发的时候的全部状态。 */
    fun sendInitial(subscription: Subscription, values: () -> Map<String, String>) {
        synchronized(subscription) {
            subscription.started = true
            send(subscription, body(values()))
        }
    }

    /** 状态变了，告诉订阅了 [service] 的手机。没人订阅时什么都不算。会等网络，不能在主线程上调用。 */
    fun publish(service: UpnpService, values: () -> Map<String, String>) {
        val receivers = current(service).ifEmpty { return }
        val body = body(values())
        receivers.forEach { subscription ->
            synchronized(subscription) { if (subscription.started) send(subscription, body) }
        }
    }

    private fun send(subscription: Subscription, body: ByteArray) {
        val headers = mapOf(
            "CONTENT-TYPE" to "text/xml; charset=\"utf-8\"",
            "NT" to "upnp:event",
            "NTS" to "upnp:propchange",
            "SID" to subscription.id,
            "SEQ" to subscription.sequence.toString(),
        )
        // 规范里编号到头后从 1 开始，0 只用在第一个事件上
        subscription.sequence = if (subscription.sequence >= MAX_SEQUENCE) 1 else subscription.sequence + 1
        if (sender.send(subscription.callback, headers, body)) {
            subscription.failures = 0
        } else if (++subscription.failures >= MAX_FAILURES) {
            remove(subscription)
        }
    }

    private fun body(values: Map<String, String>): ByteArray = buildString {
        append(XML_DECLARATION)
        append("<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\">")
        values.forEach { (name, value) ->
            append("<e:property><")
                .append(name)
                .append('>')
                .append(xmlEscape(value))
                .append("</")
                .append(name)
                .append("></e:property>")
        }
        append("</e:propertyset>")
    }.toByteArray()

    companion object {
        const val MAX_TOTAL = 16
        const val MAX_PER_DEVICE = 6
        private const val MAX_FAILURES = 2
        private const val MAX_SEQUENCE = 0xFFFF_FFFFL
        private const val MIN_SECONDS = 60
        private const val MAX_SECONDS = 1800

        /** `TIMEOUT: Second-300`。没写、写“不限”时给最长的。 */
        fun timeoutSeconds(header: String?): Int {
            val seconds = header?.trim()?.lowercase()?.removePrefix("second-")?.toLongOrNull() ?: return MAX_SECONDS
            return seconds.coerceIn(MIN_SECONDS.toLong(), MAX_SECONDS.toLong()).toInt()
        }
    }
}

/**
 * 用 HTTP 把事件发给手机。只连 [EventCallback] 里的地址，不跟着重定向走。
 *
 * 写数据没有超时可设：对方接了连接却一直不收，写就一直等着。所以每个事件从头到尾限时 [deadlineMillis]，
 * 到时间、或者 [close] 时直接断开。
 */
internal class HttpEventSender(private val deadlineMillis: Long = 5_000) :
    EventSender,
    Closeable {
    private val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var closed = false

    private val watchdog =
        ScheduledThreadPoolExecutor(1) { Thread(it, "Koi:Dlna-event").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }

    override fun send(callback: EventCallback, headers: Map<String, String>, body: ByteArray): Boolean {
        val socket = Socket()
        sockets += socket
        return try {
            val timeout = watchdog.schedule({ closeQuietly(socket) }, deadlineMillis, TimeUnit.MILLISECONDS)
            try {
                // close 时可能刚好还没放进 sockets
                if (closed) return false
                socket.connect(InetSocketAddress(callback.address, callback.port), READ_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS
                val output = socket.getOutputStream()
                output.write(request(callback, headers, body))
                output.flush()
                // 只看有没有回应，内容不管。等到回应再断开，不然有的手机收不全
                socket.getInputStream().read() >= 0
            } finally {
                timeout.cancel(false)
            }
        } catch (_: IOException) {
            // 手机离开了、应用关了都会这样，很常见
            false
        } catch (_: RejectedExecutionException) {
            // 已经关掉了
            false
        } finally {
            closeQuietly(socket)
            sockets -= socket
        }
    }

    override fun close() {
        closed = true
        watchdog.shutdownNow()
        sockets.forEach(::closeQuietly)
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    internal companion object {
        private const val READ_TIMEOUT_MS = 3_000

        fun request(callback: EventCallback, headers: Map<String, String>, body: ByteArray): ByteArray {
            val head = buildString {
                append("NOTIFY ").append(callback.path).append(" HTTP/1.1\r\n")
                append("HOST: ").append(callback.address.hostAddress).append(':').append(callback.port).append("\r\n")
                headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
                append("CONTENT-LENGTH: ").append(body.size).append("\r\nCONNECTION: close\r\n\r\n")
            }
            return head.toByteArray(Charsets.ISO_8859_1) + body
        }
    }
}
