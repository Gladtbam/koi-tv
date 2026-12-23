package io.github.gladtbam.koi.feature.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchKeyboardTest {

    private fun type(keys: List<SearchKey>, start: String = "") = keys.fold(start) { text, key -> key.applyTo(text) }

    @Test
    fun `字母和数字正好排满六行六列`() {
        assertEquals(listOf("abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890"), SEARCH_KEYS)
    }

    @Test
    fun `按键接在末尾，删除去掉最后一个字，清空全部去掉`() {
        assertEquals("bhz", type("bhzj".map(SearchKey::Type) + SearchKey.Delete))
        assertEquals("冰", type(listOf(SearchKey.Delete), start = "冰海"))
        assertEquals("", type(listOf(SearchKey.Delete)))
        assertEquals("", type(listOf(SearchKey.Clear), start = "冰海"))
    }

    @Test
    fun `空格只能加在词后面`() {
        assertEquals("", type(listOf(SearchKey.Type(' '))))
        assertEquals("one ", type("one ".map(SearchKey::Type)))
    }
}
