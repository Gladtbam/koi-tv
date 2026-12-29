package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PremiereQuarter
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** 每个列表向服务器请求什么，和 `jellyfin-requests.txt` 逐字比对。参数拼错时服务器不报错，只会给出不对的列表。 */
class JellyfinRequestsTest {

    private fun id(number: Int) = "00000000-0000-0000-0000-%012d".format(number)

    private val session = Session(
        server = ServerInfo(
            id = "server",
            name = "NAS",
            version = "10.11.0",
            baseUrl = "http://nas",
            type = ServerType.JELLYFIN,
        ),
        userId = id(99),
        userName = "koi",
        accessToken = "token",
    )
    private val library = MediaLibrary(id = id(1), name = "电影", type = LibraryType.MOVIES, image = null)
    private val everything = BrowseFilter(
        played = PlayedFilter.UNPLAYED, favoritesOnly = true, genreIds = setOf(id(2), id(12)), year = 2019,
        tags = setOf("百合"),
        studioIds = setOf(id(3)), only4k = true,
        officialRating = "PG-13", hasSubtitles = false,
    )

    private val calls: List<Pair<String, suspend JellyfinLibraryService.() -> Any?>> = buildList {
        add("resumeItems" to { resumeItems(session, 12) })
        add("nextUp" to { nextUp(session, 12) })
        add("favorites" to { favorites(session, 24) })
        add("suggestions" to { suggestions(session, 20) })
        add("randomBackdrops" to { randomBackdrops(session, 20) })
        add("randomBackdrops 一个媒体库" to { randomBackdrops(session, 20, id(1)) })
        BrowseSort.entries.forEach { sort ->
            add("browse 剧集 $sort" to { browse(session, id(1), BrowseKind.TV_SHOWS, sort, BrowseFilter(), 60, 60) })
        }
        add("browse 电影 全部筛选" to { browse(session, id(1), BrowseKind.MOVIES, BrowseSort.DATE_ADDED, everything, 0, 60) })
        add(
            "browse 剧集 连载中" to {
                browse(
                    session,
                    id(1),
                    BrowseKind.TV_SHOWS,
                    BrowseSort.NAME,
                    BrowseFilter(status = SeriesStatus.CONTINUING, hasSubtitles = true),
                    0,
                    60,
                )
            },
        )
        add(
            "browse 剧集 首播季度" to {
                browse(
                    session,
                    id(1),
                    BrowseKind.TV_SHOWS,
                    BrowseSort.NAME,
                    BrowseFilter(year = 2025, quarter = PremiereQuarter.WINTER),
                    0,
                    60,
                )
            },
        )
        add(
            "browse 列表视图" to {
                browse(session, id(1), BrowseKind.TV_SHOWS, BrowseSort.NAME, BrowseFilter(), 60, 60, details = true)
            },
        )
        add("browse 所有作品" to { browse(session, id(1), BrowseKind.ALL_TITLES, BrowseSort.NAME, BrowseFilter(), 0, 60) })
        add("browse 文件夹" to { browse(session, id(1), BrowseKind.FOLDER, BrowseSort.NAME, BrowseFilter(), 0, 60) })
        add("browseNames 电影 全部筛选" to { browseNames(session, id(1), BrowseKind.MOVIES, BrowseSort.NAME, everything) })
        add(
            "browseNames 所有作品" to {
                browseNames(session, id(1), BrowseKind.ALL_TITLES, BrowseSort.NAME, BrowseFilter())
            },
        )
        add("filterOptions" to { filterOptions(session, id(1), BrowseKind.TV_SHOWS) })
        add("facetCounts" to { facetCounts(session, id(1), BrowseKind.TV_SHOWS) })
        add("upcomingEpisodes" to { upcomingEpisodes(session, id(1), 100) })
        add("watchHistory" to { watchHistory(session, 50, 50) })
        add("recentlyAdded" to { recentlyAdded(session, 200) })
        add("latestItems" to { latestItems(session, library, 16) })
        add("seasons" to { seasons(session, id(4)) })
        add("episodes" to { episodes(session, id(4), id(5)) })
        add("missingEpisodes" to { missingEpisodes(session, id(4)) })
        add("nextEpisode" to { nextEpisode(session, id(4), id(6)) })
        add("previousEpisode" to { previousEpisode(session, id(4), id(8)) })
        add("seriesNextUp" to { seriesNextUp(session, id(4)) })
        SearchCategory.entries.forEach { category ->
            add("search $category" to { search(session, "小书痴 & 1", category, 20) })
        }
        add("searchPeople" to { searchPeople(session, "小书痴 & 1", 20) })
        add("searchNames" to { searchNames(session) })
        add("itemsByIds" to { itemsByIds(session, listOf(id(6), id(7))) })
        add("personItems" to { personItems(session, id(9), 100) })
        add("collections" to { collections(session) })
        add("collectionItemIds" to { collectionItemIds(session, id(10)) })
        add("similarItems" to { similarItems(session, id(6), 16) })
        add("extras" to { extras(session, id(6)) })
        add("additionalParts" to { additionalParts(session, id(6)) })
        add("deleteItem" to { deleteItem(session, id(6)) })
        add("refreshLibraries" to { refreshLibraries(session) })
        val series = MediaItem(id = id(6), type = MediaType.SERIES, name = "某部剧")
        add("refreshMetadata 补全" to { refreshMetadata(session, series, replaceAll = false) })
        add("refreshMetadata 全部替换" to { refreshMetadata(session, series, replaceAll = true) })
    }

