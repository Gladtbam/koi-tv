package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.text.NameInitials
import io.github.gladtbam.koi.core.data.text.NamePinyin
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 汉字的读音来自系统自带的数据，只能在设备上测。 */
class HanReadingTest {

    @Test
    fun 汉字取拼音首字母() {
        assertEquals('B', NameInitials.of("《冰海战记》"))
        assertEquals("BHZJ", NameInitials.abbreviationOf("冰海战记"))
        assertEquals("86BCZDZQ", NameInitials.abbreviationOf("86-不存在的战区-"))
    }

    @Test
    fun 汉字一个字一段拼音_假名和符号去掉() {
        assumeTrue(NamePinyin.isAvailable)
        val pinyin = NamePinyin()
        assertEquals("bing hai zhan ji", pinyin.of("冰海战记"))
        assertEquals("nu shen yi wen lu 5", pinyin.of("女神异闻录5"))
        assertEquals("jin ji de ju ren the|final|season", pinyin.of("进击的巨人 The Final Season"))
        assertEquals("zang song de fu li lian", pinyin.of("葬送的芙莉莲！"))
        assertEquals("", pinyin.of("ポケモン"))
    }
}
