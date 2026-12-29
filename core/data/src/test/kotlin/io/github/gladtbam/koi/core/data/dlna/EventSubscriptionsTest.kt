package io.github.gladtbam.koi.core.data.dlna

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSubscriptionsTest {
    private var now = 0L
    private var ids = 0
    private var reachable = true
    private val sent = mutableListOf<Triple<EventCallback, Map<String, String>, String>>()
    private val subscriptions = EventSubscriptions(
        sender = { callback, headers, body ->
            sent += Triple(callback, headers, String(body))
            reachable
        },
        elapsedMillis = { now },
        newId = { "id-${++ids}" },
    )
    private val phone = InetAddress.getByName("192.168.1.20")

    private fun callback(port: Int = 5000, peer: InetAddress = phone) = EventCallback(peer, port, "/e")

    private fun subscribe(
        port: Int = 5000,
        service: UpnpService = UpnpService.AV_TRANSPORT,
        peer: InetAddress = phone,
        seconds: Int = 300,
    ) = subscriptions.subscribe(service, callback(port, peer), seconds)

    @Test
    fun `事件只发给订阅的那台设备自己`() {
        fun parse(header: String) = EventCallback.parse(header, phone)
        assertEquals(EventCallback(phone, 5000, "/e?a=1"), parse("<http://192.168.1.20:5000/e?a=1>"))
        assertEquals(EventCallback(phone, 80, "/"), parse("<http://192.168.1.20>"))
        assertEquals(EventCallback(phone, 7, "/b"), parse("<http://10.0.0.1:7/a> <http://192.168.1.20:7/b>"))
        listOf(
            "", "http://192.168.1.20/a", "<>", "<http://192.168.1.1/a>", "<https://192.168.1.20/a>",
            "<http://router.lan/a>",
            "<http://192.168.1.20.evil.com/a>", "<http://192.168.1.20@192.168.1.1/a>", "<http://192.168.1.20:0/a>",
            "<http://192.168.1.20:70000/a>",
            "<http://192.168.1.020/a>", "<http://192.168.1.20:5000/a b>", "<http://192.168.1.20:5000/a\r\nX: 1>",
            "<http://192.168.1.20/${"x".repeat(2000)}>",
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test
    fun `第一个事件带全部状态，编号从 0 起`() {
        val subscription = subscribe()!!
        // 还没回应手机，不能先发别的
        subscriptions.publish(UpnpService.AV_TRANSPORT) { mapOf("LastChange" to "早了") }
        assertTrue(sent.isEmpty())
        subscriptions.sendInitial(subscription) { mapOf("LastChange" to "<Event a=\"1\"/>") }
        subscriptions.publish(UpnpService.AV_TRANSPORT) { mapOf("LastChange" to "x") }
        subscriptions.publish(UpnpService.RENDERING_CONTROL) { error("没人订阅，不用算") }
        assertEquals(listOf("0", "1"), sent.map { it.second["SEQ"] })
        val (callback, headers, body) = sent.first()
        assertEquals(callback(), callback)
        assertEquals("uuid:id-1", headers["SID"])
        assertEquals("upnp:event", headers["NT"])
        assertEquals("upnp:propchange", headers["NTS"])
        assertEquals("<Event a=\"1\"/>", XmlReader.parse(body)?.find("LastChange")?.text)
    }

    @Test
    fun `到期没续就不发了，续订要是同一台设备`() {
        val subscription = subscribe(seconds = 60)!!
        subscriptions.sendInitial(subscription) { emptyMap() }
        sent.clear()
        now += 50_000
        assertFalse(
            subscriptions.renew(UpnpService.AV_TRANSPORT, subscription.id, InetAddress.getByName("192.168.1.21"), 60),
        )
        assertFalse(subscriptions.renew(UpnpService.RENDERING_CONTROL, subscription.id, phone, 60))
        assertTrue(subscriptions.renew(UpnpService.AV_TRANSPORT, subscription.id, phone, 60))
        now += 50_000
        subscriptions.publish(UpnpService.AV_TRANSPORT) { emptyMap() }
        assertEquals(1, sent.size)
        now += 10_000
        subscriptions.publish(UpnpService.AV_TRANSPORT) { emptyMap() }
        assertEquals(1, sent.size)
        assertFalse(subscriptions.renew(UpnpService.AV_TRANSPORT, subscription.id, phone, 60))
    }

    @Test
    fun `个数有上限，同一个地址重新订阅时换掉原来的`() {
        repeat(EventSubscriptions.MAX_PER_DEVICE) { assertNotNull(subscribe(port = 5000 + it)) }
        assertNull(subscribe(port = 6000))
        assertNotNull(subscribe(port = 5000))
        repeat(100) { subscribe(peer = InetAddress.getByName("192.168.2.${it + 1}")) }
        assertNull(subscribe(peer = InetAddress.getByName("192.168.3.1")))
        now += 301_000
        assertNotNull(subscribe(peer = InetAddress.getByName("192.168.3.1")))
    }

    @Test
    fun `连着两次发不到就去掉，退订后也不发`() {
        val gone = subscribe(port = 1)!!
        val kept = subscribe(port = 2)!!
        reachable = false
        subscriptions.sendInitial(gone) { emptyMap() }
        reachable = true
        subscriptions.sendInitial(kept) { emptyMap() }
        reachable = false
        subscriptions.publish(UpnpService.AV_TRANSPORT) { emptyMap() }
        reachable = true
        sent.clear()
        subscriptions.publish(UpnpService.AV_TRANSPORT) { emptyMap() }
        assertEquals(listOf(2), sent.map { it.first.port })
        assertTrue(subscriptions.unsubscribe(UpnpService.AV_TRANSPORT, kept.id, phone))
        assertFalse(subscriptions.unsubscribe(UpnpService.AV_TRANSPORT, kept.id, phone))
        subscriptions.publish(UpnpService.AV_TRANSPORT) { emptyMap() }
        assertEquals(1, sent.size)
    }

    @Test
    fun `订阅的时限限制在 1 到 30 分钟`() {
        assertEquals(300, EventSubscriptions.timeoutSeconds("Second-300"))
        assertEquals(300, EventSubscriptions.timeoutSeconds(" second-300 "))
        assertEquals(60, EventSubscriptions.timeoutSeconds("Second-1"))
        listOf(null, "Second-infinite", "infinite", "x", "Second-999999999").forEach {
            assertEquals(1800, EventSubscriptions.timeoutSeconds(it))
        }
    }

    @Test
    fun `发出去的请求`() {
        val request = String(HttpEventSender.request(callback(), mapOf("SEQ" to "0"), "正文".toByteArray()))
        assertEquals(
            "NOTIFY /e HTTP/1.1\r\nHOST: 192.168.1.20:5000\r\nSEQ: 0\r\nCONTENT-LENGTH: 6\r\nCONNECTION: close\r\n" +
                "\r\n正文",
            request,
        )
    }

    /** 接了连接、却不收也不回的设备。 */
    private fun withStuckDevice(test: (EventCallback) -> Unit) =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            test(EventCallback(server.inetAddress, server.localPort, "/e"))
        }

    /** 收发的缓冲都装不下。 */
    private val huge = ByteArray(32 * 1024 * 1024)

    @Test(timeout = 20_000)
    fun `对方一直不收时到时间就断开`() = withStuckDevice { callback ->
        HttpEventSender(deadlineMillis = 300).use { assertFalse(it.send(callback, emptyMap(), huge)) }
    }

    @Test(timeout = 20_000)
    fun `关掉时正在发的马上断开，之后不再发`() = withStuckDevice { callback ->
        val sender = HttpEventSender(deadlineMillis = 60_000)
        var result: Boolean? = null
        val thread = thread { result = sender.send(callback, emptyMap(), huge) }
        Thread.sleep(300)
        assertTrue(thread.isAlive)
        sender.close()
        thread.join()
        assertEquals(false, result)
        assertFalse(sender.send(callback, emptyMap(), ByteArray(1)))
    }
}
