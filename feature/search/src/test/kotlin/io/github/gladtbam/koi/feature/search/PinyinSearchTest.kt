package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.SearchCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinSearchTest {

    private fun indexed(id: String, abbreviation: String, category: SearchCategory = SearchCategory.SERIES) =
        IndexedName(id, category, abbreviation)

    @Test
    fun `只有字母和数字、至少两个字、含字母的词才按拼音找，空格不算`() {
        assertTrue(PinyinSearch.accepts("bhzj"))
        assertTrue(PinyinSearch.accepts("BH"))
        assertTrue(PinyinSearch.accepts("hy2"))
        assertFalse(PinyinSearch.accepts("b"))
        assertFalse(PinyinSearch.accepts("86"))
        assertFalse(PinyinSearch.accepts("冰海"))
        assertTrue(PinyinSearch.accepts("bing hai"))
        assertFalse(PinyinSearch.accepts("b "))
        assertFalse(PinyinSearch.accepts("re:zero"))
    }

    @Test
    fun `开头匹配排在中间匹配前面，不分大小写`() {
        val index = listOf(indexed("middle", "XBHZ"), indexed("prefix", "BHZJ"), indexed("none", "ABC"))

        assertEquals(mapOf(SearchCategory.SERIES to listOf("prefix", "middle")), PinyinSearch.match(index, "bhz", 10))
    }

    @Test
    fun `两个字母只按开头找`() {
        val index = listOf(indexed("middle", "XBH"), indexed("prefix", "BHZJ"))

        assertEquals(mapOf(SearchCategory.SERIES to listOf("prefix")), PinyinSearch.match(index, "bh", 10))
    }

    @Test
    fun `每一类分别限制条数，没有匹配的分类不列`() {
        val index = listOf(
            indexed("s1", "BH"),
            indexed("s2", "BHA"),
            indexed("s3", "BHB"),
            indexed("m1", "BHC", SearchCategory.MOVIES),
            indexed("v1", "XY", SearchCategory.VIDEOS),
        )

        assertEquals(
            mapOf(SearchCategory.SERIES to listOf("s1", "s2"), SearchCategory.MOVIES to listOf("m1")),
            PinyinSearch.match(index, "bh", 2),
        )
    }

    @Test
    fun `全拼从头对上的排在首字母后面、中间对上的前面`() {
        fun named(id: String, abbreviation: String, pinyin: String) =
            IndexedName(id, SearchCategory.SERIES, abbreviation, pinyin)
        val index = listOf(
            named("inside", "XH", "xin hai"),
            named("pinyin", "HZW", "hai zei wang"),
            named("middle", "AHAI", "ai hao ai ia"),
            named("initials", "HAI", "hua a yi"),
            named("none", "ZL", "zhong li"),
        )
        fun found(query: String) = PinyinSearch.match(index, query, 10)[SearchCategory.SERIES]
        assertEquals(listOf("initials", "pinyin", "middle", "inside"), found("hai"))
        assertEquals(listOf("pinyin"), found("Hai Zei"))
        assertEquals(listOf("initials", "pinyin"), found("ha"))
    }
}
