package io.github.gladtbam.koi.core.data.dlna

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaHttpServerTest {

    private class FakeVolume : RendererVolume {
        override var volume = 40
        override var muted = false
    }

    private var now = 0L
    private val renderer = CastRenderer { now }
    private val volume = FakeVolume()
    private val events = mutableListOf<String>()
    private val control = RendererControl(renderer, volume)
    private val subscriptions = EventSubscriptions({ _, _, body -> events.add(String(body)) }, { now }, { "sub" })
    private val server = DlnaHttpServer(
        RendererDevice("11111111-2222-3333-4444-555555555555", "Koi (<客厅> & \"电视\")", "0.22.0", "12"),
        control,
        subscriptions,
        // 不占固定的端口：跑测试的电脑上可能有别的程序在用。只在本机地址上用着的也要避开，不然连到的是那个程序
        preferredPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort },
    )
    private val phone = InetAddress.getByName("192.168.1.20")

    private class Answer(val status: Int, val headers: String, val body: String) {
        val xml: XmlElement get() = XmlReader.parse(body)!!

        operator fun get(name: String): String? = xml.find(name)?.text

        val error: Int? get() = this["errorCode"]?.toInt()
    }

    private fun request(raw: String): Answer {
        val out = ByteArrayOutputStream()
        val response = server.handle(phone, ByteArrayInputStream(raw.toByteArray()))
        response.writeTo(out)
        response.afterwards?.invoke()
        val text = out.toString(Charsets.UTF_8.name())
        return Answer(
            text.substringAfter(' ').take(3).toInt(),
            text.substringBefore("\r\n\r\n"),
            text.substringAfter("\r\n\r\n"),
        )
    }

    private fun post(service: UpnpService, body: String, headers: String = "") = request(
        "POST ${service.controlPath} HTTP/1.1\r\nHost: 192.168.1.9:49790\r\n" +
            "${headers}Content-Length: ${body.toByteArray().size}\r\n\r\n$body",
    )

    private fun call(service: UpnpService, action: String, vararg arguments: Pair<String, String>): Answer {
        val inner = arguments.joinToString("") { (name, value) -> "<$name>${xmlEscape(value)}</$name>" }
        return post(
            service,
            "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
                "<u:$action xmlns:u=\"${service.type}\">$inner</u:$action></s:Body></s:Envelope>",
            "SOAPACTION: \"${service.type}#$action\"\r\n",
        )
    }

    private fun transport(action: String, vararg arguments: Pair<String, String>) =
        call(UpnpService.AV_TRANSPORT, action, "InstanceID" to "0", *arguments)

    private fun rendering(action: String, vararg arguments: Pair<String, String>) =
        call(UpnpService.RENDERING_CONTROL, action, "InstanceID" to "0", "Channel" to "Master", *arguments)

    private val state get() = transport("GetTransportInfo")["CurrentTransportState"]

    @Test
    fun `设备说明里的名字转义过，列着三个服务`() {
        val answer = request("GET /description.xml HTTP/1.0\r\n\r\n")
        assertEquals(200, answer.status)
        assertEquals("Koi (<客厅> & \"电视\")", answer["friendlyName"])
        assertEquals("uuid:11111111-2222-3333-4444-555555555555", answer["UDN"])
        val services = answer.xml.find("serviceList")!!.children
        assertEquals(UpnpService.entries.map { it.type }, services.map { it.child("serviceType")?.text })
        // 列出来的地址都取得到
        services.forEach { assertEquals(200, request("GET ${it.child("SCPDURL")?.text} HTTP/1.1\r\n\r\n").status) }
        val head = request("HEAD /description.xml HTTP/1.1\r\n\r\n")
        assertEquals(200, head.status)
        assertEquals("", head.body)
    }

    @Test
    fun `服务说明里每个参数都有对应的状态变量`() {
        UpnpService.entries.forEach { service ->
            val document = XmlReader.parse(service.description())!!
            val variables = document.find("serviceStateTable")!!.children.map { it.child("name")!!.text }
            assertEquals(variables.distinct(), variables)
            val actions = document.find("actionList")!!.children
            assertEquals(service.actions.size, actions.size)
            actions.flatMap { it.child("argumentList")?.children.orEmpty() }
                .forEach { assertTrue(it.child("relatedStateVariable")!!.text in variables) }
        }
    }

    @Test
    fun `声明了的查询动作都有回应，参数齐全`() {
        UpnpService.entries.forEach { service ->
            service.actions.filter { it.outputs.isNotEmpty() }.forEach { action ->
                val answer = call(service, action.name)
                assertEquals(action.name, 200, answer.status)
                val response = answer.xml.find("${action.name}Response")!!
                assertEquals(action.outputs.map { it.first }, response.children.map { it.name })
            }
        }
    }

    @Test
    fun `投一个视频，从头播到停`() {
        val metadata = "<DIDL-Lite><item><dc:title>片名 & 1</dc:title>" +
            "<res protocolInfo=\"http-get:*:video/mp4:*\" duration=\"0:10:00\">http://a/1.mp4</res></item></DIDL-Lite>"
        assertEquals("NO_MEDIA_PRESENT", state)
        assertEquals(
            200,
            transport(
                "SetAVTransportURI",
                "CurrentURI" to "http://a/1.mp4?a=1&b=2",
                "CurrentURIMetaData" to metadata,
            ).status,
        )
        assertEquals("STOPPED", state)
        val play = transport("Play", "Speed" to "1")
        assertEquals(200, play.status)
        assertNotNull(play.xml.find("PlayResponse"))
        assertEquals("TRANSITIONING", state)

        val target = renderer.target.value!!
        assertEquals("http://a/1.mp4?a=1&b=2", target.media.url)
        assertEquals("片名 & 1", target.media.title)
        assertEquals("video/mp4", target.media.mimeType)
        renderer.report(
            target.castId,
            target.revision,
            CastPlayback(playing = true, buffering = false, positionMillis = 0, durationMillis = null),
        )
        now += 65_000
        val position = transport("GetPositionInfo")
        assertEquals("00:01:05", position["RelTime"])
        assertEquals("00:10:00", position["TrackDuration"])
        assertEquals("http://a/1.mp4?a=1&b=2", position["TrackURI"])
        assertEquals(metadata, position["TrackMetaData"])

        assertEquals(200, transport("Seek", "Unit" to "REL_TIME", "Target" to "0:05:00").status)
        assertEquals("00:05:00", transport("GetPositionInfo")["RelTime"])
        assertEquals(200, transport("Pause").status)
        assertEquals("PAUSED_PLAYBACK", state)
        assertEquals("Play,Stop,Seek", transport("GetCurrentTransportActions")["Actions"])
        assertEquals(200, transport("Stop").status)
        assertEquals("STOPPED", state)
    }

    @Test
    fun `写得不规范的也认`() {
        // 没有命名空间、InstanceId 大小写不对、地址没转义、DIDL-Lite 直接放在里面、没有 SOAPACTION
        val answer = post(
            UpnpService.AV_TRANSPORT,
            "<Envelope><Body><SetAVTransportURI><InstanceId>0</InstanceId><CurrentURI> http://a/1.m3u8?x=1&" +
                "y=2 </CurrentURI>" +
                "<CurrentURIMetaData><DIDL-Lite><item><title>片名</title></item></DIDL-Lite></CurrentURIMetaData>" +
                "</SetAVTransportURI></Body></Envelope>",
        )
        assertEquals(200, answer.status)
        val media = renderer.status.value.media!!
        assertEquals("http://a/1.m3u8?x=1&y=2", media.url)
        assertEquals("片名", media.title)
        // 没带 InstanceID 和 Speed
        assertEquals(200, call(UpnpService.AV_TRANSPORT, "play").status)
        assertEquals("TRANSITIONING", state)
        // 投屏前先清掉原来的
        assertEquals(200, transport("SetAVTransportURI", "CurrentURI" to "", "CurrentURIMetaData" to "").status)
        assertEquals("NO_MEDIA_PRESENT", state)
    }

    @Test
    fun `做不到时给规范里的错误码`() {
        fun code(answer: Answer): Int? {
            assertEquals(500, answer.status)
            assertEquals("UPnPError", answer["faultstring"])
            return answer.error
        }
        assertEquals(401, code(transport("Record")))
        assertEquals(402, code(transport("SetAVTransportURI")))
        assertEquals(701, code(transport("Play")))
        assertEquals(701, code(transport("Pause")))
        assertEquals(716, code(transport("SetAVTransportURI", "CurrentURI" to "file:///sdcard/a.mp4")))
        assertEquals(
            714,
            code(
                transport(
                    "SetAVTransportURI",
                    "CurrentURI" to "http://a/1.jpg",
                    "CurrentURIMetaData" to "<D><item><class>object.item.imageItem</class></item></D>",
                ),
            ),
        )
        assertEquals(718, code(call(UpnpService.AV_TRANSPORT, "Stop", "InstanceID" to "7")))
        assertEquals(200, transport("SetAVTransportURI", "CurrentURI" to "http://a/1.mp4").status)
        assertEquals(717, code(transport("Play", "Speed" to "2")))
        assertEquals(710, code(transport("Seek", "Unit" to "X_FRAME", "Target" to "1")))
        assertEquals(711, code(transport("Seek", "Unit" to "REL_TIME", "Target" to "abc")))
        assertEquals(402, code(transport("Seek", "Unit" to "REL_TIME")))
        assertEquals(711, code(transport("Previous")))
        assertEquals(711, code(transport("Next")))
        assertEquals(702, code(call(UpnpService.RENDERING_CONTROL, "GetVolume", "InstanceID" to "1")))
        assertEquals(402, code(rendering("SetVolume", "DesiredVolume" to "大")))
        assertEquals(701, code(rendering("SelectPreset", "PresetName" to "x")))
        assertEquals(706, code(call(UpnpService.CONNECTION_MANAGER, "GetCurrentConnectionInfo", "ConnectionID" to "3")))
    }

    @Test
    fun `音量和静音`() {
        assertEquals("40", rendering("GetVolume")["CurrentVolume"])
        assertEquals(200, rendering("SetVolume", "DesiredVolume" to "55").status)
        assertEquals(55, volume.volume)
        rendering("SetVolume", "DesiredVolume" to "300")
        assertEquals(100, volume.volume)
        rendering("SetMute", "DesiredMute" to "true")
        assertEquals("1", rendering("GetMute")["CurrentMute"])
        rendering("SetMute", "DesiredMute" to "0")
        assertFalse(volume.muted)
        assertEquals(4, control.volumeChanges.value)
    }

    @Test
    fun `订阅事件，先回应再发全部状态`() {
        val path = UpnpService.AV_TRANSPORT.eventPath
        val answer =
            request(
                "SUBSCRIBE $path HTTP/1.1\r\nCALLBACK: <http://192.168.1.20:5000/e>\r\nNT: upnp:event\r\n" +
                    "TIMEOUT: Second-300\r\n\r\n",
            )
        assertEquals(200, answer.status)
        assertTrue(answer.headers.contains("\r\nSID: uuid:sub\r\n"))
        assertTrue(answer.headers.contains("\r\nTIMEOUT: Second-300\r\n"))
        val change = XmlReader.parse(XmlReader.parse(events.single())!!.find("LastChange")!!.text)!!
        assertEquals("NO_MEDIA_PRESENT", change.find("TransportState")!!.attributes["val"])

        assertEquals(200, request("SUBSCRIBE $path HTTP/1.1\r\nSID: uuid:sub\r\nTIMEOUT: Second-300\r\n\r\n").status)
        assertEquals(412, request("SUBSCRIBE $path HTTP/1.1\r\nSID: uuid:other\r\n\r\n").status)
        assertEquals(400, request("SUBSCRIBE $path HTTP/1.1\r\nSID: uuid:sub\r\nNT: upnp:event\r\n\r\n").status)
        assertEquals(
            412,
            request("SUBSCRIBE $path HTTP/1.1\r\nCALLBACK: <http://192.168.1.1/e>\r\nNT: upnp:event\r\n\r\n").status,
        )
        assertEquals(412, request("SUBSCRIBE $path HTTP/1.1\r\nCALLBACK: <http://192.168.1.20:5000/e>\r\n\r\n").status)
        assertEquals(404, request("SUBSCRIBE /x HTTP/1.1\r\nSID: uuid:sub\r\n\r\n").status)
        assertEquals(200, request("UNSUBSCRIBE $path HTTP/1.1\r\nSID: uuid:sub\r\n\r\n").status)
        assertEquals(412, request("UNSUBSCRIBE $path HTTP/1.1\r\nSID: uuid:sub\r\n\r\n").status)
        assertEquals(1, events.size)
    }

    @Test
    fun `事件里的标题和地址转义了两层，读得回来`() {
        transport(
            "SetAVTransportURI",
            "CurrentURI" to "http://a/1.mp4?a=1&b=\"2\"",
            "CurrentURIMetaData" to "<D><item><title>a\"&lt;b</title></item></D>",
        )
        val body = control.events(UpnpService.AV_TRANSPORT).getValue("LastChange")
        val change = XmlReader.parse(body)!!
        assertEquals("http://a/1.mp4?a=1&b=\"2\"", change.find("AVTransportURI")!!.attributes["val"])
        assertEquals(
            "<D><item><title>a\"&lt;b</title></item></D>",
            change.find("CurrentTrackMetaData")!!.attributes["val"],
        )
        val rendering = XmlReader.parse(control.events(UpnpService.RENDERING_CONTROL).getValue("LastChange"))!!
        assertEquals(mapOf("channel" to "Master", "val" to "40"), rendering.find("Volume")!!.attributes)
    }

    @Test
    fun `网页发来的、太大的、写坏的请求不理`() {
        val path = UpnpService.AV_TRANSPORT.controlPath
        assertEquals(403, post(UpnpService.AV_TRANSPORT, "x", "Origin: http://evil.example\r\n").status)
        assertEquals(403, request("GET /description.xml HTTP/1.1\r\nHost: evil.example\r\n\r\n").status)
        assertEquals(411, request("POST $path HTTP/1.1\r\n\r\n").status)
        assertEquals(413, request("POST $path HTTP/1.1\r\nContent-Length: 10000000\r\n\r\n").status)
        assertEquals(413, request("POST $path HTTP/1.1\r\nContent-Length: -1\r\n\r\n").status)
        assertEquals(400, request("POST $path HTTP/1.1\r\nContent-Length: 100\r\n\r\n<a/>").status)
        assertEquals(
            400,
            post(UpnpService.AV_TRANSPORT, "<!DOCTYPE a><Envelope><Body><Stop/></Body></Envelope>").status,
        )
        assertEquals(404, request("POST /x HTTP/1.1\r\nContent-Length: 0\r\n\r\n").status)
        assertEquals(404, request("GET /../etc HTTP/1.1\r\n\r\n").status)
        assertEquals(405, request("DELETE /description.xml HTTP/1.1\r\n\r\n").status)
        assertEquals(400, request("乱码").status)
    }

    @Test
    fun `真的开一个端口，停下后就连不上了`() {
        server.start()
        val port = server.port!!
        val answer = Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
            socket.getOutputStream().write("GET /description.xml HTTP/1.1\r\n\r\n".toByteArray())
            socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
        assertTrue(answer, answer.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(answer.endsWith("</root>"))
        server.stop()
        assertNull(server.port)
        // 正在等连接的线程放手之前，系统还会接一下连接，机器忙时要等一会儿
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (canConnect(port) && System.nanoTime() < deadline) Thread.sleep(10)
        assertFalse(canConnect(port))
    }

    private fun canConnect(port: Int): Boolean =
        runCatching { Socket(InetAddress.getLoopbackAddress(), port).close() }.isSuccess
}
