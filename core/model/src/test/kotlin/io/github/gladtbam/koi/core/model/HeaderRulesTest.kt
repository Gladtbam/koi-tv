package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderRulesTest {

    private fun problem(name: String, value: String = "x", type: ServerType? = null) =
        HeaderRules.problem(ServerHeader(name, value), type)

    @Test
    fun `常见代理要求的请求头都能填`() {
        for (name in listOf(
            "CF-Access-Client-Id",
            "CF-Access-Client-Secret",
            "X-Api-Key",
            "Cookie",
            "X-Forwarded-User",
            "P_T~1",
        )) {
            assertNull(name, problem(name))
        }
        assertNull(problem("X-Token", "a b:c=\"d\"; ~"))
    }

    @Test
    fun `名称和值都要填，不能有换行、中文和分隔符`() {
        assertEquals(HeaderProblem.INCOMPLETE, problem("", "x"))
        assertEquals(HeaderProblem.INCOMPLETE, problem("X-A", ""))
        for (name in listOf("X A", "X:A", "X\nA", "X\r\nHost", "请求头", "X(A)", "X\"", "X/A", "x".repeat(200))) {
            assertEquals(name, HeaderProblem.INVALID_NAME, problem(name))
        }
        for (value in listOf("a\nb", "a\r\nHost: evil", "a\u0000", "\t", "值", "é", "x".repeat(5_000))) {
            assertEquals(HeaderProblem.INVALID_VALUE, problem("X-A", value))
        }
    }

    @Test
    fun `Koi 和网络库自己设的不能填，不分大小写`() {
        for (
        name in listOf(
            "Host", "content-length", "Transfer-Encoding", "Connection", "UPGRADE", "TE", "Range", "If-Range",
            "User-Agent", "Accept",
            "Accept-Encoding", "X-Emby-Token", "x-emby-authorization", "X-MediaBrowser-Token", "Sec-WebSocket-Key",
            "Proxy-Authorization",
        )
        ) {
            assertEquals(name, HeaderProblem.RESERVED_NAME, problem(name))
        }
    }

    @Test
    fun `Authorization 只有 Jellyfin 不能填`() {
        assertEquals(HeaderProblem.AUTHORIZATION_ON_JELLYFIN, problem("authorization", type = ServerType.JELLYFIN))
        assertNull(problem("Authorization", type = ServerType.EMBY))
        assertNull(problem("Authorization", type = null))
    }

    @Test
    fun `填满以后还能换掉同名的`() {
        val names = List(HeaderRules.MAX_HEADERS) { "X-$it" }
        assertEquals(HeaderProblem.TOO_MANY, HeaderRules.problem(ServerHeader("X-New", "a"), null, names))
        assertNull(HeaderRules.problem(ServerHeader("x-0", "a"), null, names))
    }

    @Test
    fun `一行一个，去掉两头的空白，同名的后面的算`() {
        val parsed =
            HeaderRules.parse("CF-Access-Client-Id:  abc.access \r\n\n X-Key : a:b \ncf-access-client-id: new\n")
        assertNull(parsed.problem)
        assertEquals(listOf(ServerHeader("X-Key", "a:b"), ServerHeader("cf-access-client-id", "new")), parsed.headers)
        assertTrue(HeaderRules.parse(" \n").headers.isEmpty())
    }

    @Test
    fun `有一行不对时一个都不要，说明是第几行`() {
        val parsed = HeaderRules.parse("X-Key: a\n\nHost: evil")
        assertEquals(HeaderProblem.RESERVED_NAME, parsed.problem)
        assertEquals(3, parsed.line)
        assertTrue(parsed.headers.isEmpty())
        assertEquals(HeaderProblem.INCOMPLETE, HeaderRules.parse("没有冒号").problem)
        assertEquals(
            HeaderProblem.TOO_MANY,
            HeaderRules.parse((0..HeaderRules.MAX_HEADERS).joinToString("\n") { "X-$it: a" }).problem,
        )
    }

    @Test
    fun `从别处复制来的名称可以带着冒号`() {
        assertEquals(ServerHeader("X-Key", "a"), HeaderRules.clean(" X-Key: ", " a "))
    }

    @Test
    fun `文字描述里不含值`() {
        assertFalse("secret" in ServerHeader("X-Key", "secret").toString())
        assertFalse("secret" in listOf(ServerHeader("X-Key", "secret")).toString())
    }
}
