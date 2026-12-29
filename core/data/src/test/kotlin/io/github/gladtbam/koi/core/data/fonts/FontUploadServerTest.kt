package io.github.gladtbam.koi.core.data.fonts

import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontUploadServerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy { ImportedFonts(File(folder.root, "fonts"), File(folder.root, ".staging")) }
    private val server by lazy { FontUploadServer(store, File(folder.root, "upload")) }

    private fun request(raw: ByteArray): String {
        val out = ByteArrayOutputStream()
        server.handle(ByteArrayInputStream(raw), out)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun get(path: String, acceptLanguage: String? = null) = request(
        (
            "GET $path HTTP/1.1\r\nHost: 192.168.1.20:8790\r\n" + (
                acceptLanguage?.let { "Accept-Language: $it\r\n" } ?: ""
                ) + "\r\n"
            ).toByteArray(),
    )

    private fun post(
        path: String,
        files: List<Pair<String, ByteArray>>,
        expectContinue: Boolean = false,
        acceptLanguage: String? = null,
    ): String {
        val boundary = "----b0undary"
        val body = ByteArrayOutputStream().apply {
            files.forEach { (name, bytes) ->
                write(
                    (
                        "--$boundary\r\nContent-Disposition: form-data; name=\"fonts\"; " +
                            "filename=\"$name\"\r\n"
                        ).toByteArray(),
                )
                write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
                write(bytes)
                write("\r\n".toByteArray())
            }
            write("--$boundary--\r\n".toByteArray())
        }.toByteArray()
        val head =
            "POST $path HTTP/1.1\r\nHost: 192.168.1.20:8790\r\n" +
                "Content-Type: multipart/form-data; boundary=$boundary\r\n" +
                "Content-Length: ${body.size}\r\n" + (if (expectContinue) "Expect: 100-continue\r\n" else "") +
                (acceptLanguage?.let { "Accept-Language: $it\r\n" } ?: "") + "\r\n"
        return request(head.toByteArray() + body)
    }

    @Test
    fun `别的地址什么都不给`() {
        assertTrue(get("/other").startsWith("HTTP/1.1 404"))
        assertTrue(post("/other/upload", listOf("a.ttf" to testFont("A"))).startsWith("HTTP/1.1 404"))
        assertTrue(get("/upload").startsWith("HTTP/1.1 404"))
        assertEquals(null, store.fonts.value)
    }

    @Test
    fun `打开页面`() {
        val page = get("/")
        assertTrue(page.startsWith("HTTP/1.1 200"))
        assertTrue(page.contains("enctype=\"multipart/form-data\""))
        assertTrue(page.contains("<html lang=\"en\">"))
        assertTrue(page.contains("0 fonts imported on the TV"))
    }

    @Test
    fun `上传字体，结果显示在页面上`() {
        val response = post(
            "/upload",
            listOf("思源黑体.otf" to testFont("Source Han Sans"), "x.txt" to "hi".toByteArray()),
            expectContinue = true,
            acceptLanguage = "zh-CN,zh;q=0.9,en;q=0.8",
        )
        assertTrue(response.startsWith("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200"))
        assertTrue(response.contains("已导入 1 个字体"))
        assertTrue(response.contains("Source Han Sans Regular"))
        assertTrue(response.contains("x.txt：不是字体文件"))
        assertEquals(listOf("思源黑体.otf"), store.fonts.value!!.map { it.fileName })
        assertEquals(emptyList<String>(), File(folder.root, "upload").list()!!.toList())
    }

    @Test
    fun `英文浏览器看到英文结果`() {
        val response =
            post("/upload", listOf("x.txt" to "hi".toByteArray()), acceptLanguage = "en-US,en;q=0.9,zh;q=0.8")
        assertTrue(response.contains("<html lang=\"en\">"))
        assertTrue(response.contains("x.txt: not a font file"))
    }

    @Test
    fun `按浏览器最想要的语言选页面语言`() {
        assertEquals(PageLanguage.ZH, PageLanguage.fromAcceptLanguage("zh-CN,zh;q=0.9,en;q=0.8"))
        assertEquals(PageLanguage.ZH_HANT, PageLanguage.fromAcceptLanguage("zh-Hant-TW"))
        assertEquals(PageLanguage.ZH, PageLanguage.fromAcceptLanguage("en;q=0.5, zh"))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage("en-US,en;q=0.9,zh;q=0.8"))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage("ja,zh;q=0.8"))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage("zh;q=0, en"))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage("zhx"))
        assertEquals(PageLanguage.ZH_HANT, PageLanguage.fromAcceptLanguage("zh-TW,zh;q=0.9,en;q=0.8"))
        assertEquals(PageLanguage.ZH_HANT, PageLanguage.fromAcceptLanguage("zh-Hant-HK"))
        assertEquals(PageLanguage.ZH, PageLanguage.fromAcceptLanguage("zh-Hans-HK"))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage(null))
        assertEquals(PageLanguage.EN, PageLanguage.fromAcceptLanguage(""))
    }

    @Test
    fun `别的网站不能往这里提交，自己的表单可以`() {
        fun post(origin: String) = request(
            (
                "POST /upload HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nOrigin: $origin\r\nContent-Length: 2\r\n\r\n" +
                    "hi"
                ).toByteArray(),
        )
        assertTrue(post("https://evil.example.com").startsWith("HTTP/1.1 403"))
        assertTrue(post("null").startsWith("HTTP/1.1 403"))
        // 来源没问题，接着看内容，这里不是表单
        assertTrue(post("http://192.168.1.20:8790").startsWith("HTTP/1.1 400"))
    }

    @Test
    fun `用域名打开时不理，只认 IP 地址`() {
        fun open(host: String) = request("GET / HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray())
        assertTrue(open("evil.example.com:8790").startsWith("HTTP/1.1 403"))
        assertTrue(open("192.168.1.20.evil.example.com").startsWith("HTTP/1.1 403"))
        assertTrue(open("192.168.1.20").startsWith("HTTP/1.1 200"))
        assertTrue(open("[fe80::1]:8790").startsWith("HTTP/1.1 200"))
        // 来源和域名对得上也不行
        val post = request(
            (
                "POST /upload HTTP/1.1\r\nHost: evil.example.com:8790\r\nOrigin: http://evil.example.com:8790\r\n" +
                    "Content-Length: 2\r\n\r\nhi"
                ).toByteArray(),
        )
        assertTrue(post.startsWith("HTTP/1.1 403"))
    }

    @Test
    fun `没收完就回应时把剩下的读掉`() {
        val head = "POST /nowhere HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nContent-Length: 5\r\n\r\n"
        val input = ByteArrayInputStream((head + "hello" + "next").toByteArray())
        val out = ByteArrayOutputStream()
        server.handle(input, out)
        assertTrue(out.toString(Charsets.UTF_8.name()).startsWith("HTTP/1.1 404"))
        // 只读这个请求的
        assertEquals(4, input.available())
    }

    @Test
    fun `不是表单上传`() {
        val response = request("POST /upload HTTP/1.1\r\nContent-Length: 2\r\n\r\nhi".toByteArray())
        assertTrue(response.startsWith("HTTP/1.1 400"))
    }

    @Test
    fun `分隔符太长时当作不是表单上传，不抛异常`() {
        val boundary = "a".repeat(201)
        val response = request(
            (
                "POST /upload HTTP/1.1\r\nContent-Type: multipart/form-data; boundary=$boundary\r\n" +
                    "Content-Length: 2\r\n\r\nhi"
                ).toByteArray(),
        )
        assertTrue(response.startsWith("HTTP/1.1 400"))
    }

    @Test
    fun `存储空间不够时说明原因，不是“上传中断”`() {
        val full = FontUploadServer(store, File(folder.root, "upload")) { 1024 }
        val boundary = "b"
        val body = "--$boundary\r\nContent-Disposition: form-data; name=\"fonts\"; filename=\"a.ttf\"\r\n\r\nabc\r\n" +
            "--$boundary--\r\n"
        val out = ByteArrayOutputStream()
        full.handle(
            ByteArrayInputStream(
                (
                    "POST /upload HTTP/1.1\r\nHost: 192.168.1.20:8790\r\n" +
                        "Content-Type: multipart/form-data; boundary=$boundary\r\n" +
                        "Accept-Language: zh-CN\r\nContent-Length: ${body.length}\r\n\r\n$body"
                    ).toByteArray(),
            ),
            out,
        )
        val response = out.toString(Charsets.UTF_8.name())
        assertTrue(response.startsWith("HTTP/1.1 507"))
        assertTrue(response.contains("电视存储空间不足"))
    }

    @Test
    fun `一次传得太多时停下`() {
        val files = List(LanServer.MAX_PARTS + 1) { "$it.txt" to ByteArray(0) }
        assertTrue(post("/upload", files, acceptLanguage = "zh-CN").contains("一次最多上传 500 个文件"))
    }

    @Test
    fun `只理局域网里的设备`() {
        fun lan(address: String) = LanServer.isLanPeer(InetAddress.getByName(address))
        for (address in listOf(
            "192.168.1.20", "10.0.0.5", "172.20.1.1", "127.0.0.1", "169.254.3.4", "100.101.1.2", "fe80::1", "fd00::1",
            "::1",
        )) {
            assertTrue(address, lan(address))
        }
        for (address in listOf("8.8.8.8", "100.128.0.1", "2408:8207::1", "2001:db8::1")) {
            assertFalse(
                address,
                lan(address),
            )
        }
    }

    @Test
    fun `页面关掉后不再收，没收完的不算数`() {
        File(folder.root, "upload").mkdirs()
        val leftover = File(folder.root, "upload/upload1.tmp").apply { writeText("上次留下的") }
        server.start()
        try {
            assertFalse(leftover.exists())
            Socket("127.0.0.1", checkNotNull(server.port)).use { socket ->
                socket.soTimeout = 5_000
                val font = testFont("A")
                val body =
                    "--b\r\nContent-Disposition: form-data; name=\"fonts\"; filename=\"a.ttf\"\r\n\r\n".toByteArray() +
                        font +
                        "\r\n--b--\r\n".toByteArray()
                val head = "POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                    "Content-Type: multipart/form-data; boundary=b\r\nContent-Length: ${body.size}\r\n\r\n"
                socket.getOutputStream().run {
                    write(head.toByteArray())
                    write(body, 0, body.size / 2)
                    flush()
                }
                Thread.sleep(200)
                server.stop()
                try {
                    socket.getOutputStream().write(body, body.size / 2, body.size - body.size / 2)
                } catch (_: IOException) {
                    // 已经断开
                }
                val response = try {
                    socket.getInputStream().readBytes().decodeToString()
                } catch (_: IOException) {
                    ""
                }
                assertFalse(response.startsWith("HTTP/1.1 200"))
            }
        } finally {
            server.stop()
        }
        assertEquals(null, store.fonts.value)
    }
}
