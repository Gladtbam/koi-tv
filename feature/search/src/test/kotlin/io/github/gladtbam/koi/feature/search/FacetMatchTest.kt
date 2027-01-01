package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.TitleFacet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FacetMatchTest {

    private fun entry(name: String, abbreviation: String, pinyin: String, kind: TitleFacet.Kind) =
        IndexedFacet(TitleFacet(kind, name, name), abbreviation, pinyin)

    private val index = listOf(
        entry("动画", "DH", "dong hua", TitleFacet.Kind.GENRE),
        entry("动作", "DZ", "dong zuo", TitleFacet.Kind.GENRE),
        entry("京都动画", "JDDH", "jing du dong hua", TitleFacet.Kind.STUDIO),
        entry("动画工房", "DHGF", "dong hua gong fang", TitleFacet.Kind.STUDIO),
        entry("动画电影", "DHDY", "dong hua dian ying", TitleFacet.Kind.TAG),
        entry("Bones", "B", "", TitleFacet.Kind.STUDIO),
    )

    private fun find(query: String, limit: Int = 24) =
        FacetMatch.find(index, query, limit).map { it.kind.name[0] + it.name }

    @Test
    fun `一样的在前，再是开头的、中间的，类型在公司和标签前面`() {
        assertEquals(listOf("G动画", "S动画工房", "T动画电影", "S京都动画"), find("动画"))
        assertEquals(listOf("G动画", "S动画工房"), find("动画", limit = 2))
        assertEquals(listOf("SBones"), find("bon"))
    }

    @Test
    fun `首字母和拼音也找得到`() {
        assertEquals(listOf("G动画", "S动画工房", "T动画电影"), find("dh"))
        assertEquals(listOf("G动作"), find("dongzuo"))
        assertEquals(listOf("S京都动画"), find("jingdu"))
        assertEquals(emptyList<String>(), find("xyz"))
    }

    @Test
    fun `只有一个字母不找，一个汉字找`() {
        assertFalse(FacetMatch.accepts("d"))
        assertFalse(FacetMatch.accepts("1"))
        assertTrue(FacetMatch.accepts("剧"))
        assertTrue(FacetMatch.accepts("dz"))
    }
}
