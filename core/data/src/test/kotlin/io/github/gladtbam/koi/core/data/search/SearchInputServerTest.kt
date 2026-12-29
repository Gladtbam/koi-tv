package io.github.gladtbam.koi.core.data.search

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchInputServerTest {

    private val server = SearchInputServer(File("unused"))

    private fun request(raw: String): String {
        val out = ByteArrayOutputStream()
        server.handle(ByteArrayInputStream(raw.toByteArray()), out)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun post(body: String, origin: String = "http://192.168.1.20:8790") = request(
        "POST /query HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nOrigin: $origin\r\nAccept-Language: zh-CN\r\n" +
            "Content-Type: application/x-www-form-urlencoded;charset=UTF-8\r\nContent-Length: ${body.length}\r\n\r\n" +
            "$body",
    )

    /** 发 [requests] 时搜索页收到的内容。 */
    private fun received(requests: () -> Unit): List<PhoneQuery> {
        val queries = mutableListOf<PhoneQuery>()
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { server.queries.collect(queries::add) }
            requests()
        }
        return queries
    }

    @Test
    fun `网页里先填好电视上现在的内容`() {
        server.current = "\"虫师\" <1>"
        val page = request("GET / HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n")
        assertTrue(page.startsWith("HTTP/1.1 200"))
        assertTrue(page.contains("value=\"&quot;虫师&quot; &lt;1&gt;\""))
    }

    @Test
    fun `脚本发来的内容交给搜索页，按搜索时标出来`() {
        val queries = received {
            assertTrue(post("text=%E8%99%AB&script=1").endsWith("\r\n\r\n"))
            post("text=%E8%99%AB%E5%B8%88&script=1&submit=1")
            // 删光了也要告诉电视
            post("text=&script=1")
        }
        assertEquals(listOf(PhoneQuery("虫", false), PhoneQuery("虫师", true), PhoneQuery("", false)), queries)
    }

    @Test
    fun `不运行脚本的浏览器提交表单后还在这一页，内容留着`() {
        var page = ""
        val queries = received { page = post("text=cs&submit=1") }
        assertEquals(listOf(PhoneQuery("cs", true)), queries)
        assertTrue(page.contains("value=\"cs\""))
    }

    @Test
    fun `去掉换行，太长的截断，别的网站提交的不收`() {
        val queries = received {
            post("text=a%0D%0Ab" + "c".repeat(200) + "&script=1")
            assertTrue(post("text=x&script=1", origin = "http://evil.example").startsWith("HTTP/1.1 403"))
            assertTrue(post("other=x").startsWith("HTTP/1.1 400"))
        }
        assertEquals(1, queries.size)
        assertEquals(100, queries.single().text.length)
        assertFalse(queries.single().text.any(Char::isISOControl))
    }
}
