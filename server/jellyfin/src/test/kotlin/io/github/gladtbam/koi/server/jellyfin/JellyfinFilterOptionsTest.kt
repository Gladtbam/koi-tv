package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinFilterOptionsTest {

    private val session = Session(
        server = ServerInfo("server", "NAS", "12.4.0", baseUrl = "http://nas", type = ServerType.JELLYFIN),
        userId = ID,
        userName = "koi",
        accessToken = "token",
    )

    private fun options(filters2: String): FilterOptions {
        val api = FakeJellyfinApi { path ->
            when (path) {
                "/Items/Filters" -> """{"Genres":[],"Tags":[],"OfficialRatings":["R"],"Years":[2019,2023]}"""
                "/Items/Filters2" -> filters2
                else -> """{"Items":[],"TotalRecordCount":0,"StartIndex":0}"""
            }
        }
        return runBlocking {
            (JellyfinFilterOptions(api.clients).options(session, ID, BrowseKind.TV_SHOWS) as ServerResult.Success).value
        }
    }

    @Test
    fun `音轨的语言用服务器给的代码，不用它拼好的名字`() {
        val languages = """{"AudioLanguages":[{"Name":"Chinese (chi)","Value":"chi"},{"Name":"jpn","Value":"jpn"}]}"""
        assertEquals(listOf("chi", "jpn"), options(languages).audioLanguages)
    }

    @Test
    fun `以前的服务器不给语言，或者读不到时，只是不能按它筛选，别的照常`() {
        for (answer in listOf("""{"Genres":[],"Tags":[]}""", "<html>", "")) {
            val options = options(answer)
            assertEquals(answer, emptyList<String>(), options.audioLanguages)
            assertEquals(answer, listOf(2023, 2019), options.years)
            assertEquals(answer, listOf("R"), options.officialRatings)
        }
    }

    @Test
    fun `标签一个媒体库一个媒体库地问，混合的库也问；有的没读到时用别的库的，都没读到才算失败`() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val asking = AtomicInteger()
        var most = 0
        var broken = 0..0
        val api = FakeJellyfinApi { path ->
            asked += path
            most = maxOf(most, asking.incrementAndGet())
            Thread.sleep(20)
            asking.decrementAndGet()
            when (path) {
                "/UserViews" -> views("movies" to 1, "tvshows" to 2, "music" to 3, null to 4)
                "/Items/Filters" ->
                    if (asked.size in broken) "<html>" else """{"Tags":["标签 ${asked.size}","共有"]}"""
                else -> ""
            }
        }
        suspend fun tags() = JellyfinFilterOptions(api.clients)
            .searchFacets(session, TitleFacet.Kind.TAG, null, BrowseKind.ALL_TITLES)
        val names = (tags() as ServerResult.Success).value.map { it.name }
        assertEquals(listOf("标签 2", "共有", "标签 3", "标签 4"), names)
        assertEquals(listOf("/UserViews", "/Items/Filters", "/Items/Filters", "/Items/Filters"), asked)
        assertEquals("同时问了几个", 1, most)

        asked.clear()
        broken = 2..3
        val retried = (tags() as ServerResult.Success).value.map { it.name }
        assertEquals("没读到的最后再问一次", listOf("标签 4", "共有", "标签 5", "标签 6"), retried)
        asked.clear()
        broken = 3..5
        assertEquals("一直读不到的不算", listOf("标签 2", "共有", "标签 6"), (tags() as ServerResult.Success).value.map { it.name })
        asked.clear()
        broken = 2..4
        assertTrue(tags() is ServerResult.Failure)
        assertEquals("连不上时不再问", 4, asked.size)
    }

    private fun views(vararg types: Pair<String?, Int>) = types.joinToString(
        ",",
        """{"Items":[""",
        """],"TotalRecordCount":${types.size},"StartIndex":0}""",
    ) { (type, id) ->
        val collection = type?.let { ""","CollectionType":"$it"""" }.orEmpty()
        """{"Id":"00000000-0000-0000-0000-00000000000$id","Name":"库 $id","Type":"CollectionFolder"$collection}"""
    }

    private companion object {
        const val ID = "00000000-0000-0000-0000-000000000001"
    }
}
