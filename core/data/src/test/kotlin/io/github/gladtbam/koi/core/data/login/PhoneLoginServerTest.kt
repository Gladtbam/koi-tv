package io.github.gladtbam.koi.core.data.login

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerHeader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLoginServerTest {

    private val server = PhoneLoginServer(File("unused"))
    private val forms = mutableListOf<PhoneLoginForm>()

    private fun request(raw: String): String {
        val out = ByteArrayOutputStream()
        server.handle(ByteArrayInputStream(raw.toByteArray()), out)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun submit(
        body: String,
        type: String = "application/x-www-form-urlencoded",
        origin: String = "http://192.168.1.20:8790",
    ) = request(
        "POST /login HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nOrigin: $origin\r\nAccept-Language: zh-CN\r\n" +
            "Content-Type: $type\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body",
    )

    private fun answerWith(result: PhoneLoginResult) {
        server.signIn = { form ->
            forms += form
            result
        }
    }

    @Test
    fun `表单里先填好服务器地址`() {
        server.address = "http://192.168.1.10:8096/\"x"
        val page = request("GET / HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n")
        assertTrue(page.startsWith("HTTP/1.1 200"))
        assertTrue(page.contains("value=\"http://192.168.1.10:8096/&quot;x\""))
        assertTrue(page.contains("没有加密"))
    }

    @Test
    fun `提交后用填的信息登录，密码原样交出去`() {
        answerWith(PhoneLoginResult.SignedIn("小明", "家里的 <NAS>"))
        val page = submit("address=+192.168.1.10%3A8096+&username=%E5%B0%8F%E6%98%8E&password=+a%26b%3D%2B1+")
        val form = forms.single()
        assertEquals("192.168.1.10:8096", form.address)
        assertEquals("小明", form.username)
        assertEquals(" a&b=+1 ", form.password)
        assertTrue(page.contains("电视已用“小明”登录 家里的 &lt;NAS&gt;"))
    }

    @Test
    fun `没登录成功时说明原因，留着地址和用户名，不带密码`() {
        answerWith(PhoneLoginResult.Failed(ServerError.INVALID_CREDENTIALS))
        val page = submit("address=nas&username=ming&password=secret")
        assertTrue(page.contains("用户名或密码错误"))
        assertTrue(page.contains("value=\"nas\""))
        assertTrue(page.contains("value=\"ming\""))
        assertFalse(page.contains("secret"))
    }

    @Test
    fun `要在电视上确认地址时，手机上说明，不用重新提交`() {
        answerWith(PhoneLoginResult.AskingAddress)
        val page = submit("address=nas&username=ming&password=secret")
        assertTrue(page.contains("请在电视上确认是否添加"))
        assertFalse(page.contains("<form"))
    }

    @Test
    fun `自定义请求头一行一个，和登录信息一起交出去`() {
        answerWith(PhoneLoginResult.Failed(ServerError.UNREACHABLE))
        val page = submit("address=nas&username=a&password=b&headers=X-Key%3A+k%3D1%0D%0A%0D%0ACookie%3A+c")
        assertEquals(listOf(ServerHeader("X-Key", "k=1"), ServerHeader("Cookie", "c")), forms.single().headers)
        assertFalse(page.contains("k=1"))
        submit("address=nas&username=a&password=b")
        assertEquals(emptyList<ServerHeader>(), forms.last().headers)
    }

    @Test
    fun `自定义请求头填错时说明是第几行，不照抄，也不登录`() {
        answerWith(PhoneLoginResult.Closed)
        for (wrong in listOf("Host%3A+topsecret", "topsecret", "X-Key%3A+topsecret%E5%80%BC")) {
            val page = submit("address=nas&username=ming&password=b&headers=X-A%3A+topsecret%0A$wrong")
            assertTrue(page.contains("第 2 行的自定义请求头无法使用"))
            assertTrue(page.contains("value=\"ming\""))
            assertFalse(page.contains("topsecret"))
        }
        assertTrue(forms.isEmpty())
    }

    @Test
    fun `已经填过的只写名称`() {
        val get = "GET / HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n"
        assertFalse(request(get).contains("已填写"))
        server.headerNames = { listOf("X-Key", "X&Y") }
        assertTrue(request(get).contains("已填写：X-Key、X&amp;Y。"))
    }

    @Test
    fun `没填全、格式不对、别的网站提交的都不登录`() {
        answerWith(PhoneLoginResult.Closed)
        assertTrue(submit("address=nas&username=&password=x").contains("请填写服务器地址和用户名"))
        assertTrue(submit("address=%zz&username=a").startsWith("HTTP/1.1 400"))
        assertTrue(submit("address=nas&username=a", type = "text/plain").startsWith("HTTP/1.1 400"))
        assertTrue(submit("address=nas&username=a&password=" + "x".repeat(20_000)).startsWith("HTTP/1.1 400"))
        assertTrue(submit("address=nas&username=a", origin = "http://evil.example").startsWith("HTTP/1.1 403"))
        assertTrue(forms.isEmpty())
    }

    @Test
    fun `电视已经离开页面，或者登录时出错`() {
        assertTrue(submit("address=nas&username=a&password=b").contains("电视已离开登录页面"))
        server.signIn = { error("http://nas 出错") }
        val page = submit("address=nas&username=a&password=b")
        assertTrue(page.contains("发生未知错误"))
        assertFalse(page.contains("http://nas"))
    }
}
