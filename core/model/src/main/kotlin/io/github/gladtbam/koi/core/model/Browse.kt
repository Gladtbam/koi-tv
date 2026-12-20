package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 媒体库页列出哪些内容。 */
@Serializable
enum class BrowseKind {
    /** 电影库：库里所有电影，不管放在哪个文件夹。 */
    MOVIES,

    /** 剧集库：库里所有剧集。 */
    TV_SHOWS,

    /** 合集库：所有合集。 */
    COLLECTIONS,

    /** 按文件夹浏览：混合内容库、家庭视频库，以及合集和文件夹里的内容。 */
    FOLDER,
}

/** 媒体库页的排序方式。 */
@Serializable
enum class BrowseSort {
    /** 按名称，从 A 到 Z。 */
    NAME,

    /** 最近添加的在前；剧集按最近一次加入新集的时间。 */
    DATE_ADDED,

    /** 年份新的在前。 */
    YEAR,
}

/** 按看没看过筛选。剧集看完了所有集才算看过。 */
enum class PlayedFilter {
    ALL,
    UNPLAYED,
    PLAYED,
}

/** 媒体库页的筛选条件。[genreId] 为 null 时不按类型筛选；[favoritesOnly] 为 true 时只列收藏的。 */
data class BrowseFilter(
    val played: PlayedFilter = PlayedFilter.ALL,
    val genreId: String? = null,
    val favoritesOnly: Boolean = false,
) {
    val isActive: Boolean get() = played != PlayedFilter.ALL || genreId != null || favoritesOnly
}

/** 媒体库里出现过的一种类型（服务器上叫 Genre），比如“喜剧”。 */
data class Genre(val id: String, val name: String)

/**
 * 媒体库页里一项的名称，按和 [MediaLibraryService.browse] 一样的排序和筛选列出全部，用来做字母跳转。
 * [sortName] 是服务器排序用的名称，比如 Jellyfin 可能存成拼音；服务器没给时为 null。
 */
data class BrowseName(val id: String, val type: MediaType, val name: String, val sortName: String?)

/** 媒体库页的一页内容。[totalCount] 是全部内容的数量，用来判断还有没有下一页。 */
data class ItemPage(val items: List<MediaItem>, val totalCount: Int)

/** 这类媒体库在媒体库页里怎么列出内容；Koi 不支持的类型（音乐、图书、照片等）为 null。 */
val LibraryType.browseKind: BrowseKind?
    get() = when (this) {
        LibraryType.MOVIES -> BrowseKind.MOVIES
        LibraryType.TV_SHOWS -> BrowseKind.TV_SHOWS
        LibraryType.COLLECTIONS -> BrowseKind.COLLECTIONS
        LibraryType.HOME_VIDEOS, LibraryType.MUSIC_VIDEOS, LibraryType.MIXED -> BrowseKind.FOLDER
        LibraryType.MUSIC, LibraryType.BOOKS, LibraryType.PHOTOS, LibraryType.LIVE_TV, LibraryType.PLAYLISTS,
        LibraryType.OTHER,
        -> null
    }

/** 一个合集和它里面的条目 ID，按年份从早到晚。 */
data class CollectionContents(val collection: MediaItem, val itemIds: List<String>)
