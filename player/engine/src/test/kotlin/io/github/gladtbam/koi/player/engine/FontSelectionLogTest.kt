package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.fonts.FontFace
import org.junit.Assert.assertEquals
import org.junit.Test

class FontSelectionLogTest {

    private fun log(vararg lines: String) = FontSelectionLog().apply { lines.forEach(::add) }.substitutions()

    private val bundled = "/data/user/0/io.github.gladtbam.koi/cache/fonts/NotoSansCJK-Regular.ttc, 2, " +
        "NotoSansCJKsc-Regular"

    @Test
    fun `找不到的字体用了内置字体`() {
        assertEquals(
            listOf(FontSubstitution("微软雅黑", listOf("NotoSansCJKsc-Regular"), partial = false, missingGlyphs = 0)),
            log("fontselect: (微软雅黑, 400, 0) -> $bundled"),
        )
    }

    @Test
    fun `用了用户选来替代的导入字体，也算替代`() {
        val file = "/data/user/0/io.github.gladtbam.koi/files/fonts/wenkai.ttf"
        val faces =
            listOf(FontFace("霞鹜文楷", "Regular", names = setOf("霞鹜文楷", "LXGW WenKai", "LXGWWenKai-Regular", "Regular")))
        val reads = mutableListOf<String>()
        fun substituted(requested: String, path: String = file, chosen: Set<String> = setOf("霞鹜文楷")) =
            FontSelectionLog(chosen) {
                reads += it
                faces
            }.apply {
                repeat(2) { add("fontselect: ($requested, 400, 0) -> $path, 0, LXGWWenKai-Regular") }
            }.substitutions().map { it.requested }
        assertEquals(listOf("方正楷体_GBK"), substituted("方正楷体_GBK"))
        assertEquals("同一个文件只读一次", listOf(file), reads)
        // 要的就是它，写的是哪种名字都一样
        assertEquals(
            emptyList<String>(),
            substituted("LXGW WenKai") + substituted("lxgwwenkai-regular") + substituted("@霞鹜文楷"),
        )
        // 片子里带的同名字体没有路径；没选过它的，是 libass 自己按名字找到的
        assertEquals(
            emptyList<String>(),
            substituted("RZCBYOB8", path = "LXGWWenKai") + substituted("方正楷体_GBK", chosen = emptySet()),
        )
    }

    @Test
    fun `片源自带的字体找到了就不列出`() {
        assertEquals(
            emptyList<FontSubstitution>(),
            log(
                "fontselect: (RZCBYOB8, 400, 0) -> RZCBYOB8, 0, RZCBYOB8",
                "fontselect: (方正准圆_GBK, 700, 0) -> FZZhunYuan-M02, 0, FZZhunYuan-M02",
            ),
        )
    }

    @Test
    fun `子集字体缺字时由替代字体补上`() {
        assertEquals(
            listOf(FontSubstitution("RZCBYOB8", listOf("NotoSansCJKsc-Regular"), partial = true, missingGlyphs = 0)),
            log(
                "fontselect: (RZCBYOB8, 400, 0) -> RZCBYOB8, 0, RZCBYOB8",
                "fontselect: (RZCBYOB8, 400, 0) -> $bundled",
            ),
        )
    }

    @Test
    fun `衬线和系统补字的字体都算替代`() {
        assertEquals(
            listOf(
                FontSubstitution(
                    "Times New Roman",
                    listOf("NotoSerifCJKsc-Regular", "NotoSansThai-Regular"),
                    partial = false,
                    missingGlyphs = 0,
                ),
            ),
            log(
                "fontselect: (Times New Roman, 400, 100) -> /system/fonts/NotoSerifCJK-Regular.ttc, 2, " +
                    "NotoSerifCJKsc-Regular",
                "fontselect: (Times New Roman, 400, 100) -> /system/fonts/NotoSansThai-Regular.ttf, 0, " +
                    "NotoSansThai-Regular",
            ),
        )
    }

    @Test
    fun `字幕要的就是系统字体时不算替代`() {
        assertEquals(
            emptyList<FontSubstitution>(),
            log(
                "fontselect: (Roboto, 700, 0) -> /system/fonts/Roboto-Regular.ttf, 0, Roboto-Regular",
                "fontselect: (Noto Sans CJK SC, 400, 0) -> $bundled",
                "fontselect: (sans-serif, 400, 0) -> $bundled",
                "fontselect: (, 400, 0) -> $bundled",
            ),
        )
    }

    @Test
    fun `没有 PostScript 名时用文件名`() {
        assertEquals(
            listOf(FontSubstitution("Arial", listOf("DroidSansFallback"), partial = false, missingGlyphs = 0)),
            log("fontselect: (Arial, 400, 0) -> /system/fonts/DroidSansFallback.ttf, 0, (none)"),
        )
    }

    @Test
    fun `记下哪个字体都显示不了的字数`() {
        assertEquals(
            listOf(FontSubstitution("Arial", listOf("NotoSansCJKsc-Regular"), partial = false, missingGlyphs = 2)),
            log(
                "fontselect: (Arial, 400, 0) -> $bundled",
                "fontselect: failed to find any fallback with glyph 0x1F9A9 for font: (Arial, 400, 0)",
                "fontselect: failed to find any fallback with glyph 0x1f9a9 for font: (Arial, 700, 0)",
                "fontselect: failed to find any fallback with glyph 0xE000 for font: (Arial, 400, 0)",
            ),
        )
    }

    @Test
    fun `字体名里有逗号和括号也能解析`() {
        assertEquals(
            listOf(
                FontSubstitution(
                    "Font (A), B",
                    listOf("NotoSansCJKsc-Regular"),
                    partial = false,
                    missingGlyphs = 0,
                ),
            ),
            log("fontselect: (Font (A), B, 400, 0) -> $bundled"),
        )
    }

    @Test
    fun `其他消息不管`() {
        assertEquals(
            emptyList<FontSubstitution>(),
            log(
                "fontselect: Using default font family: (Arial, 400, 0) -> /x.ttf, 0, X",
                "Loading font file '/system/fonts/Roboto-Regular.ttf'",
            ),
        )
    }
}
