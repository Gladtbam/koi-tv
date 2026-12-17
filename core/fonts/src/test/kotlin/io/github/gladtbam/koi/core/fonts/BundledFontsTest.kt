package io.github.gladtbam.koi.core.fonts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class BundledFontsTest {

    private fun face(tag: String) = BundledFonts.cjkFaceIndex(Locale.forLanguageTag(tag))

    @Test
    fun `简体中文用简体字形`() {
        assertEquals(2, face("zh-CN"))
        assertEquals(2, face("zh-Hans"))
        assertEquals(2, face("zh"))
    }

    @Test
    fun `繁体中文按地区选台湾或香港字形`() {
        assertEquals(3, face("zh-TW"))
        assertEquals(3, face("zh-Hant"))
        assertEquals(3, face("zh-MO"))
        assertEquals(4, face("zh-HK"))
        assertEquals(4, face("zh-Hant-HK"))
    }

    @Test
    fun `日文和韩文用各自的字形`() {
        assertEquals(0, face("ja-JP"))
        assertEquals(1, face("ko-KR"))
    }

    @Test
    fun `其他语言用简体字形`() {
        assertEquals(2, face("en-US"))
        assertEquals(2, face("fr"))
    }
}
