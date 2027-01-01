package io.github.gladtbam.koi.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLanguageChoiceTest {

    private fun choices(interfaceLanguage: String?, vararg codes: String) =
        AudioLanguageChoice.of(codes.toList(), interfaceLanguage).map { it.codes.toList() }

    @Test
    fun `同一种语言的几种写法合成一项`() {
        assertEquals(
            listOf(listOf("chi", "zho", "zh-TW"), listOf("yue"), listOf("fre", "fra")),
            choices("zh-CN", "chi", "fre", "fra", "yue", "zho", "zh-TW"),
        )
    }

    @Test
    fun `界面语言的在最前面，接着是常用的，其余照服务器的顺序`() {
        assertEquals(
            listOf("chi", "jpn", "eng", "kor", "cze", "hin").map(::listOf),
            choices("zh-CN", "chi", "cze", "eng", "hin", "jpn", "kor"),
        )
        assertEquals(listOf("cze", "jpn", "chi", "eng").map(::listOf), choices("cs-CZ", "chi", "cze", "eng", "jpn"))
    }

    @Test
    fun `以前选过以后服务器上多了别的写法，还是这一项`() {
        val chinese = AudioLanguageChoice(setOf("chi", "zho"))
        assertTrue(chinese.matches(setOf("chi")))
        assertFalse(chinese.matches(setOf("jpn")))
        assertFalse(chinese.matches(emptySet()))
    }
}
