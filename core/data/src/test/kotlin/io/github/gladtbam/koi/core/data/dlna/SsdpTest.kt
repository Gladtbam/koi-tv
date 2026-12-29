package io.github.gladtbam.koi.core.data.dlna

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpTest {
    private val uuid = "11111111-2222-3333-4444-555555555555"
    private val ssdp = Ssdp(RendererDevice(uuid, "Koi (客厅)", "0.22.0", "12"))

    private fun search(message: String) =
        message.toByteArray(Charsets.ISO_8859_1).let { Ssdp.searchTarget(it, it.size) }

    @Test
    fun `读手机的查找，别的消息不理`() {
        assertEquals(
            "ssdp:all",
            search(
                "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 3\r\n" +
                    "ST: ssdp:all\r\n\r\n",
            ),
        )
        // 头的大小写不一样、没有引号、只用换行、少了 MX 和结尾的空行
        assertEquals("upnp:rootdevice", search("m-search * HTTP/1.0\nMan:ssdp:discover\nst:upnp:rootdevice"))
        listOf(
            "",
            "M-SEARCH",
            "M-SEARCH * HTTP/1.1\r\n\r\n",
            "M-SEARCH * HTTP/1.1\r\nST:\r\n\r\n",
            "NOTIFY * HTTP/1.1\r\nST: ssdp:all\r\n\r\n",
        )
            .forEach { assertNull(it, search(it)) }
    }

    @Test
    fun `只回应找投屏设备的`() {
        assertEquals(6, ssdp.matches("ssdp:all").size)
        val single = listOf(
            "upnp:rootdevice",
            "uuid:$uuid",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:service:RenderingControl:1",
            "urn:schemas-upnp-org:service:ConnectionManager:1",
        )
        single.forEach { assertEquals(listOf(it), ssdp.matches(it)) }
        assertEquals(single.toSet(), ssdp.matches("ssdp:all").toSet())
        listOf("urn:schemas-upnp-org:device:MediaServer:1", "urn:dial-multiscreen-org:service:dial:1", "uuid:other", "")
            .forEach { assertTrue(it, ssdp.matches(it).isEmpty()) }
    }

    @Test
    fun `回应和通告的内容`() {
        val location = "http://192.168.1.9:49790/description.xml"
        val response = String(ssdp.response("upnp:rootdevice", location))
        assertTrue(response.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(response.endsWith("\r\n\r\n"))
        listOf(
            "EXT: ",
            "LOCATION: $location",
            "ST: upnp:rootdevice",
            "USN: uuid:$uuid::upnp:rootdevice",
            "CACHE-CONTROL: max-age=1800",
            "SERVER: Android/12 UPnP/1.0 Koi/0.22.0",
        )
            .forEach { assertTrue(it, response.contains("\r\n$it\r\n")) }
        assertTrue(String(ssdp.response("uuid:$uuid", location)).contains("\r\nUSN: uuid:$uuid\r\n"))

        val alive = ssdp.alive(location).map { String(it) }
        assertEquals(6, alive.size)
        assertTrue(
            alive.all {
                it.startsWith("NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n") &&
                    "\r\nNTS: ssdp:alive\r\n" in it &&
                    location in it
            },
        )
        val byebye = ssdp.byebye().map { String(it) }
        assertEquals(6, byebye.size)
        assertTrue(byebye.all { "\r\nNTS: ssdp:byebye\r\n" in it })
    }

    @Test
    fun `告诉手机它连得上的那个地址`() {
        fun lan(address: String, prefix: Int) =
            LanAddress(InetAddress.getByName(address) as Inet4Address, prefix, "eth0")
        val wired = lan("192.168.1.9", 24)
        val wireless = lan("10.0.4.9", 22)
        val both = listOf(wired, wireless)
        assertEquals(wireless, LanAddress.reachableFrom(InetAddress.getByName("10.0.7.200"), both))
        assertEquals(wired, LanAddress.reachableFrom(InetAddress.getByName("192.168.1.200"), both))
        assertEquals(wired, LanAddress.reachableFrom(InetAddress.getByName("10.0.8.1"), both))
        assertNull(LanAddress.reachableFrom(InetAddress.getByName("10.0.8.1"), emptyList()))
        assertFalse(wired.contains(InetAddress.getByName("fe80::1")))
    }

    @Test
    fun `每秒回应的次数有上限`() {
        val limiter = RateLimiter(2)
        assertEquals(listOf(true, true, false), List(3) { limiter.tryAcquire(it * 1_000L) })
        assertTrue(limiter.tryAcquire(1_000_000_001L))
    }

    @Test
    fun `只理私有地址和链路本地地址`() {
        listOf("10.0.0.2", "172.16.3.4", "192.168.1.20", "169.254.8.9", "127.0.0.1", "fe80::1", "fd12::3")
            .forEach { assertTrue(it, LanAddress.isPrivate(InetAddress.getByName(it))) }
        // 运营商的网段里可能有别人家的设备
        listOf("8.8.8.8", "172.32.0.1", "100.64.0.5", "2001:db8::1").forEach {
            assertFalse(it, LanAddress.isPrivate(InetAddress.getByName(it)))
        }
    }
}
