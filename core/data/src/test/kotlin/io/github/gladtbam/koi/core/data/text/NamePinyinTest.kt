package io.github.gladtbam.koi.core.data.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 汉字的读音来自系统的 ICU，单元测试里没有，只测不经过它的部分；汉字见 feature:library 的设备测试 HanReadingTest。 */
class NamePinyinTest {

    @Test
    fun `拉丁单词和数字各算一段，去掉重音和符号`() {
        assertEquals("code|geass", NamePinyin().of("Code Geass"))
        assertEquals("re|zero|2", NamePinyin().of("Re:Zero - 2"))
        assertEquals("amelie", NamePinyin().of("Amélie"))
        assertEquals("", NamePinyin().of("ポケモン！"))
    }

    @Test
    fun `从开头或中间的某个字开始都对得上，最后一个字可以没打完`() {
        val pinyin = "bing hai zhan ji"
        assertEquals(PinyinMatch.START, PinyinMatch.find(pinyin, "binghai"))
        assertEquals(PinyinMatch.START, PinyinMatch.find(pinyin, "binghaiz"))
        assertEquals(PinyinMatch.START, PinyinMatch.find(pinyin, "binghaizhanji"))
        assertEquals(PinyinMatch.INSIDE, PinyinMatch.find(pinyin, "zhanj"))
        // 不从一个字的中间开始
        assertNull(PinyinMatch.find(pinyin, "inghai"))
        assertNull(PinyinMatch.find(pinyin, "binghaizhanjia"))
        assertNull(PinyinMatch.find("", "bing"))
        assertNull(PinyinMatch.find(pinyin, ""))
    }

    @Test
    fun `不从一个拉丁单词跨到下一个，汉字和单词之间可以`() {
        assertNull(PinyinMatch.find("the|matrix", "them"))
        assertEquals(PinyinMatch.START, PinyinMatch.find("the|matrix", "the"))
        assertEquals(PinyinMatch.INSIDE, PinyinMatch.find("the|matrix", "mat"))
        assertEquals(PinyinMatch.INSIDE, PinyinMatch.find("jin ji de ju ren the|final|season", "jurenthe"))
    }

    @Test
    fun `ü 可以打作 v`() {
        assertEquals(PinyinMatch.START, PinyinMatch.find("nu shen yi wen lu", "nvshen"))
        assertEquals(PinyinMatch.INSIDE, PinyinMatch.find("chang tu lu xing", "lvxing"))
        assertEquals(PinyinMatch.START, PinyinMatch.find("velvet", "velvet"))
    }
}
