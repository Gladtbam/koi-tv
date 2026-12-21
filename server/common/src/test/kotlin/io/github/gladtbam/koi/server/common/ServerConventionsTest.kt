package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ServerError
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
        assertEquals(ServerError.INVALID_CREDENTIALS, httpStatusError(401, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER))
        assertEquals(ServerError.NOT_A_SERVER, httpStatusError(404, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER))
        assertEquals(ServerError.UNKNOWN, httpStatusError(500, ServerError.INVALID_CREDENTIALS, ServerError.NOT_A_SERVER))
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
}
