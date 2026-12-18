package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.SearchCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialsSearchTest {

    private fun indexed(id: String, abbreviation: String, category: SearchCategory = SearchCategory.SERIES) =
        IndexedName(id, category, abbreviation)

    @Test
    fun `只有字母和数字、至少两个字、含字母的词才按首字母找`() {
        assertTrue(InitialsSearch.accepts("bhzj"))
        assertTrue(InitialsSearch.accepts("BH"))
        assertTrue(InitialsSearch.accepts("hy2"))
        assertFalse(InitialsSearch.accepts("b"))
        assertFalse(InitialsSearch.accepts("86"))
        assertFalse(InitialsSearch.accepts("冰海"))
        assertFalse(InitialsSearch.accepts("bh zj"))
        assertFalse(InitialsSearch.accepts("re:zero"))
    }

    @Test
    fun `开头匹配排在中间匹配前面，不分大小写`() {
        val index = listOf(indexed("middle", "XBHZ"), indexed("prefix", "BHZJ"), indexed("none", "ABC"))

        assertEquals(mapOf(SearchCategory.SERIES to listOf("prefix", "middle")), InitialsSearch.match(index, "bhz", 10))
    }

    @Test
    fun `两个字母只按开头找`() {
        val index = listOf(indexed("middle", "XBH"), indexed("prefix", "BHZJ"))

        assertEquals(mapOf(SearchCategory.SERIES to listOf("prefix")), InitialsSearch.match(index, "bh", 10))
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
            InitialsSearch.match(index, "bh", 2),
        )
    }
}
