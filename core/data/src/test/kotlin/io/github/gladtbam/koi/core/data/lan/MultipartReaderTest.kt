package io.github.gladtbam.koi.core.data.lan

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultipartReaderTest {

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

    private fun readAll(input: InputStream): List<Pair<String?, ByteArray>> {
        val reader = MultipartReader(input, boundary)
        val parts = mutableListOf<Pair<String?, ByteArray>>()
        while (true) {
            val headers = reader.nextPart() ?: break
            val out = ByteArrayOutputStream()
            reader.copyBody(out, Long.MAX_VALUE)
            parts += headers["content-disposition"]?.let(MultipartReader::fileNameOf) to out.toByteArray()
        }
        return parts
    }

    @Test
    fun `读出每个文件，分隔符被拆开读也没关系`() {
        // 内容里有分隔符的前半截（完整的分隔符浏览器保证不会出现在内容里）
        val tricky =
            "a\r\n--${boundary.dropLast(1)}\r\n--\r".toByteArray() + ByteArray(70_000) { (it % 251).toByte() } +
                "\r\n--${boundary.take(5)}".toByteArray()
        val bytes = body(
            """Content-Disposition: form-data; name="fonts"; filename="方正兰亭黑.ttf"""" to tricky,
            """Content-Disposition: form-data; name="note"""" to "hello".toByteArray(),
            """Content-Disposition: form-data; name="fonts"; filename="empty.otf"""" to ByteArray(0),
        )
        for (input in listOf(ByteArrayInputStream(bytes), Trickle(bytes))) {
            val parts = readAll(input)
            assertEquals(listOf("方正兰亭黑.ttf", null, "empty.otf"), parts.map { it.first })
            assertArrayEquals(tricky, parts[0].second)
            assertArrayEquals("hello".toByteArray(), parts[1].second)
            assertEquals(0, parts[2].second.size)
        }
    }

    @Test
    fun `没读的内容自动跳过，第一个分隔符前的内容不要`() {
        val bytes = "preamble\r\n".toByteArray() + body(
            """Content-Disposition: form-data; filename="a.ttf"""" to ByteArray(10),
            """Content-Disposition: form-data; filename="b.ttf"""" to ByteArray(3),
        )
        val reader = MultipartReader(ByteArrayInputStream(bytes), boundary)
        assertEquals("a.ttf", reader.nextPart()!!["content-disposition"]?.let(MultipartReader::fileNameOf))
        assertEquals("b.ttf", reader.nextPart()!!["content-disposition"]?.let(MultipartReader::fileNameOf))
        assertEquals(3L, reader.copyBody(null, Long.MAX_VALUE))
        assertNull(reader.nextPart())
    }

    @Test(expected = MultipartReader.TooLargeException::class)
    fun `超过上限时停下`() {
        val reader = MultipartReader(
            ByteArrayInputStream(body("""Content-Disposition: form-data; filename="a.ttf"""" to ByteArray(100))),
            boundary,
        )
        reader.nextPart()
        reader.copyBody(null, 99)
    }

    @Test(expected = java.io.IOException::class)
    fun `请求不完整时报错`() {
        val bytes = body("""Content-Disposition: form-data; filename="a.ttf"""" to ByteArray(100))
        val reader = MultipartReader(ByteArrayInputStream(bytes.copyOf(60)), boundary)
        reader.nextPart()
        reader.copyBody(null, Long.MAX_VALUE)
    }

    @Test
    fun `从请求头里取分隔符和文件名`() {
        assertEquals("abc", MultipartReader.boundaryOf("multipart/form-data; boundary=abc"))
        assertEquals("a b", MultipartReader.boundaryOf("Multipart/Form-Data; charset=utf-8; boundary=\"a b\""))
        assertNull(MultipartReader.boundaryOf("application/x-www-form-urlencoded"))
        assertEquals("引号\"名.ttf", MultipartReader.fileNameOf("""form-data; name="fonts"; filename="引号%22名.ttf""""))
        assertEquals("plain.otf", MultipartReader.fileNameOf("form-data; name=fonts; filename=plain.otf"))
        assertNull(MultipartReader.fileNameOf("""form-data; name="note""""))
        assertNull(MultipartReader.fileNameOf("""form-data; name="fonts"; filename="""""))
    }
}
