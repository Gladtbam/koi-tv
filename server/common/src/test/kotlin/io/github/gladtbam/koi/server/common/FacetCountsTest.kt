package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class FacetCountsTest {
    private val comedy = TitleFacet(TitleFacet.Kind.GENRE, "1", "喜剧")
    private val action = TitleFacet(TitleFacet.Kind.GENRE, "2", "动作")
    private val studio = TitleFacet(TitleFacet.Kind.STUDIO, "1", "某公司")

    @Test
    fun `一部作品里重复写的只算一次，没有名字的不算`() = runBlocking {
        val works = listOf(listOf(comedy, comedy, studio), listOf(comedy, action.copy(name = " ")), emptyList())
        assertEquals(listOf(FacetCount(comedy, 2), FacetCount(studio, 1)), countFacets { works })
    }

    @Test
    fun `一次读不完时接着读，合起来算`() = runBlocking {
        val works = List(FACET_PAGE_SIZE + 3) { if (it == 0) listOf(action) else listOf(comedy) }
        val starts = mutableListOf<Int>()
        val counts = countFacets { start ->
            starts += start
            works.drop(start).take(FACET_PAGE_SIZE)
        }
        assertEquals(listOf(0, FACET_PAGE_SIZE), starts)
        assertEquals(listOf(FacetCount(action, 1), FacetCount(comedy, FACET_PAGE_SIZE + 2)), counts)
    }
}
