package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PremiereQuarter
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Studio
import io.github.gladtbam.koi.core.model.TitleFacet
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyLibraryTest {

    private val session = Session(
        server = ServerInfo("bef2", "Emby", "4.10.3.0", ServerType.EMBY, "https://nas/emby"),
        userId = "u1",
        userName = "koi",
        accessToken = "secret-token",
    )

    /** 记下请求的地址，回一个只有一部电影的列表；[failingPaths] 里的接口回 500。 */
    private val requests = CopyOnWriteArrayList<HttpUrl>()
    private val methods = CopyOnWriteArrayList<String>()

    private val failingPaths = mutableSetOf<String>()

    /** 从 e1 往后列时，中间隔着这么多没有文件的集，最后是有文件的 e9；为 null 时后面什么都没有。 */
    private var gap: Int? = 0

    private fun following(limit: Int): String {
        fun episode(id: String, location: String) = """{"Id":"$id","Type":"Episode","LocationType":"$location"}"""
        val rest = gap?.let { List(it) { index -> episode("v$index", "Virtual") } + episode("e9", "FileSystem") }
        val all = listOf(episode("e1", "FileSystem")) + rest.orEmpty()
        return all.take(limit).joinToString(",", """{"Items":[""", "]}")
    }

    /** 对各个接口回的状态码；没有的回 200。 */
    private val statuses = mutableMapOf<String, Int>()

    private val service = EmbyLibraryService(
        EmbyHttp(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val url = chain.request().url
                    requests += url
                    methods += chain.request().method
                    val body = when (url.encodedPath.substringAfterLast('/')) {
                        "Years" -> """{"Items":[{"Id":"2019","Name":"2019"},{"Id":"2023","Name":"2023"}]}"""
                        "Studios" -> """{"Items":[{"Id":"7","Name":"某制作公司"}]}"""
                        "StreamLanguages" -> """{"Items":[{"Name":"chi"},{"Name":"jpn"},{"Name":"und"}]}"""
                        // 分级没有自己的页面，ID 不一定有，也可能不是字符串
                        "OfficialRatings" -> """{"Items":[{"Name":"PG-13","Id":5},{"Name":"TV-14"},{"Name":""}]}"""
                        "Upcoming" -> UPCOMING
                        "Persons" -> PERSONS
                        "Episodes", "Missing" -> if (url.queryParameter("StartItemId") == null) {
                            EPISODES
                        } else {
                            following(url.queryParameter("Limit")!!.toInt())
                        }
                        "Items" -> when (url.queryParameter("SortBy")) {
                            "DatePlayed" -> HISTORY
                            "DateCreated" -> ADDED
                            else -> if ("Genres" in url.queryParameter("Fields").orEmpty()) TAGGED else ITEMS
                        }
                        else -> ITEMS
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(
                            if (url.encodedPath.substringAfterLast('/') in failingPaths) {
                                500
                            } else {
                                statuses[
                                    url.encodedPath.substringAfterLast(
                                        '/',
                                    ),
                                ] ?: 200
                            },
                        )
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build(),
            EmbyClientInfo("Koi", "0.1.0", "dev1") { "TV" },
        ),
    )

    @Test
    fun `卡片列表请求年份、集数和是不是连载中，卡片上显示得出来`() = runBlocking {
        val result = service.favorites(session, limit = 10)

        assertEquals(
            "ProductionYear,OriginalTitle,CommunityRating,RecursiveItemCount,Status",
            requests.single().queryParameter("Fields"),
        )
        val item = (result as ServerResult.Success).value.single()
        assertEquals(MediaType.MOVIE, item.type)
        assertEquals(2019, item.productionYear)
    }

    @Test
    fun `单集列表另外要简介时也带上年份`() = runBlocking {
        service.episodes(session, seriesId = "s1", seasonId = "season1")

        assertEquals(
            setOf("ProductionYear", "OriginalTitle", "CommunityRating", "Overview"),
            requests.single().queryParameter("Fields")!!.split(',').toSet(),
        )
    }

    @Test
    fun `屏保的随机背景图也带年份`() = runBlocking {
        service.randomBackdrops(session, limit = 30)

        service.randomBackdrops(session, limit = 10, libraryId = "7")

        assertEquals("ProductionYear,OriginalTitle,CommunityRating", requests.first().queryParameter("Fields"))
        assertEquals("Random", requests.first().queryParameter("SortBy"))
        assertEquals(listOf(null, "7"), requests.map { it.queryParameter("ParentId") })
    }

    @Test
    fun `筛选条件和排序写进请求`() = runBlocking {
        val filter = BrowseFilter(
            year = 2023,
            tags = setOf("治愈", "日常"),
            studioIds = setOf("7"),
            only4k = true,
            status = SeriesStatus.ENDED,
            officialRating = "TV-14",
            hasSubtitles = false,
        )
        service.browse(session, "lib", BrowseKind.TV_SHOWS, BrowseSort.LAST_PLAYED, filter, startIndex = 0, limit = 60)
        service.browse(session, "lib", BrowseKind.MOVIES, BrowseSort.RATING, BrowseFilter(), startIndex = 0, limit = 60)
        service.browse(
            session,
            "lib",
            BrowseKind.MOVIES,
            BrowseSort.RUNTIME,
            BrowseFilter(),
            startIndex = 0,
            limit = 60,
        )

        val (filtered, plain, shortest) = requests
        assertEquals(
            listOf("2023", "治愈|日常", "7", "true", "Ended", "TV-14", "false"),
            listOf("Years", "Tags", "StudioIds", "Is4K", "SeriesStatus", "OfficialRatings", "HasSubtitles")
                .map(filtered::queryParameter),
        )
        assertEquals("SeriesDatePlayed,SortName", filtered.queryParameter("SortBy"))
        assertEquals("CommunityRating,SortName", plain.queryParameter("SortBy"))
        assertEquals("Descending,Ascending", plain.queryParameter("SortOrder"))
        assertEquals("Runtime,SortName", shortest.queryParameter("SortBy"))
        assertEquals("Ascending,Ascending", shortest.queryParameter("SortOrder"))
        for (name in listOf("Is4K", "SeriesStatus", "OfficialRatings", "HasSubtitles")) {
            assertNull(plain.queryParameter(name))
        }
    }

    @Test
    fun `列表视图另外要简介和评分，海报墙不要`() = runBlocking {
        for (details in listOf(false, true)) {
            service.browse(
                session,
                "lib",
                BrowseKind.TV_SHOWS,
                BrowseSort.NAME,
                BrowseFilter(),
                startIndex = 60,
                limit = 60,
                details = details,
            )
        }

        assertEquals(
            listOf(
                "ProductionYear,OriginalTitle,CommunityRating,RecursiveItemCount,Status",
                "ProductionYear,OriginalTitle,CommunityRating,RecursiveItemCount,Status,Overview",
            ),
            requests.map { it.queryParameter("Fields") },
        )
        assertEquals(listOf("60", "60"), requests.map { it.queryParameter("StartIndex") })
    }

    @Test
    fun `选了首播季度时按首播日期筛选，不再按年份`() = runBlocking {
        val filter = BrowseFilter(year = 2025, quarter = PremiereQuarter.WINTER)
        service.browse(session, "lib", BrowseKind.TV_SHOWS, BrowseSort.NAME, filter, startIndex = 0, limit = 60)

        val request = requests.single()
        assertNull(request.queryParameter("Years"))
        assertEquals("2024-12-22T00:00:00Z", request.queryParameter("MinPremiereDate"))
        assertEquals("2025-03-21T23:59:59Z", request.queryParameter("MaxPremiereDate"))
    }

    @Test
    fun `看同类时列出整个服务器上的电影和剧集`() = runBlocking {
        service.browse(
            session,
            "",
            BrowseKind.ALL_TITLES,
            BrowseSort.NAME,
            BrowseFilter(genreIds = setOf("4186")),
            startIndex = 0,
            limit = 60,
        )

        val request = requests.single()
        assertNull(request.queryParameter("ParentId"))
        assertEquals(
            listOf("true", "Movie,Series", "4186"),
            listOf("Recursive", "IncludeItemTypes", "GenreIds").map(request::queryParameter),
        )
    }

    @Test
    fun `年份从新到旧，标签读不到时当作没有，剧集库不列 4K、字幕和音轨语言`() = runBlocking {
        failingPaths += "Tags"
        val series = (service.filterOptions(session, "lib", BrowseKind.TV_SHOWS) as ServerResult.Success).value

        assertEquals(listOf(2023, 2019), series.years)
        assertEquals(listOf(Studio("7", "某制作公司")), series.studios)
        assertEquals(emptyList<String>(), series.tags)
        assertEquals(listOf("PG-13", "TV-14"), series.officialRatings)
        assertFalse(series.supports4k)
        assertFalse(series.supportsSubtitles)
        assertEquals(emptyList<String>(), series.audioLanguages)
        assertFalse(requests.any { "StreamLanguages" in it.encodedPath })

        val movies = (service.filterOptions(session, "lib", BrowseKind.MOVIES) as ServerResult.Success).value
        assertTrue(movies.supports4k)
        assertTrue(movies.supportsSubtitles)
        assertEquals(listOf("chi", "jpn", "und"), movies.audioLanguages)
    }

    @Test
    fun `每一类有多少部由库里的作品数出来，一部作品里重复写的只算一次`() = runBlocking {
        val counts = (service.facetCounts(session, "lib", BrowseKind.TV_SHOWS) as ServerResult.Success).value

        assertEquals(
            setOf(
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, "1", "喜剧"), 2),
                FacetCount(TitleFacet(TitleFacet.Kind.GENRE, "2", "动作"), 1),
                FacetCount(TitleFacet(TitleFacet.Kind.STUDIO, "1", "某公司"), 1),
            ),
            counts.toSet(),
        )
        val request = requests.single()
        assertEquals(
            listOf("lib", "Series", "true"),
            listOf("ParentId", "IncludeItemTypes", "Recursive").map(request::queryParameter),
        )
    }

    @Test
    fun `前面的代理回 401、或者只是没有权限时，不当成令牌失效`() = runBlocking {
        statuses["Genres"] = 401
        assertEquals(
            "登录了就能读的还读得到，说明令牌还有效",
            ServerResult.Failure(ServerError.UNKNOWN),
            service.filterOptions(session, "lib", BrowseKind.MOVIES),
        )
        statuses["Endpoint"] = 401
        assertEquals(
            ServerResult.Failure(ServerError.SESSION_EXPIRED),
            service.filterOptions(session, "lib", BrowseKind.MOVIES),
        )
        for (unsure in listOf(502, 503)) {
            statuses["Endpoint"] = unsure
            assertEquals(
                "没法确认令牌还有没有效时不退出登录",
                ServerResult.Failure(ServerError.UNREACHABLE),
                service.filterOptions(session, "lib", BrowseKind.MOVIES),
            )
        }
        // 谁都能读的公开信息也不让，说明不是服务器回的
        statuses["Public"] = 401
        assertEquals(
            ServerResult.Failure(ServerError.UNKNOWN),
            service.filterOptions(session, "lib", BrowseKind.MOVIES),
        )
    }

    @Test
    fun `类型读不到时整个读取算失败，下次打开面板再读`() = runBlocking {
        failingPaths += "Genres"
        assertTrue(service.filterOptions(session, "lib", BrowseKind.MOVIES) is ServerResult.Failure)
    }

    @Test
    fun `播出日历按首播日期排，没有日期的不要，还没有文件的打不开`() = runBlocking {
        val episodes = (service.upcomingEpisodes(session, "lib", limit = 50) as ServerResult.Success).value

        assertEquals(listOf("e1", "e2"), episodes.map { it.item.id })
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 10)), episodes.map { it.airDate })
        assertEquals(listOf(true, false), episodes.map { it.available })
        assertEquals("lib", requests.single().queryParameter("ParentId"))
    }

    @Test
    fun `按名字搜演职人员，总数是 0 也照样列出，没有名字的不要`() = runBlocking {
        val people = (service.searchPeople(session, "某", limit = 24) as ServerResult.Success).value

        val request = requests.single()
        assertEquals("/emby/Persons", request.encodedPath)
        assertEquals(listOf("某", "u1", "24"), listOf("SearchTerm", "UserId", "Limit").map(request::queryParameter))
        assertEquals(listOf("p1" to "某演员", "p2" to "某导演"), people.map { it.id to it.name })
        assertTrue(people[0].image!!.url.startsWith("https://nas/emby/Items/p1/Images/Primary"))
        assertNull(people[1].image)
    }

    @Test
    fun `某人参与过的，年份新的在前，同一年的按名称从前往后`() = runBlocking {
        service.personItems(session, "p1", limit = 100)
        val request = requests.single()
        val orders = request.queryParameter("SortBy")!!.split(",").zip(request.queryParameter("SortOrder")!!.split(","))
        assertEquals(
            listOf("ProductionYear" to "Descending", "PremiereDate" to "Descending", "SortName" to "Ascending"),
            orders,
        )
    }

    @Test
    fun `观看历史请求最后播放的时间，没放过的不列`() = runBlocking {
        val page = (service.watchHistory(session, startIndex = 0, limit = 60) as ServerResult.Success).value

        assertEquals(
            "ProductionYear,OriginalTitle,CommunityRating,UserDataLastPlayedDate",
            requests.single().queryParameter("Fields"),
        )
        assertEquals("Descending", requests.single().queryParameter("SortOrder"))
        assertEquals(listOf("h1"), page.items.map { it.item.id })
        assertEquals(Instant.parse("2026-12-22T15:08:56Z"), page.items.single().lastPlayed)
        assertEquals(null, page.nextStart)
    }

    @Test
    fun `最近入库的带入库时间，没有文件的和没有时间的不算`() = runBlocking {
        val added = (service.recentlyAdded(session, limit = 200) as ServerResult.Success).value

        assertEquals("IsUnplayed", requests.single().queryParameter("Filters"))
        assertEquals("DateCreated", requests.single().queryParameter("Fields"))
        assertEquals(listOf("a1" to Instant.parse("2026-12-22T21:33:55Z")), added.map { it.item.id to it.addedAt })
        assertEquals("s1", added.single().item.seriesId)
    }

    @Test
    fun `下一集跳过没有文件的，隔得再多也找得到，不当成最后一集`() = runBlocking {
        suspend fun next() = (service.nextEpisode(session, "s1", "e1") as ServerResult.Success).value?.id
        gap = 2
        assertEquals("e9", next())
        assertEquals("平时只问一次", 1, requests.size)
        gap = 30
        assertEquals("e9", next())
        requests.clear()
        gap = null
        assertEquals(null, next())
        assertEquals(1, requests.size)
    }

    @Test
    fun `缺失的单集分播过的和还没播的两处问，没有 ID 的也分得开`() = runBlocking {
        val missing = (service.missingEpisodes(session, "s1") as ServerResult.Success).value

        assertEquals(setOf("/emby/Shows/Missing", "/emby/Shows/Upcoming"), requests.map { it.encodedPath }.toSet())
        assertTrue(requests.all { it.queryParameter("ParentId") == "s1" })
        assertTrue(requests.all { "PremiereDate" in it.queryParameter("Fields")!!.split(',') })
        // 有文件的（FileSystem）不要
        assertEquals(listOf(2, 3), missing.take(2).map { it.item.episodeNumber })
        assertEquals(4, missing.map { it.item.id }.toSet().size)
        assertTrue(missing.none { it.item.id.isEmpty() })
        assertEquals(LocalDate.of(2027, 1, 10), missing.first().airDate)
        assertEquals("第 1 季", missing.first().seasonName)

        // 平常的单集列表不含它们
        val episodes = (service.episodes(session, "s1", "season1") as ServerResult.Success).value
        assertEquals(listOf("e1"), episodes.map { it.id })
    }

    @Test
    fun `扫描媒体库、刷新资料，剧集连同各季和各集，图片不替换`() = runBlocking {
        assertEquals(ServerResult.Success(Unit), service.refreshLibraries(session))
        service.refreshMetadata(session, MediaItem(id = "s1", type = MediaType.SERIES, name = "某部剧"), replaceAll = true)
        service.refreshMetadata(
            session,
            MediaItem(id = "m1", type = MediaType.MOVIE, name = "某部电影"),
            replaceAll = false,
        )

        assertEquals(listOf("POST", "POST", "POST"), methods)
        assertEquals(
            listOf("/emby/Library/Refresh", "/emby/Items/s1/Refresh", "/emby/Items/m1/Refresh"),
            requests.map { it.encodedPath },
        )
        fun parameters(url: HttpUrl) = url.queryParameterNames.associateWith { url.queryParameter(it) }
        assertEquals(
            mapOf(
                "MetadataRefreshMode" to "FullRefresh",
                "ImageRefreshMode" to "FullRefresh",
                "ReplaceAllMetadata" to "true",
                "ReplaceAllImages" to "false",
                "Recursive" to "true",
            ),
            parameters(requests[1]),
        )
        assertEquals("false", requests[2].queryParameter("ReplaceAllMetadata"))
        assertEquals("false", requests[2].queryParameter("Recursive"))
    }

    private companion object {
        const val EPISODES = """{"Items":[""" +
            """{"Id":"e1","Name":"某一集","Type":"Episode","LocationType":"FileSystem","ParentIndexNumber":1,""" +
            """"IndexNumber":1},""" +
            """{"Name":"TBA","Type":"Episode","LocationType":"Virtual","ParentIndexNumber":1,"IndexNumber":2,""" +
            """"SeasonName":"第 1 季","PremiereDate":"2027-01-10T00:00:00.0000000Z"},""" +
            """{"Name":"TBA","Type":"Episode","LocationType":"Virtual","ParentIndexNumber":1,"IndexNumber":3}]}"""

        const val HISTORY = """{"Items":[{"Id":"h1","Name":"某一集","Type":"Episode",""" +
            """"UserData":{"PlaybackPositionTicks":0,"Played":true,""" +
            """"LastPlayedDate":"2026-12-22T15:08:56.0000000Z"}},""" +
            """{"Id":"h2","Name":"没放过","Type":"Episode","UserData":{"PlaybackPositionTicks":0,"Played":false}}]}"""

        const val ADDED =
            """{"Items":[{"Id":"a1","Name":"某一集","Type":"Episode","SeriesId":"s1",""" +
                """"DateCreated":"2026-12-22T21:33:55.0000000Z"},""" +
                """{"Id":"a2","Name":"没有文件","Type":"Episode","LocationType":"Virtual",""" +
                """"DateCreated":"2026-12-22T21:33:55.0000000Z"},""" +
                """{"Id":"a3","Name":"没有时间","Type":"Movie"}]}"""

        const val PERSONS = """{"Items":[{"Id":"p1","Name":"某演员","Type":"Person","ImageTags":{"Primary":"t1"}},""" +
            """{"Id":"p2","Name":"某导演","Type":"Person"},{"Id":"p3","Type":"Person"}],"TotalRecordCount":0}"""

        const val UPCOMING = """{"Items":[""" +
            """{"Id":"e2","Name":"TBA","Type":"Episode","LocationType":"Virtual",""" +
            """"PremiereDate":"2027-01-10T00:00:00.0000000Z"},""" +
            """{"Id":"e3","Name":"TBA","Type":"Episode","LocationType":"Virtual"},""" +
            """{"Id":"e1","Name":"某一集","Type":"Episode","LocationType":"FileSystem",""" +
            """"PremiereDate":"2026-12-27T16:00:00.0000000Z"}]}"""

        /** 两部剧的类型和制作公司；第一部里“喜剧”写了两遍。 */
        const val TAGGED = """{"Items":[{"Id":"s1","Name":"甲","Type":"Series",""" +
            """"GenreItems":[{"Name":"喜剧","Id":1},{"Name":"喜剧","Id":1},{"Name":"动作","Id":2}],""" +
            """"Studios":[{"Name":"某公司","Id":1}]},""" +
            """{"Id":"s2","Name":"乙","Type":"Series","GenreItems":[{"Name":"喜剧","Id":1}],"Studios":[]}]}"""

        const val ITEMS = """{"Items":[{"Id":"m1","Name":"某部电影","Type":"Movie","ProductionYear":2019,""" +
            """"BackdropImageTags":["b1"],"ImageTags":{"Primary":"p1"}}],"TotalRecordCount":1}"""
    }
}
