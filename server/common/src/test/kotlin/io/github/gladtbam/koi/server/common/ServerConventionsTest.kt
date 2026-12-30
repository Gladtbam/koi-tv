package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerConventionsTest {

    @Test
    fun `去掉各种写法的令牌参数，其余参数原样保留`() {
        assertEquals("/a/b.m3u8?x=1&y=2", withoutToken("/a/b.m3u8?ApiKey=t&x=1&api_key=t&y=2"))
        assertEquals("/a?b=1&c=2", withoutToken("/a?api_key=x&b=1&ApiKey=y&c=2&X-Emby-Token=z"))
        assertEquals("/a", withoutToken("/a?api_key=x"))
        assertEquals("/a", withoutToken("/a"))
    }

    @Test
    fun `状态码按场合换成失败原因`() {
        assertEquals(
            ServerError.INVALID_CREDENTIALS,
            httpStatusError(401, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER),
        )
        assertEquals(
            ServerError.NOT_A_SERVER,
            httpStatusError(404, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER),
        )
        assertEquals(
            ServerError.UNKNOWN,
            httpStatusError(500, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER),
        )
        // 反向代理在，后面的服务器不在；521 是 Cloudflare 的
        for (status in listOf(502, 503, 504, 521)) {
            assertEquals(
                ServerError.SERVER_DOWN,
                httpStatusError(status, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER),
            )
        }
    }

    @Test
    fun `外挂字幕格式只认 Koi 支持的`() {
        assertEquals("srt", externalSubtitleFormat("SubRip"))
        assertEquals("sup", externalSubtitleFormat("hdmv_pgs_subtitle"))
        assertEquals(null, externalSubtitleFormat("dvdsub"))
        assertEquals(null, externalSubtitleFormat(null))
    }

    @Test
    fun `空的和未定义的语言当作没有`() {
        assertEquals(null, trackLanguage("und"))
        assertEquals(null, trackLanguage(" "))
        assertEquals("jpn", trackLanguage("jpn"))
        assertEquals(null, trackTitle(""))
    }

    @Test
    fun `章节排好序、去重，只有一个时当作没有`() {
        val a = Chapter(startMillis = 0, name = "A", image = null)
        val b = Chapter(startMillis = 5_000, name = "B", image = null)
        assertEquals(listOf(a, b), listOf(b, a, a.copy(name = "A2")).normalizedChapters())
        assertEquals(emptyList<Chapter>(), listOf(a, a.copy(name = "again")).normalizedChapters())
    }

    @Test
    fun `没写端口时再试默认端口`() {
        assertEquals(listOf("http://nas.local", "http://nas.local:8096"), withDefaultPort("http://nas.local"))
        assertEquals(
            listOf("https://nas.local/jf", "https://nas.local:8920/jf"),
            withDefaultPort("https://nas.local/jf"),
        )
        assertEquals(listOf("http://nas.local:80"), withDefaultPort("http://nas.local:80"))
        assertEquals(listOf("nas.local"), withDefaultPort("nas.local"))
    }

    @Test
    fun `几个候选地址里有要找的服务器就算找到，有别的回应时不当作连不上`() = runBlocking {
        suspend fun check(vararg answers: ServerResult<String?>, scheme: String = "http") =
            checkCandidates("server-1", answers.indices.map { "$scheme://nas:$it" }) { address ->
                when (val answer = answers[address.substringAfterLast(':').toInt()]) {
                    is ServerResult.Success -> ServerResult.Success(ServerAt(answer.value, address))
                    is ServerResult.Failure -> answer
                }
            }

        val unreachable = ServerResult.Failure(ServerError.UNREACHABLE)
        val page = ServerResult.Failure(ServerError.NOT_A_SERVER)
        assertEquals(AddressCheck.Found("http://nas:1"), check(page, ServerResult.Success("server-1")))
        assertEquals(AddressCheck.OtherServer, check(unreachable, ServerResult.Success("server-2")))
        assertEquals(AddressCheck.OtherServer, check(page, unreachable))
        // 回 503 的可能是别的网络里的设备，不能当作没有回应、接着用这个地址；https 的有证书，是自己的反向代理
        val down = ServerResult.Failure(ServerError.SERVER_DOWN)
        assertEquals(AddressCheck.OtherServer, check(unreachable, down))
        assertEquals(AddressCheck.NoAnswer, check(unreachable, down, scheme = "https"))
        assertEquals(
            AddressCheck.NoAnswer,
            check(unreachable, ServerResult.Failure(ServerError.SECURE_CONNECTION_FAILED)),
        )
        // 被转到了 https，以后用转过去的地址
        val moved =
            checkCandidates("server-1", listOf("http://nas")) {
                ServerResult.Success(ServerAt("server-1", "https://nas"))
            }
        assertEquals(AddressCheck.Found("https://nas", redirected = true), moved)
    }

    @Test
    fun `转到别的主机时不算找到，要先问用户`() = runBlocking {
        suspend fun check(from: String, to: String) =
            checkCandidates("server-1", listOf(from)) { ServerResult.Success(ServerAt("server-1", to)) }

        assertEquals(AddressCheck.Moved("https://new.org/emby"), check("https://old.org/emby", "https://new.org/emby"))
        assertEquals(AddressCheck.Moved("https://new.org"), check("http://old.org", "https://new.org"))
        assertEquals(AddressCheck.Moved("http://new.org"), check("http://old.org", "http://new.org"))
        // 只换了端口和路径的还是同一个主机
        assertEquals(
            AddressCheck.Found("https://NAS.org:8920/emby", redirected = true),
            check("https://nas.org/emby", "https://NAS.org:8920/emby"),
        )
        // 转过去就不加密了：换了主机的不建议用户改用，同一个主机的也不能悄悄改
        assertEquals(AddressCheck.NoAnswer, check("https://old.org", "http://new.org"))
        assertEquals(AddressCheck.NoAnswer, check("https://nas.org", "http://nas.org:8096"))
    }

    @Test
    fun `看出换了主机时不等默认端口的回应`() = runBlocking {
        val check = withTimeoutOrNull(5_000) {
            checkCandidates("server-1", withDefaultPort("https://old.org")) { address ->
                if (address != "https://old.org") awaitCancellation()
                ServerResult.Success(ServerAt("server-1", "https://new.org"))
            }
        }
        assertEquals(AddressCheck.Moved("https://new.org"), check)
    }

    @Test
    fun `检查时被转到 https，以后直接用转过去的地址`() {
        val path = "/System/Info/Public"
        assertEquals("http://nas/emby", redirectedBase("http://nas/emby", "http://nas/emby$path", path))
        assertEquals(
            "https://nas.example.com/emby",
            redirectedBase("http://nas.example.com/emby", "https://nas.example.com/emby$path", path),
        )
        assertEquals(
            "https://nas:8920/media/emby",
            redirectedBase("http://nas/emby", "https://nas:8920/media/emby/system/info/public?x=1", path),
        )
        // 转到了登录网页之类
        assertEquals("http://nas/emby", redirectedBase("http://nas/emby", "https://nas/login", path))
        // 前面写成别的域名，其实连的是 evil.example
        assertEquals(
            "https://evil.example/emby",
            redirectedBase("http://nas/emby", "https://nas.example.com:443@evil.example/emby$path", path),
        )
        assertEquals(
            "https://evil.example",
            redirectedBase("http://nas", "https://nas.example.com@evil.example$path", path),
        )
    }
}
