package io.github.gladtbam.koi.core.data.lan

import io.github.gladtbam.koi.core.model.PhoneField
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
class PhoneInputServerTest {

    private val server = PhoneInputServer(File("unused"))

    private fun request(raw: String): String {
        val out = ByteArrayOutputStream()
        server.handle(ByteArrayInputStream(raw.toByteArray()), out)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun page() = request("GET / HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n")

    private fun post(body: String, origin: String = "http://192.168.1.20:8790") = request(
        "POST /fill HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nOrigin: $origin\r\nAccept-Language: zh-CN\r\n" +
            "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\n\r\n$body",
    )

    /** 发 [requests] 时电视收到的内容。 */
    private fun received(requests: () -> Unit): List<Map<PhoneField, String>> {
        val answers = mutableListOf<Map<PhoneField, String>>()
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { server.answers.collect(answers::add) }
            requests()
        }
        return answers
    }

    @Test
    fun `电视上已经填了什么不送到网页上，只有字幕关键词先填好`() {
        server.form = PhoneField.entries.associateWith { "现在的 $it" }
        val page = page()
        for (field in PhoneField.entries) {
            assertEquals("$field", field == PhoneField.KEYWORDS, page.contains("现在的 $field"))
        }
        assertTrue(page.contains("没有加密"))
        assertTrue(page.contains("留空的不变"))
        server.form = mapOf(PhoneField.KEYWORDS to "\"简日\" <特效>")
        assertTrue(page().contains("value=\"&quot;简日&quot; &lt;特效&gt;\""))
    }

    @Test
    fun `只收要填的输入框，没填的不算，两头的空格和换行去掉`() {
        server.form =
            mapOf(PhoneField.PROXY_ADDRESS to "", PhoneField.PROXY_USER to "", PhoneField.PROXY_PASSWORD to "")
        var page = ""
        val answers = received {
            page = post("PROXY_ADDRESS=+192.168.1.3%3A1080%0A+&PROXY_USER=&PROXY_PASSWORD=a%26b&DNS_ADDRESS=evil")
        }
        assertEquals(
            listOf(mapOf(PhoneField.PROXY_ADDRESS to "192.168.1.3:1080", PhoneField.PROXY_PASSWORD to "a&b")),
            answers,
        )
        assertTrue(page.contains("已填到电视上"))
        assertFalse("填了什么不写回网页上", page.contains("192.168.1.3:1080"))
    }

    @Test
    fun `什么都没填时留在这一页，别的网站提交的不收`() {
        server.form = mapOf(PhoneField.DNS_ADDRESS to "")
        val answers = received {
            assertTrue(post("DNS_ADDRESS=++").contains("没有填写任何内容"))
            assertTrue(post("DNS_ADDRESS=dns.example.com", origin = "http://evil.example").startsWith("HTTP/1.1 403"))
        }
        assertEquals(emptyList<Map<PhoneField, String>>(), answers)
    }

    @Test
    fun `每个输入框在三种语言里都有名字，没有重复`() {
        server.form = PhoneField.entries.associateWith { "" }
        for (lang in PageLanguage.entries) {
            val names =
                Regex("<label>([^<]+)<").findAll(PhoneInputPage.form(lang, server.form)).map { it.groupValues[1] }
            assertEquals(PhoneField.entries.size, names.toSet().size)
        }
    }
}
