package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.fonts.CjkVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `选中的字形排在最前面`() {
        val families = SubtitleFonts.fallbackFamilies(CjkVariant.TC)
        assertEquals("Noto Sans CJK TC", families.first())
        assertEquals(CjkVariant.entries.size, families.count { it.startsWith("Noto Sans CJK") })
        assertEquals(listOf("Droid Sans Fallback", "Roboto"), families.takeLast(2))
    }

    @Test
    fun `有内置字体时不用系统里重复的字体`() {
        val withReject = SubtitleFonts.buildConfig(
            fontDirs = listOf("/cache/fonts", "/system/fonts"),
            cacheDir = "/cache/fontconfig",
            fallbackFamilies = listOf("Noto Sans CJK SC"),
            rejectGlobs = listOf("/system/fonts/NotoSansCJK*"),
        )
        assertTrue(withReject.contains("<rejectfont>\n      <glob>/system/fonts/NotoSansCJK*</glob>"))
        assertTrue(withReject.indexOf("<dir>/cache/fonts</dir>") < withReject.indexOf("<dir>/system/fonts</dir>"))
    }

    @Test
    fun `没有要排除的字体时不写 selectfont`() {
        assertFalse(config.contains("<selectfont>"))
    }

    @Test
    fun `路径里的特殊字符要转义`() {
        val escaped = SubtitleFonts.buildConfig(listOf("/a&b<c>"), "/cache", emptyList())
        assertTrue(escaped.contains("<dir>/a&amp;b&lt;c&gt;</dir>"))
    }

    @Test
    fun `每种字形都排一遍，首选的在最前面，港繁和台繁互为备用`() {
        CjkVariant.entries.forEach { variant ->
            val order = SubtitleFonts.variantOrder(variant)
            assertEquals(variant, order.first())
            assertEquals(CjkVariant.entries.toSet(), order.toSet())
            assertEquals(CjkVariant.entries.size, order.size)
        }
        assertEquals(CjkVariant.TC, SubtitleFonts.variantOrder(CjkVariant.HK)[1])
        assertEquals(CjkVariant.HK, SubtitleFonts.variantOrder(CjkVariant.TC)[1])
    }

    @Test
    fun `衬线字体用 Noto Serif CJK，最后是西文的 Noto Serif`() {
        assertEquals(
            listOf(
                "Noto Serif CJK HK", "Noto Serif CJK TC", "Noto Serif CJK SC", "Noto Serif CJK JP", "Noto Serif CJK KR",
                "Noto Serif",
            ),
            SubtitleFonts.serifFamilies(CjkVariant.HK),
        )
    }

    private val substitutionConfig = SubtitleFonts.buildConfig(
        fontDirs = listOf("/system/fonts"),
        cacheDir = "/cache",
        fallbackFamilies = listOf("Noto Sans CJK SC"),
        serifFamilies = listOf("Noto Serif CJK SC", "Noto Serif"),
        monospaceFamilies = listOf("Droid Sans Mono"),
    )

    /** 每条替代规则：(关键词, 排除的词, 加上的字体)。 */
    private fun substitutionRules(config: String): List<Triple<String, String?, List<String>>> =
        Regex("<match target=\"pattern\">(.*?)</match>", RegexOption.DOT_MATCHES_ALL).findAll(config).map { match ->
            val body = match.groupValues[1]
            val keyword = Regex("compare=\"contains\"><string>(.*?)</string>").find(body)!!.groupValues[1]
            val exclude = Regex("compare=\"not_contains\"><string>(.*?)</string>").find(body)?.groupValues?.get(1)
            val families = Regex("<edit[^>]*>(.*?)</edit>", RegexOption.DOT_MATCHES_ALL).find(body)!!.groupValues[1]
                .let { edit -> Regex("<string>(.*?)</string>").findAll(edit).map { it.groupValues[1] }.toList() }
            Triple(keyword, exclude, families)
        }.toList()

    @Test
    fun `名字像衬线字体的缺失字体换成衬线字体，名字里有 Sans 的不算`() {
        val serifRules = substitutionRules(substitutionConfig).filter { it.third.first() == "Noto Serif CJK SC" }
        assertEquals(listOf("serif") + SubtitleFonts.SERIF_KEYWORDS, serifRules.map { it.first })
        serifRules.forEach { (_, exclude, families) ->
            assertEquals("sans", exclude)
            assertEquals(listOf("Noto Serif CJK SC", "Noto Serif"), families)
        }
        listOf("宋", "明朝", "Mincho", "楷", "Ming", "바탕", "Times").forEach { assertTrue(it in SubtitleFonts.SERIF_KEYWORDS) }
    }

    @Test
    fun `加上的替代字体名不会再被别的衬线规则匹配到`() {
        // 否则替代字体会被重复加很多次
        val added = listOf("Noto Serif") + CjkVariant.entries.map { "Noto Serif CJK ${it.name}" } + "Droid Sans Mono"
        (SubtitleFonts.SERIF_KEYWORDS + SubtitleFonts.MONOSPACE_KEYWORDS).forEach { keyword ->
            added.forEach { family -> assertFalse("$keyword 匹配到 $family", family.contains(keyword, ignoreCase = true)) }
        }
    }

    @Test
    fun `等宽字体换成系统的等宽字体`() {
        val monoRules = substitutionRules(substitutionConfig).filter { it.third == listOf("Droid Sans Mono") }
        assertEquals(SubtitleFonts.MONOSPACE_KEYWORDS, monoRules.map { it.first })
        monoRules.forEach { assertEquals(null, it.second) }
    }

    @Test
    fun `没有替代字体时不写替代规则`() {
        assertFalse(config.contains("<match"))
    }

    @Test
    fun `生成的是完整的 fontconfig 文档`() {
        val lines = config.trim().lines()
        assertEquals("<fontconfig>", lines[2])
        assertEquals("</fontconfig>", lines.last())
    }
}
