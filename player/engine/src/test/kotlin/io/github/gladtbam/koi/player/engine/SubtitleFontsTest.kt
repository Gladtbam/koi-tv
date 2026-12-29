package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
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
                "Noto Serif CJK HK",
                "Noto Serif CJK TC",
                "Noto Serif CJK SC",
                "Noto Serif CJK JP",
                "Noto Serif CJK KR",
                "Noto Serif",
            ),
            SubtitleFonts.serifFamilies(CjkVariant.HK),
        )
    }

    private fun config(rules: SubstituteRules = SubstituteRules(), variant: CjkVariant = CjkVariant.SC) =
        SubtitleFonts.buildConfig(
            fontDirs = listOf("/system/fonts"),
            cacheDir = "/cache",
            fallbackFamilies = listOf("Noto Sans CJK SC"),
            styleFamilies = SubtitleFonts.styleFamilies(rules, variant),
            fontFamilies = rules.fonts.mapValues { SubtitleFonts.expand(it.value, variant) },
        )

    /** 一条替代规则：怎么比较、和什么比较、排除的词、加上的字体。 */
    private data class Rule(
        val compare: String,
        val value: String,
        val excludes: List<String>,
        val families: List<String>,
    )

    private fun substitutionRules(config: String): List<Rule> =
        Regex("<match target=\"pattern\">(.*?)</match>", RegexOption.DOT_MATCHES_ALL).findAll(config).map { match ->
            val body = match.groupValues[1]
            // 每个条件都只看字幕要的那个字体名，不看前面的规则加上的替代字体
            Regex("<test qual=\"([a-z_]+)\"").findAll(body).forEach { assertEquals("first", it.groupValues[1]) }
            val (compare, value) = Regex("compare=\"(contains|eq)\"><string>(.*?)</string>").find(body)!!.destructured
            val excludes =
                Regex("compare=\"not_contains\"><string>(.*?)</string>")
                    .findAll(body)
                    .map { it.groupValues[1] }
                    .toList()
            val families = Regex("<edit[^>]*>(.*?)</edit>", RegexOption.DOT_MATCHES_ALL).find(body)!!.groupValues[1]
                .let { edit -> Regex("<string>(.*?)</string>").findAll(edit).map { it.groupValues[1] }.toList() }
            Rule(compare, value, excludes, families)
        }.toList()

    private val serif = listOf("SC", "TC", "HK", "JP", "KR").map { "Noto Serif CJK $it" } + "Noto Serif"

    @Test
    fun `名字像衬线字体的缺失字体换成衬线字体，名字里有 Sans 的不算`() {
        val serifRules = substitutionRules(config()).filter { it.value in SubtitleFontStyle.SERIF.keywords }
        assertEquals(SubtitleFontStyle.SERIF.keywords, serifRules.map { it.value })
        serifRules.forEach { rule ->
            assertEquals(listOf("sans"), rule.excludes)
            assertEquals(serif, rule.families)
        }
    }

    @Test
    fun `楷体默认和宋体一样，圆体默认和黑体一样不写规则`() {
        val rules = substitutionRules(config())
        rules.filter { it.value in SubtitleFontStyle.KAI.keywords }.forEach { assertEquals(serif, it.families) }
        assertTrue(rules.none { it.value in SubtitleFontStyle.ROUNDED.keywords })
    }

    @Test
    fun `等宽字体换成系统的等宽字体`() {
        val monoRules = substitutionRules(config()).filter { it.value in SubtitleFontStyle.MONOSPACE.keywords }
        assertEquals(SubtitleFontStyle.MONOSPACE.keywords, monoRules.map { it.value })
        monoRules.forEach {
            assertEquals(emptyList<String>(), it.excludes)
            assertEquals(listOf("Droid Sans Mono", "Cutive Mono"), it.families)
        }
    }

    @Test
    fun `给风格选的替代字体排在默认的前面`() {
        val rules = SubstituteRules(
            styles = mapOf(
                SubtitleFontStyle.SERIF to "方正书宋",
                SubtitleFontStyle.ROUNDED to "Zen Maru Gothic",
                SubtitleFontStyle.KAI to SubstituteRules.NOTO_SANS_CJK,
            ),
        )
        val written = substitutionRules(config(rules, CjkVariant.JP))
        assertEquals(
            listOf("方正书宋", "Noto Serif CJK JP"),
            written.first { it.value == "宋" }.families.take(2),
        )
        assertEquals(listOf("Zen Maru Gothic"), written.first { it.value == "圆" }.families)
        // 楷体选了黑体，后面接着的是宋体的替代字体
        assertEquals(
            listOf(
                "Noto Sans CJK JP",
                "Noto Sans CJK TC",
                "Noto Sans CJK HK",
                "Noto Sans CJK SC",
                "Noto Sans CJK KR",
                "方正书宋",
            ),
            written.first { it.value == "楷" }.families.take(6),
        )
    }

    @Test
    fun `单独指定的字体名写在最后，排在替代字体的最前面`() {
        val rules = SubstituteRules(fonts = mapOf("方正准圆_GBK" to SubstituteRules.NOTO_SERIF_CJK))
        val written = substitutionRules(config(rules))
        val last = written.last()
        assertEquals(Rule("eq", "方正准圆_GBK", emptyList(), serif.dropLast(1)), last)
    }

    @Test
    fun `风格的写入顺序和优先级相反，优先级高的排在替代字体前面`() {
        val order = substitutionRules(config()).map { rule ->
            SubtitleFontStyle.entries.first { rule.value in it.keywords }
        }.distinct()
        assertEquals(listOf(SubtitleFontStyle.SERIF, SubtitleFontStyle.KAI, SubtitleFontStyle.MONOSPACE), order)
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
