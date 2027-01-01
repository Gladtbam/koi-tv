package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.fonts.CjkVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 例子大多来自真实服务器上的字幕。 */
class SubtitleGlyphsTest {

    @Test
    fun `语言代码里写明简繁时按语言代码`() {
        assertEquals(CjkVariant.SC, cjkVariantOf("zh-hans", null))
        assertEquals(CjkVariant.TC, cjkVariantOf("zh-hant", "繁体中文"))
        assertEquals(CjkVariant.TC, cjkVariantOf("zh-tw", null))
        assertEquals(CjkVariant.HK, cjkVariantOf("zh-HK", null))
        assertEquals(CjkVariant.HK, cjkVariantOf("zh_Hant_HK", null))
        assertEquals(CjkVariant.SC, cjkVariantOf("chs", null))
        assertEquals(CjkVariant.TC, cjkVariantOf("cht", null))
        assertEquals(CjkVariant.TC, cjkVariantOf("hi", "zh-TW"))
        assertNull(cjkVariantOf("hi", "zh"))
    }

    @Test
    fun `语言代码说准的时候不看标题`() {
        assertEquals(CjkVariant.SC, cjkVariantOf("zh-hans", "SumiSora&CASO&FLsnow"))
        assertEquals(CjkVariant.TC, cjkVariantOf("zh-hant", "简体"))
    }

    @Test
    fun `只知道是中文时看标题`() {
        assertEquals(CjkVariant.SC, cjkVariantOf("zho", "简体中文"))
        assertEquals(CjkVariant.TC, cjkVariantOf("zho", "繁體中文"))
        assertEquals(CjkVariant.TC, cjkVariantOf("chi", "Chinese (Traditional)"))
        assertEquals(CjkVariant.SC, cjkVariantOf("chi", "Chinese (Simplified)"))
        assertEquals(CjkVariant.SC, cjkVariantOf("chi", "簡體中文"))
        assertEquals(CjkVariant.TC, cjkVariantOf(null, "CHT"))
        assertEquals(CjkVariant.SC, cjkVariantOf(null, "[SC] 字幕组"))
    }

    @Test
    fun `标题只写地区时也知道是繁体，别的语言里的地名不算`() {
        assertEquals(CjkVariant.HK, cjkVariantOf("chi", "Hong Kong"))
        assertEquals(CjkVariant.TC, cjkVariantOf("zho", "Chinese (Taiwan)"))
        assertEquals(CjkVariant.SC, cjkVariantOf("chi", "台湾版 简体"))
        assertNull(cjkVariantOf("eng", "Hong Kong Commentary"))
        assertNull(cjkVariantOf(null, "Hong Kong"))
    }

    @Test
    fun `双语字幕以中文为准`() {
        assertEquals(CjkVariant.SC, cjkVariantOf("zh-hans", "简日双语"))
        assertEquals(CjkVariant.TC, cjkVariantOf("zh-hant", "繁日雙語"))
        assertEquals(CjkVariant.SC, cjkVariantOf("jpn", "简日双语"))
        assertEquals(CjkVariant.TC, cjkVariantOf(null, "繁日双语"))
    }

    @Test
    fun `日文和韩文`() {
        assertEquals(CjkVariant.JP, cjkVariantOf("jpn", null))
        assertEquals(CjkVariant.JP, cjkVariantOf("jpn", "Japanese / SDH / ASS / NF"))
        assertEquals(CjkVariant.JP, cjkVariantOf(null, "日本語"))
        assertEquals(CjkVariant.KR, cjkVariantOf("kor", null))
    }

    @Test
    fun `判断不出来时返回 null`() {
        assertNull(cjkVariantOf(null, null))
        assertNull(cjkVariantOf("zho", null))
        assertNull(cjkVariantOf("zho", "SumiSora&CASO"))
        assertNull(cjkVariantOf("chi", "简繁双语"))
        assertNull(cjkVariantOf("eng", "English / Full / ASS / CR"))
        assertNull(cjkVariantOf(null, "Main"))
    }

    @Test
    fun `字幕组名里碰巧有缩写字母不算`() {
        assertNull(cjkVariantOf("zho", "Scarlet-Subs"))
        assertNull(cjkVariantOf("zho", "watch"))
    }
}
