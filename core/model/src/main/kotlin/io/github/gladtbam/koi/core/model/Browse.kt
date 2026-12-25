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

    /** 服务器上所有电影和剧集，不属于哪个媒体库。从详情页点类型、标签看同类时用，见 [TitleFacet]。 */
    ALL_TITLES,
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

    /** 评分高的在前，没有评分的在最后。 */
    RATING,

    /** 最近播放的在前，没播放过的在最后。剧集按最近看完的一集。 */
    LAST_PLAYED,
}

/** 按看没看过筛选。剧集看完了所有集才算看过。 */
@Serializable
enum class PlayedFilter {
    ALL,
    UNPLAYED,
    PLAYED,
}

/** 媒体库页的筛选条件，几项同时满足的才列出来；为 null 的不按它筛选。 */
@Serializable
data class BrowseFilter(
    val played: PlayedFilter = PlayedFilter.ALL,
    val genreId: String? = null,
    val favoritesOnly: Boolean = false,
    val year: Int? = null,
    val tag: String? = null,
    val studioId: String? = null,
    val only4k: Boolean = false,
) {
    val isActive: Boolean get() = this != BrowseFilter()
}

/** 媒体库里出现过的一种类型（服务器上叫 Genre），比如“喜剧”。 */
data class Genre(val id: String, val name: String)

/** 制作公司或电视台（服务器上叫 Studio）。 */
data class Studio(val id: String, val name: String)

/**
 * 一部作品的一种类型、一家制作公司或一个标签，在详情页上点它列出同一类的电影和剧集。
 * [id] 是筛选时用的 ID；标签没有 ID，和 [name] 一样。
 */
@Serializable
data class TitleFacet(val kind: Kind, val id: String, val name: String) {
    @Serializable
    enum class Kind { GENRE, STUDIO, TAG }

    /** 在 [filter] 上再加上这一类。 */
    fun narrow(filter: BrowseFilter): BrowseFilter = when (kind) {
        Kind.GENRE -> filter.copy(genreId = id)
        Kind.STUDIO -> filter.copy(studioId = id)
        Kind.TAG -> filter.copy(tag = id)
    }

    companion object {
        /** 依次是类型、公司、标签。标签常把类型又写一遍，和前面重名的去掉。 */
        fun of(genres: List<Genre>, studios: List<Studio>, tags: List<String>): List<TitleFacet> =
            (
                genres.map { TitleFacet(Kind.GENRE, it.id, it.name) } +
                    studios.map { TitleFacet(Kind.STUDIO, it.id, it.name) } +
                    tags.map { TitleFacet(Kind.TAG, it, it) }
                ).filter { it.name.isNotBlank() }.distinctBy { it.name.lowercase() }.distinctBy { it.kind to it.id }
    }
}

/** 一个媒体库可以按哪些条件筛选，只列库里出现过的。 */
data class FilterOptions(
    /** 按名称排好。 */
    val genres: List<Genre> = emptyList(),
    /** 从新到旧。 */
    val years: List<Int> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<Studio> = emptyList(),
    /** 服务器能不能只列 4K 的。 */
    val supports4k: Boolean = false,
)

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
