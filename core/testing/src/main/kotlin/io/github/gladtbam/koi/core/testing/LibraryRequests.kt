package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PremiereQuarter
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

/**
 * 把读取媒体库的每个接口都调用一遍，记下各自向服务器发了什么请求，和存着的文件比较：
 * 改代码时不小心动了地址或参数，马上看得出来。[id] 把编号变成这种服务器的条目 ID。
 */
class LibraryRequests(private val session: Session, private val id: (Int) -> String) {

    private val library = MediaLibrary(id = id(1), name = "电影", type = LibraryType.MOVIES, image = null)
    private val everything = BrowseFilter(
        played = PlayedFilter.UNPLAYED, favoritesOnly = true, genreIds = setOf(id(2), id(12)), year = 2019,
        tags = setOf("百合"),
        studioIds = setOf(id(3)), only4k = true,
        officialRating = "PG-13", hasSubtitles = false, audioLanguages = setOf("jpn", "chi"),
    )

    private val calls: List<Pair<String, suspend MediaLibraryService.() -> Any?>> = buildList {
        add("libraries" to { libraries(session) })
        add("resumeItems" to { resumeItems(session, 12) })
        add("nextUp" to { nextUp(session, 12) })
        add("nextUp 最近看过的" to { nextUp(session, 12, Instant.parse("2026-12-02T03:04:05.678Z")) })
        add("favorites" to { favorites(session, 24) })
        add("suggestions" to { suggestions(session, 20) })
        add("randomBackdrops" to { randomBackdrops(session, 20) })
        add("randomBackdrops 一个媒体库" to { randomBackdrops(session, 20, id(1)) })
        BrowseSort.entries.forEach { sort ->
            add("browse 剧集 $sort" to { browse(session, BrowseQuery(id(1), BrowseKind.TV_SHOWS, sort), 60, 60) })
            add(
                "browse 电影 $sort 反过来" to {
                    browse(session, BrowseQuery(id(1), BrowseKind.MOVIES, sort, reversed = true), 0, 60)
                },
            )
        }
        add(
            "browse 电影 全部筛选" to
                { browse(session, BrowseQuery(id(1), BrowseKind.MOVIES, BrowseSort.DATE_ADDED, everything), 0, 60) },
        )
        add(
            "browse 剧集 连载中" to {
                browse(
                    session,
                    BrowseQuery(
                        id(1),
                        BrowseKind.TV_SHOWS,
                        filter = BrowseFilter(status = SeriesStatus.CONTINUING, hasSubtitles = true),
                    ),
                    0,
                    60,
                )
            },
        )
        add(
            "browse 剧集 首播季度" to {
                browse(
                    session,
                    BrowseQuery(
                        id(1),
                        BrowseKind.TV_SHOWS,
                        filter = BrowseFilter(year = 2025, quarter = PremiereQuarter.WINTER),
                    ),
                    0,
                    60,
                )
            },
        )
        add(
            "browse 剧集 一段年份" to {
                browse(
                    session,
                    BrowseQuery(id(1), BrowseKind.TV_SHOWS, filter = BrowseFilter(year = 2018, lastYear = 2020)),
                    0,
                    60,
                )
            },
        )
        add(
            "browse 列表视图" to {
                browse(session, BrowseQuery(id(1), BrowseKind.TV_SHOWS), 60, 60, details = true)
            },
        )
        add("browse 所有作品" to { browse(session, BrowseQuery(id(1), BrowseKind.ALL_TITLES), 0, 60) })
        add("browse 收藏" to { browse(session, BrowseQuery("", BrowseKind.FAVORITES), 0, 60) })
        add("browse 文件夹" to { browse(session, BrowseQuery(id(1), BrowseKind.FOLDER), 0, 60) })
        add(
            "browse 文件夹在前" to {
                browse(
                    session,
                    BrowseQuery(id(1), BrowseKind.FOLDER, BrowseSort.YEAR, reversed = true, foldersFirst = true),
                    0,
                    60,
                )
            },
        )
        add("browse 合集" to { browse(session, BrowseQuery(id(1), BrowseKind.COLLECTIONS), 0, 60) })
        add(
            "browseNames 电影 全部筛选" to
                { browseNames(session, BrowseQuery(id(1), BrowseKind.MOVIES, filter = everything)) },
        )
        add(
            "browseNames 所有作品" to {
                browseNames(session, BrowseQuery(id(1), BrowseKind.ALL_TITLES))
            },
        )
        add(
            "browseNames 反过来" to {
                browseNames(session, BrowseQuery(id(1), BrowseKind.MOVIES, reversed = true))
            },
        )
        add(
            "browseNames 按年份" to {
                browseNames(session, BrowseQuery(id(1), BrowseKind.TV_SHOWS, BrowseSort.YEAR))
            },
        )
        add(
            "browseNames 文件夹在前" to {
                browseNames(session, BrowseQuery(id(1), BrowseKind.FOLDER, foldersFirst = true))
            },
        )
        for (grouped in listOf(true, false)) {
            val query = BrowseQuery(id(1), BrowseKind.MOVIES, groupCollections = grouped)
            val how = if (grouped) "合集合成一张" else "合集分开列"
            add("browse 电影 $how" to { browse(session, query, 0, 60) })
            add("browseNames 电影 $how" to { browseNames(session, query) })
        }
        add("filterOptions" to { filterOptions(session, id(1), BrowseKind.TV_SHOWS) })
        add("filterOptions 电影" to { filterOptions(session, id(1), BrowseKind.MOVIES) })
        add("facetCounts" to { facetCounts(session, id(1), BrowseKind.TV_SHOWS) })
        add("upcomingEpisodes" to { upcomingEpisodes(session, id(1), 100) })
        add(
            "airedEpisodes" to {
                airedEpisodes(session, id(1), LocalDate.of(2026, 11, 12), LocalDate.of(2027, 1, 1), 1000)
            },
        )
        add("watchHistory" to { watchHistory(session, 50, 50) })
        add("recentlyAdded" to { recentlyAdded(session, 200) })
        add("latestItems" to { latestItems(session, library, 16) })
        add("itemDetail" to { itemDetail(session, id(4)) })
        add("seasons" to { seasons(session, id(4)) })
        add("episodes" to { episodes(session, id(4), id(5)) })
        add("missingEpisodes" to { missingEpisodes(session, id(4)) })
        add("nextEpisode" to { nextEpisode(session, id(4), id(6)) })
        add("previousEpisode" to { previousEpisode(session, id(4), id(8)) })
        add("seriesNextUp" to { seriesNextUp(session, id(4)) })
        SearchCategory.entries.forEach { category ->
            add("search $category" to { search(session, "小书痴 & 1", category, 20) })
        }
        add(
            "search 一个媒体库" to { search(session, "小书痴 & 1", SearchCategory.SERIES, 20, libraryId = id(1)) },
        )
        add("searchPeople" to { searchPeople(session, "小书痴 & 1", 20) })
        add("searchNames" to { searchNames(session) })
        add("searchNames 一个媒体库" to { searchNames(session, libraryId = id(1)) })
        for (type in TitleFacet.Kind.entries) {
            add("searchFacets $type" to { searchFacets(session, type) })
            add("searchFacets $type 一个媒体库" to { searchFacets(session, type, id(1), BrowseKind.TV_SHOWS) })
        }
        add("itemsByIds" to { itemsByIds(session, listOf(id(6), id(7))) })
        add("person" to { person(session, id(9)) })
        add("personItems" to { personItems(session, id(9), 100) })
        add("collections" to { collections(session) })
        add("collectionItemIds" to { collectionItemIds(session, id(10)) })
        add("similarItems" to { similarItems(session, id(6), 16) })
        add("extras" to { extras(session, id(6)) })
        add("additionalParts" to { additionalParts(session, id(6)) })
        add("setFavorite 收藏" to { setFavorite(session, id(6), true) })
        add("setFavorite 取消" to { setFavorite(session, id(6), false) })
        add("setPlayed 看过" to { setPlayed(session, id(6), true) })
        add("setPlayed 没看过" to { setPlayed(session, id(6), false) })
        add("removeFromResume" to { removeFromResume(session, id(6)) })
        add("deletePaths" to { deletePaths(session, id(6)) })
        add("deleteItem" to { deleteItem(session, id(6)) })
        add("refreshLibraries" to { refreshLibraries(session) })
        val series = MediaItem(id = id(6), type = MediaType.SERIES, name = "某部剧")
        add("refreshMetadata 补全" to { refreshMetadata(session, series, replaceAll = false) })
        add("refreshMetadata 全部替换" to { refreshMetadata(session, series, replaceAll = true) })
    }

    /** 每次调用的名字后面跟着它发的请求。[requests] 是测试用的服务器收到的，调用前清空。 */
    fun record(service: MediaLibraryService, requests: MutableList<String>): String =
        calls.joinToString("\n\n") { (name, call) ->
            requests.clear()
            runBlocking { service.call() }
            // 同时发的几个先后不定
            (listOf(name) + if (name in PARALLEL) requests.sorted() else requests.toList()).joinToString("\n")
        }

    /** [MediaLibraryService] 里还没有调用到的接口。 */
    fun missing(): Set<String> {
        val called = calls.map { (name, _) -> name.substringBefore(' ') }.toSet()
        // 带默认参数的另外生成一个 xxx$default
        return MediaLibraryService::class.java.methods.map { it.name.substringBefore('$') }.toSet() - called
    }

    private companion object {
        val PARALLEL = setOf(
            "nextUp 最近看过的",
            "filterOptions",
            "filterOptions 电影",
            "extras",
            "missingEpisodes",
        )
    }
}
