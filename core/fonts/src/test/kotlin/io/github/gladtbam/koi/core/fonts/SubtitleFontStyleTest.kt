package io.github.gladtbam.koi.core.fonts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleFontStyleTest {

    @Test
    fun `按字体名归风格`() {
        mapOf(
            "方正准圆_GBK" to SubtitleFontStyle.ROUNDED,
            "YouYuan" to SubtitleFontStyle.ROUNDED,
            "M PLUS Rounded 1c" to SubtitleFontStyle.ROUNDED,
            "华文楷体" to SubtitleFontStyle.KAI,
            "DFKai-SB" to SubtitleFontStyle.KAI,
            "SimSun" to SubtitleFontStyle.SERIF,
            "ＭＳ 明朝" to SubtitleFontStyle.SERIF,
            "Times New Roman" to SubtitleFontStyle.SERIF,
            "Courier New" to SubtitleFontStyle.MONOSPACE,
            "FOT-RodinNTLG Pro DB" to SubtitleFontStyle.SANS,
            "Microsoft YaHei" to SubtitleFontStyle.SANS,
        ).forEach { (name, style) -> assertEquals(name, style, SubtitleFontStyle.of(name)) }
    }

    @Test
    fun `名字里有 Sans 的不算衬线字体`() {
        assertEquals(SubtitleFontStyle.SANS, SubtitleFontStyle.of("Microsoft Sans Serif"))
    }

    @Test
    fun `同时像几种风格时按优先级`() {
        // 楷体排在宋体前面，等宽排在最前面
        assertEquals(SubtitleFontStyle.KAI, SubtitleFontStyle.of("Kai Serif"))
        assertEquals(SubtitleFontStyle.MONOSPACE, SubtitleFontStyle.of("Courier Kai"))
    }

    @Test
    fun `单独指定的替代字体按字体名找，不区分大小写`() {
        val rules = SubstituteRules(fonts = mapOf("SimHei" to SubstituteRules.NOTO_SANS_CJK))
        assertEquals(SubstituteRules.NOTO_SANS_CJK, rules.forFont("simhei"))
        assertNull(rules.forFont("SimSun"))
    }
}
