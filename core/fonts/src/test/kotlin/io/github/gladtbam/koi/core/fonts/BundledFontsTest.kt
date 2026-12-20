package io.github.gladtbam.koi.core.fonts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class BundledFontsTest {

    private fun face(tag: String) = BundledFonts.variantFor(Locale.forLanguageTag(tag))

    @Test
    fun `字形顺序和字体文件里的一致`() {
        assertEquals(listOf(0, 1, 2, 3, 4), CjkVariant.entries.map { it.faceIndex })
        assertEquals("Noto Sans CJK TC", CjkVariant.TC.familyName)
    }

    @Test
    fun `简体中文用简体字形`() {
        assertEquals(CjkVariant.SC, face("zh-CN"))
        assertEquals(CjkVariant.SC, face("zh-Hans"))
        assertEquals(CjkVariant.SC, face("zh"))
    }

    @Test
    fun `繁体中文按地区选台湾或香港字形`() {
        assertEquals(CjkVariant.TC, face("zh-TW"))
        assertEquals(CjkVariant.TC, face("zh-Hant"))
        assertEquals(CjkVariant.TC, face("zh-MO"))
        assertEquals(CjkVariant.HK, face("zh-HK"))
        assertEquals(CjkVariant.HK, face("zh-Hant-HK"))
    }

    @Test
    fun `日文和韩文用各自的字形`() {
        assertEquals(CjkVariant.JP, face("ja-JP"))
        assertEquals(CjkVariant.KR, face("ko-KR"))
    }

    @Test
    fun `其他语言用简体字形`() {
        assertEquals(CjkVariant.SC, face("en-US"))
        assertEquals(CjkVariant.SC, face("fr"))
    }

    private fun default(app: String, system: String) =
        BundledFonts.defaultVariant(Locale.forLanguageTag(app), Locale.forLanguageTag(system))

    @Test
    fun `界面是中日韩语言时按界面语言选字形`() {
        assertEquals(CjkVariant.SC, default(app = "zh-CN", system = "ja-JP"))
        assertEquals(CjkVariant.TC, default(app = "zh-TW", system = "en-US"))
        assertEquals(CjkVariant.JP, default(app = "ja-JP", system = "zh-CN"))
    }

    @Test
    fun `英文界面按系统语言选字形`() {
        assertEquals(CjkVariant.JP, default(app = "en", system = "ja-JP"))
        assertEquals(CjkVariant.HK, default(app = "en", system = "zh-HK"))
        assertEquals(CjkVariant.SC, default(app = "en", system = "en-US"))
        assertEquals(CjkVariant.SC, default(app = "en", system = "fr-FR"))
    }
}
