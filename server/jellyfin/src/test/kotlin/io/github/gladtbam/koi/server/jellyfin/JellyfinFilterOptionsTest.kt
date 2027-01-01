package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    private companion object {
        const val ID = "00000000-0000-0000-0000-000000000001"
    }
}
