package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFontsTest {

    private val config = SubtitleFonts.buildConfig(
        fontDirs = listOf("/system/fonts", "/data/user/0/app/files/fonts"),
        cacheDir = "/data/user/0/app/cache/fontconfig",
        fallbackFamilies = listOf("Noto Sans CJK SC", "Noto Sans CJK TC"),
    )

    @Test
    fun `读所有字体目录，缓存写在应用目录里`() {
        assertTrue(config.contains("<dir>/system/fonts</dir>"))
        assertTrue(config.contains("<dir>/data/user/0/app/files/fonts</dir>"))
        assertTrue(config.contains("<cachedir>/data/user/0/app/cache/fontconfig</cachedir>"))
    }

    @Test
    fun `找不到字体时按顺序用备用字体`() {
        val sc = config.indexOf("<family>Noto Sans CJK SC</family>")
        val tc = config.indexOf("<family>Noto Sans CJK TC</family>")
        assertTrue(config.contains("<family>sans-serif</family>"))
        assertTrue(sc in 0 until tc)
    }

    @Test
    fun `路径里的特殊字符要转义`() {
        val escaped = SubtitleFonts.buildConfig(listOf("/a&b<c>"), "/cache", emptyList())
        assertTrue(escaped.contains("<dir>/a&amp;b&lt;c&gt;</dir>"))
    }

    @Test
    fun `生成的是完整的 fontconfig 文档`() {
        val lines = config.trim().lines()
        assertEquals("<fontconfig>", lines[2])
        assertEquals("</fontconfig>", lines.last())
    }
}