    @Test
    fun `请求的地址和参数`() {
        val api = FakeJellyfinApi { path ->
            if (ARRAYS.any(path::endsWith)) {
                "[]"
            } else {
                """{"Items":[{"Id":"${id(7)}","Type":"Episode"},{"Id":"${id(8)}","Type":"Episode"}],""" +
                    """"TotalRecordCount":2,"StartIndex":0}"""
            }
        }
        val service = JellyfinLibraryService(api.clients)
        val actual = calls.joinToString("\n\n") { (name, call) ->
            api.requests.clear()
            runBlocking { service.call() }
            // 同时发的几个先后不定
            (listOf(name) + if (name in PARALLEL) api.requests.sorted() else api.requests.toList()).joinToString("\n")
        }

        val expected = checkNotNull(javaClass.getResource("/jellyfin-requests.txt")).readText().trim()
        assertEquals(expected, actual)
    }

    @Test
    fun `每一类有多少部由库里的作品数出来，ID 和详情页上的一样`() {
        val api = FakeJellyfinApi {
            """{"Items":[{"GenreItems":[{"Id":"${id(1)}","Name":"喜剧"}],"Studios":[{"Id":"${id(3)}","Name":"某公司"}]},""" +
                """{"GenreItems":[{"Id":"${id(1)}","Name":"喜剧"},{"Id":"${id(2)}","Name":"动作"}],"Studios":[]},{}]}"""
        }
        val counts = runBlocking { JellyfinLibraryService(api.clients).facetCounts(session, id(9), BrowseKind.MOVIES) }
        assertEquals(
            listOf(
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, id(1), "喜剧"), 2),
                FacetCount(TitleFacet(TitleFacet.Kind.STUDIO, id(3), "某公司"), 1),
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, id(2), "动作"), 1),
            ),
            (counts as ServerResult.Success).value,
        )
    }

    @Test
    fun `按 ID 读很多条目时分几次读，顺序不变`() {
        val api =
            FakeJellyfinApi {
                "{\"Items\":[{\"Id\":\"${id(7)}\",\"Type\":\"Movie\"},{\"Id\":\"${id(150)}\",\"Type\":\"Movie\"}]," +
                    "\"TotalRecordCount\":2,\"StartIndex\":0}"
            }
        val ids = (250 downTo 1).map(::id)
        val result = runBlocking { JellyfinLibraryService(api.clients).itemsByIds(session, ids + id(7)) }
        assertEquals(listOf(100, 100, 50), api.requests.map { it.split("ids=").size - 1 })
        assertEquals(listOf(id(150), id(7)), (result as ServerResult.Success).value.map { it.id })
    }

    private companion object {
        /** 直接返回数组的接口。 */
        val ARRAYS = listOf("/Latest", "/LocalTrailers", "/SpecialFeatures")
        val PARALLEL = setOf("filterOptions", "extras", "missingEpisodes")
    }
}
