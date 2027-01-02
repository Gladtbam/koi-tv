package io.github.gladtbam.koi.core.data.lan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReceiveFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val boundary = "----KoiBoundary7MA4YWxk"

    private fun body(vararg parts: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { (headers, content) ->
            out.write("--$boundary\r\n$headers\r\n\r\n".toByteArray(Charsets.UTF_8))
            out.write(content)
            out.write("\r\n".toByteArray())
        }
        out.write("--$boundary--\r\n".toByteArray())
        return out.toByteArray()
    }

    /** 每次只给几个字节，分隔符会被拆在两次读取之间。 */
    private class Trickle(bytes: ByteArray) : InputStream() {
        private val input = ByteArrayInputStream(bytes)
        private var turn = 0
        override fun read(): Int = input.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, minOf(len, 1 + turn++ % 7))
    }

    private val server by lazy {
        object : LanServer("测试", folder.root) {
            override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) = false
        }
    }

    private val received = mutableListOf<Pair<String, ByteArray>>()

    private fun receive(bytes: ByteArray, input: InputStream = ByteArrayInputStream(bytes), maxFile: Long = 1 shl 20) =
        server.receiveFiles(
            LanServer.Request(
                "POST",
                "/upload",
                mapOf(
                    "content-length" to bytes.size.toString(),
                    "content-type" to "multipart/form-data; boundary=$boundary",
                ),
            ),
            input,
            ByteArrayOutputStream(),
            maxTotalBytes = 1 shl 21,
            maxFileBytes = maxFile,
        ) { name, file -> received += name to file.readBytes() }

    @Test
    fun `收下每个文件，分隔符被拆开读也没关系`() {
        // 内容里有分隔符的前半截（完整的分隔符浏览器保证不会出现在内容里）
        val tricky =
            "a\r\n--${boundary.dropLast(1)}\r\n--\r".toByteArray() + ByteArray(70_000) { (it % 251).toByte() } +
                "\r\n--${boundary.take(5)}".toByteArray()
        val bytes = "preamble\r\n".toByteArray() + body(
            """Content-Disposition: form-data; name="fonts"; filename="方正兰亭黑.ttf"""" to tricky,
            """Content-Disposition: form-data; name="note"""" to "hello".toByteArray(),
            """Content-Disposition: form-data; name="fonts"; filename="empty.otf"""" to ByteArray(0),
        )
        for (input in listOf(ByteArrayInputStream(bytes), Trickle(bytes))) {
            received.clear()
            assertNull(receive(bytes, input))
            assertEquals(listOf("方正兰亭黑.ttf", "empty.otf"), received.map { it.first })
            assertArrayEquals(tricky, received[0].second)
            assertEquals(0, received[1].second.size)
        }
        assertEquals("临时文件都删掉了", emptyList<String>(), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `一个文件超过上限时停下，前面收完的还在`() {
        val bytes = body(
            """Content-Disposition: form-data; filename="a.ttf"""" to ByteArray(99),
            """Content-Disposition: form-data; filename="b.ttf"""" to ByteArray(100),
        )
        assertEquals(UploadProblem.TOO_LARGE, receive(bytes, maxFile = 99))
        assertEquals(listOf("a.ttf"), received.map { it.first })
    }

    @Test
    fun `请求不完整时算中断`() {
        val bytes = body("""Content-Disposition: form-data; filename="a.ttf"""" to ByteArray(100))
        for (length in listOf(0, 60, bytes.size - 40)) {
            assertEquals(
                "$length",
                UploadProblem.INTERRUPTED,
                receive(bytes, ByteArrayInputStream(bytes.copyOf(length))),
            )
        }
        assertEquals(emptyList<String>(), received.map { it.first })
    }

    @Test
    fun `从请求头里取分隔符和文件名`() {
        assertEquals("abc", multipartBoundary("multipart/form-data; boundary=abc"))
        assertEquals("a b", multipartBoundary("Multipart/Form-Data; charset=utf-8; boundary=\"a b\""))
        assertNull(multipartBoundary("application/x-www-form-urlencoded"))
        assertEquals("引号\"名.ttf", uploadedFileName("""form-data; name="fonts"; filename="引号%22名.ttf""""))
        assertEquals("plain.otf", uploadedFileName("form-data; name=fonts; filename=plain.otf"))
        assertNull(uploadedFileName("""form-data; name="note""""))
        assertNull(uploadedFileName("""form-data; name="fonts"; filename="""""))
    }
}
