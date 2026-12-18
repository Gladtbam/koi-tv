package io.github.gladtbam.koi.core.data.fonts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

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

    private fun get(path: String) = request("GET $path HTTP/1.1\r\nHost: tv\r\n\r\n".toByteArray())

    private fun post(path: String, files: List<Pair<String, ByteArray>>, expectContinue: Boolean = false): String {
        val boundary = "----b0undary"
        val body = ByteArrayOutputStream().apply {
            files.forEach { (name, bytes) ->
                write("--$boundary\r\nContent-Disposition: form-data; name=\"fonts\"; filename=\"$name\"\r\n".toByteArray())
                write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
                write(bytes)
                write("\r\n".toByteArray())
            }
            write("--$boundary--\r\n".toByteArray())
        }.toByteArray()
        val head = "POST $path HTTP/1.1\r\nHost: tv\r\nContent-Type: multipart/form-data; boundary=$boundary\r\n" +
            "Content-Length: ${body.size}\r\n" + (if (expectContinue) "Expect: 100-continue\r\n" else "") + "\r\n"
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
        assertTrue(page.contains("电视上已导入 0 个字体"))
    }

    @Test
    fun `上传字体，结果显示在页面上`() {
        val response = post(
            "/upload",
            listOf("思源黑体.otf" to testFont("Source Han Sans"), "x.txt" to "hi".toByteArray()),
            expectContinue = true,
        )
        assertTrue(response.startsWith("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200"))
        assertTrue(response.contains("导入了 1 个字体"))
        assertTrue(response.contains("Source Han Sans Regular"))
        assertTrue(response.contains("x.txt：不是字体文件"))
        assertEquals(listOf("思源黑体.otf"), store.fonts.value!!.map { it.fileName })
        assertEquals(emptyList<String>(), File(folder.root, "upload").list()!!.toList())
    }

    @Test
    fun `不是表单上传`() {
        val response = request("POST /upload HTTP/1.1\r\nContent-Length: 2\r\n\r\nhi".toByteArray())
        assertTrue(response.startsWith("HTTP/1.1 400"))
    }
}
