package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.dlna.CastRenderer
import io.github.gladtbam.koi.core.data.dlna.DlnaHttpServer
import io.github.gladtbam.koi.core.data.dlna.EventSubscriptions
import io.github.gladtbam.koi.core.data.dlna.RendererControl
import io.github.gladtbam.koi.core.data.dlna.RendererDevice
import io.github.gladtbam.koi.core.data.dlna.RendererVolume
import io.github.gladtbam.koi.core.data.dlna.Ssdp
import io.github.gladtbam.koi.core.data.dlna.UpnpService
import io.github.gladtbam.koi.core.data.dlna.XmlReader
import io.github.gladtbam.koi.core.data.dlna.xmlEscape
import io.github.gladtbam.koi.core.data.fonts.FontUploadServer
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.data.fonts.testFont
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.MultipartReader
import io.github.gladtbam.koi.core.data.login.PhoneLoginResult
import io.github.gladtbam.koi.core.data.login.PhoneLoginServer
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleText
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUploadServer
import io.github.gladtbam.koi.core.fonts.FontFileInfo
import io.github.gladtbam.koi.core.testing.checkMangled
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.lang.management.ManagementFactory
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 局域网里谁都能发来的请求，和用户从别处拿来的文件，坏成什么样都不能让 Koi 崩溃、卡住或者占满内存。
 *
 * 处理请求的线程上，IOException 是连接断开，其他异常会让整个应用退出（或者靠外面兜底，手机上看不到原因）。
 */
class BrokenInputTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun upload(name: String, content: ByteArray): ByteArray {
        val body =
            (
                "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n" +
                    "Content-Type: application/octet-stream\r\n\r\n"
                ).toByteArray() +
                content + "\r\n--b--\r\n".toByteArray()
        return (
            "POST /upload HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nOrigin: http://192.168.1.20:8790\r\n" +
                "Accept-Language: zh-CN,en;q=0.8\r\n" +
                "Content-Type: multipart/form-data; boundary=b\r\nContent-Length: ${body.size}\r\n\r\n"
            ).toByteArray() + body
    }

    private fun LanServer.send(raw: ByteArray) = try {
        handle(ByteArrayInputStream(raw), ByteArrayOutputStream())
    } catch (_: IOException) {
        // 和连接断开一样
    }

    @Test(timeout = 120_000)
    fun `手机网页收到的请求`() {
        val subtitles =
            SubtitleUploadServer(
                LocalSubtitles(File(folder.root, "subtitles"), io = EmptyCoroutineContext),
                File(folder.root, "u1"),
            )
        subtitles.target = SubtitleUploadServer.Target(SubtitleItem("server", "e1"), "某部剧")
        checkMangled(listOf(upload("字幕.zh.srt", SRT.toByteArray()), upload("a.ass", ASS.toByteArray()))) {
            subtitles.send(it)
        }

        val fonts =
            FontUploadServer(
                ImportedFonts(File(folder.root, "fonts"), File(folder.root, ".staging")),
                File(folder.root, "u2"),
            )
        checkMangled(
            listOf(
                upload("a.ttf", testFont("某字体")),
                upload("包.zip", zip("a.ttf" to testFont("A"), "说明.txt" to ByteArray(99))),
            ),
        ) { fonts.send(it) }

        val login = PhoneLoginServer(File(folder.root, "u3")).apply { signIn = { PhoneLoginResult.AskingAddress } }
        val form = "address=http%3A%2F%2Fnas%3A8096&username=%E5%B0%8F%E6%98%8E&password=a%26b&" +
            "headers=X-Key%3A+k%0D%0ACookie%3A+c"
        val submit = "POST /login HTTP/1.1\r\nHost: 192.168.1.20:8790\r\n" +
            "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${form.length}\r\n\r\n$form"
        checkMangled(listOf(submit.toByteArray())) { login.send(it) }
    }

    @Test(timeout = 60_000)
    fun `很长的文件名`() {
        // 整个头最多 8 KB
        for (name in listOf(
            "a".repeat(8_000),
            "\\\"".repeat(4_000),
            "\\".repeat(7_999),
            "%22".repeat(2_600),
            "\"".repeat(8_000),
        )) {
            MultipartReader.fileNameOf("form-data; name=\"file\"; filename=\"$name\"")
            MultipartReader.fileNameOf("form-data; name=\"file\"; filename=\"$name")
            MultipartReader.fileNameOf("form-data; name=\"file\"; filename=$name")
        }
        assertEquals("a".repeat(8_000), MultipartReader.fileNameOf("form-data; filename=\"${"a".repeat(8_000)}\""))
    }

    private class Volume : RendererVolume {
        override var volume = 40
        override var muted = false
    }

    @Test(timeout = 120_000)
    fun `投屏收到的请求`() {
        val renderer = CastRenderer { 0L }
        val control = RendererControl(renderer, Volume())
        val phone = InetAddress.getByName("192.168.1.20")
        val server =
            DlnaHttpServer(
                RendererDevice("uuid", "电视", "1", "12"),
                control,
                EventSubscriptions({ _, _, _ -> true }, { 0L }, { "sub" }),
                0,
            )

        fun call(service: UpnpService, action: String, vararg arguments: Pair<String, String>): ByteArray {
            val inner = arguments.joinToString("") { (name, value) -> "<$name>${xmlEscape(value)}</$name>" }
            val body =
                "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
                    "<u:$action xmlns:u=\"${service.type}\"><InstanceID>0</InstanceID>$inner</u:$action></s:Body>" +
                    "</s:Envelope>"
            return (
                "POST ${service.controlPath} HTTP/1.1\r\nHost: 192.168.1.9:49790\r\n" +
                    "Content-Length: ${body.toByteArray().size}\r\n\r\n$body"
                ).toByteArray()
        }

        val transport = UpnpService.AV_TRANSPORT
        val requests = listOf(
            call(
                transport,
                "SetAVTransportURI",
                "CurrentURI" to "http://192.168.1.20:8080/a b/视频.mp4?x=1&y=2",
                "CurrentURIMetaData" to DIDL,
            ),
            call(transport, "Seek", "Unit" to "REL_TIME", "Target" to "01:02:03.500"),
            call(transport, "GetPositionInfo"),
            call(UpnpService.RENDERING_CONTROL, "SetVolume", "Channel" to "Master", "DesiredVolume" to "30"),
            (
                "SUBSCRIBE ${transport.eventPath} HTTP/1.1\r\nHost: 192.168.1.9:49790\r\n" +
                    "CALLBACK: <http://192.168.1.20:4000/e>\r\nNT: upnp:event\r\nTIMEOUT: Second-1800\r\n\r\n"
                ).toByteArray(),
        )
        checkMangled(requests) { raw ->
            try {
                val response = server.handle(phone, ByteArrayInputStream(raw))
                response.writeTo(ByteArrayOutputStream())
                response.afterwards?.invoke()
            } catch (_: IOException) {
            }
        }
        checkMangled(listOf(DIDL.toByteArray())) { XmlReader.parse(String(it))?.find("title") }
        val search =
            (
                "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 3\r\n" +
                    "ST: ssdp:all\r\n\r\n"
                ).toByteArray()
        checkMangled(listOf(search)) { Ssdp.searchTarget(it, it.size) }
    }

    @Test(timeout = 60_000)
    fun `特意写得很难读的 XML`() {
        val size = 120_000
        val hard = listOf(
            "<a>".repeat(size / 3), "<a " + "b='&' ".repeat(size / 6) + ">", "<a>" + "&".repeat(size) + "</a>",
            "<a>" + "&#".repeat(size / 2) + "</a>",
            "<a>" + "<!--".repeat(size / 4), "<a>" + "<![CDATA[".repeat(size / 9),
            "<a>" + "<b/>".repeat(size / 4) + "</a>",
            "<" + "a".repeat(size),
            "<?".repeat(size / 2),
            "<a b='" + "<".repeat(size) + "'/>",
        )
        for (xml in hard) {
            val millis = cpuMillis { XmlReader.parse(xml)?.find("nothing") }
            assertTrue("${xml.take(20)} 用了 $millis 毫秒", millis < 1_000)
        }
    }

    @Test(timeout = 120_000)
    fun `字幕文件`() {
        val file = folder.newFile()
        val out = folder.newFile()
        val samples = listOf(
            SRT.toByteArray(),
            ASS.toByteArray(Charsets.UTF_16LE),
            ASS.toByteArray(charset("GBK")),
            SRT.toByteArray(charset("Big5")),
            byteArrayOf(-1, -2) + SRT.toByteArray(Charsets.UTF_16LE),
        )
        checkMangled(samples, rounds = 500) { bytes ->
            file.writeBytes(bytes)
            val encoding = SubtitleText.detect(file) ?: return@checkMangled
            SubtitleText.formatOf(encoding.head)
            SubtitleText.writeUtf8(file, encoding, out)
        }
    }

    @Test(timeout = 120_000)
    fun `字体文件`() {
        val file = folder.newFile()
        checkMangled(listOf(testFont("某字体"), collection(3))) {
            file.writeBytes(it)
            FontFileInfo.read(file)
        }
    }

    /** 每个字形都说有几万张表，指向同一处，只有最后一张是名字表：读得完，但要几千万次读取。 */
    @Test(timeout = 60_000)
    fun `表特别多的字体集不会读很久`() {
        val faces = 64
        val tables = 0xFFFF
        val nameTable = 12 + faces * 4 + 12 + tables * 16
        val font = testFont("字体集")
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(0x74746366)
            writeInt(0x00010000)
            writeInt(faces)
            repeat(faces) { writeInt(12 + faces * 4) }
            writeInt(0x00010000)
            writeShort(tables)
            write(ByteArray(6 + (tables - 1) * 16))
            writeInt(0x6E616D65)
            writeInt(0)
            writeInt(nameTable)
            writeInt(0)
            write(font, 28, font.size - 28)
        }
        val file = folder.newFile().apply { writeBytes(bytes.toByteArray()) }
        val millis = cpuMillis { FontFileInfo.read(file) }
        assertTrue("用了 $millis 毫秒", millis < 500)
    }

    /** 这个线程自己用了多久：几个模块的测试同时跑时，等别人的时间不算。 */
    private fun cpuMillis(block: () -> Unit): Long {
        val threads = ManagementFactory.getThreadMXBean()
        val started = threads.currentThreadCpuTime
        block()
        return (threads.currentThreadCpuTime - started) / 1_000_000
    }

    private fun collection(faces: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(0x74746366)
            writeInt(0x00010000)
            writeInt(faces)
            repeat(faces) { writeInt(12 + faces * 4) }
        }
        val font = testFont("字体集")
        // 表的位置从文件开头算起
        val shift = 12 + faces * 4
        val moved = font.copyOf().also { it[12 + 11] = (it[12 + 11] + shift).toByte() }
        return bytes.toByteArray() + moved
    }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private companion object {
        const val SRT = "1\r\n00:00:01,000 --> 00:00:03,500\r\n你好，世界\r\n\r\n2\r\n00:00:04,000 --> 00:00:05,000\r\n" +
            "這是第二句\r\n"
        const val ASS =
            "[Script Info]\nScriptType: v4.00+\nPlayResX: 1920\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize\n" +
                "Style: Default,方正准圆,60\n\n" +
                "[Events]\nFormat: Layer, Start, End, Style, Text\n" +
                "Dialogue: 0,0:00:01.00,0:00:03.50,Default,{\\pos(100,200)}你好，世界\n"
        const val DIDL =
            "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><item id=\"0\" parentID=\"-1\">" +
                "<dc:title>第 1 集 &amp; 更多</dc:title><upnp:class>object.item.videoItem</upnp:class>" +
                "<res protocolInfo=\"http-get:*:video/mp4:*\" duration=\"0:24:00.000\">" +
                "http://192.168.1.20/a.mp4</res></item></DIDL-Lite>"
    }
}
