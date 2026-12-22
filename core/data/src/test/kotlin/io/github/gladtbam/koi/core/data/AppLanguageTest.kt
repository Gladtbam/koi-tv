package io.github.gladtbam.koi.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {

    @Test
    fun `存下的值能读回同一种语言`() {
        AppLanguage.entries.forEach { assertEquals(it, AppLanguage.fromStored(it.storedValue)) }
    }

    @Test
    fun `没存过或认不出时跟随系统`() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStored(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStored(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStored("fr"))
    }

    @Test
    fun `固定语言用对应的语言标签`() {
        assertEquals(null, AppLanguage.SYSTEM.languageTag)
        assertEquals("en", AppLanguage.ENGLISH.languageTag)
        assertEquals("zh-CN", AppLanguage.SIMPLIFIED_CHINESE.languageTag)
        assertEquals("zh-TW", AppLanguage.TRADITIONAL_CHINESE.languageTag)
    }
}
