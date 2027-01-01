package io.github.gladtbam.koi.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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

    /** 收藏的所有内容，不分媒体库。从首页的“收藏”打开，不能加到首页：以前的版本读不懂。 */
    FAVORITES,
    ;

    /** 不属于哪个媒体库，列的是整个服务器上的。 */
    val wholeServer: Boolean get() = this == ALL_TITLES || this == FAVORITES
}

/**
 * 媒体库页列哪些、怎么排。[MediaLibraryService.browse] 和 [MediaLibraryService.browseNames] 给同一个，顺序就一样。
 */
data class BrowseQuery(
    /** 媒体库、合集或文件夹；[BrowseKind.wholeServer] 的不看它。 */
    val parentId: String,
    val kind: BrowseKind,
    val sort: BrowseSort = BrowseSort.NAME,
    val filter: BrowseFilter = BrowseFilter(),
    /** 按 [sort] 反过来排，一样的仍按名称。 */
    val reversed: Boolean = false,
    /** 文件夹（和剧集）总是排在其他的前面，各自再按 [sort]；合集里电影和剧集混着排才对，不用它。 */
    val foldersFirst: Boolean = false,
    /** 同一合集的电影只列出那个合集；false 是一部部列，null 按服务器上的设置。只用在电影库。 */
    val groupCollections: Boolean? = null,
)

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

    /** 片长短的在前。只用于电影；服务器不知道片长的排在最前面。 */
    RUNTIME,
    ;

    /** 平时从小到大排的；其他的平时从大到小（新的、高的在前）。选了反过来时相反。 */
    val ascending: Boolean get() = this == NAME || this == RUNTIME
}

/** 按看没看过筛选。剧集看完了所有集才算看过。 */
@Serializable
enum class PlayedFilter {
    ALL,
    UNPLAYED,
    PLAYED,
}

/** 剧集还在不在更新。 */
@Serializable
enum class SeriesStatus {
    CONTINUING,
    ENDED,
}

/**
 * 媒体库页的筛选条件，几项同时满足的才列出来；为 null、空的不按它筛选。
 * 类型、标签、制作公司可以选几个，符合其中任意一个就算（两种服务器都只支持这样）。
 */
@Serializable
data class BrowseFilter(
    val played: PlayedFilter = PlayedFilter.ALL,
    @SerialName("genreId")
    @Serializable(with = AnyOfSerializer::class)
    val genreIds: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val year: Int? = null,
    @SerialName("tag")
    @Serializable(with = AnyOfSerializer::class)
    val tags: Set<String> = emptySet(),
    @SerialName("studioId")
    @Serializable(with = AnyOfSerializer::class)
    val studioIds: Set<String> = emptySet(),
    val only4k: Boolean = false,
    /** 只用在剧集库。 */
    val status: SeriesStatus? = null,
    /** 分级，比如 PG-13，和服务器上写的一样。 */
    val officialRating: String? = null,
    val hasSubtitles: Boolean? = null,
    /** [year] 年的哪个季度首播，只用在剧集库；没选年份时不起作用。 */
    val quarter: PremiereQuarter? = null,
    /**
     * 从 [year] 年到这一年（包括）都算，[ONWARDS] 表示以后的全都算；为 null 时只看 [year] 这一年。
     * 以前的版本读不懂它，当作只看一年。
     */
    val lastYear: Int? = null,
    /** 音轨的语言，和文件里写的代码一样。同一种语言可能有几种写法（chi、zho），符合其中任意一个就算。 */
    @Serializable(with = AnyOfSerializer::class)
    val audioLanguages: Set<String> = emptySet(),
) {
    val isActive: Boolean get() = this != BrowseFilter()

    /** 换成只看 [year] 年；不限年份时季度也不限。 */
    fun withYear(year: Int?): BrowseFilter =
        copy(year = year, lastYear = null, quarter = quarter.takeIf { year != null })

    /** 从选好的那一年看到 [last] 年，见 [lastYear]。一段年份里分不了季度。 */
    fun withLastYear(last: Int?): BrowseFilter = copy(lastYear = last, quarter = quarter.takeIf { last == null })

    /** 按年份筛选时是哪几年，一年年列出来：两种服务器都只能这样要一段年份。不按年份筛选时是空的。 */
    val years: List<Int>
        get() {
            val first = year ?: return emptyList()
            if (premiereDates != null) return emptyList()
            val last = minOf(lastYear ?: first, FARTHEST_YEAR)
            // 资料写错的年份（比如 1 年）也会列出来选，从它算起能有几千年，请求的地址太长服务器不收
            return (listOf(first) + (maxOf(first, EARLIEST_YEAR)..last)).distinct()
        }

    /** 选了年份和季度时，首播日期的范围。这时不再按年份筛选：一月开播的可能提前到上一年十二月。 */
    val premiereDates: Pair<String, String>?
        get() = year?.takeIf { lastYear == null }?.let { quarter?.premiereDates(it) }

    companion object {
        /** [lastYear] 是它时，以后的年份都算。 */
        const val ONWARDS = 9999

        /** 一段年份最早从哪一年算起：再早没有电影。 */
        private const val EARLIEST_YEAR = 1870

        /** “以后都算”列到哪一年。写定了，同样的筛选每次发的请求才一样。 */
        private const val FARTHEST_YEAR = 2099
    }
}

/**
 * 选了的几个写成一个字符串，用竖线隔开。以前只能选一个，存的就是它自己，照样读得出来。
 * 服务器也用竖线隔开几个标签，标签里不会有它。和选的先后无关，排好序再写。
 */
internal object AnyOfSerializer : KSerializer<Set<String>> {
    private const val SEPARATOR = '|'

    override val descriptor = PrimitiveSerialDescriptor("io.github.gladtbam.koi.AnyOf", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Set<String>) =
        encoder.encodeString(value.sorted().joinToString(SEPARATOR.toString()))

    override fun deserialize(decoder: Decoder): Set<String> =
        decoder.decodeString().split(SEPARATOR).filterTo(LinkedHashSet()) { it.isNotEmpty() }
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
        Kind.GENRE -> filter.copy(genreIds = setOf(id))
        Kind.STUDIO -> filter.copy(studioIds = setOf(id))
        Kind.TAG -> filter.copy(tags = setOf(id))
    }

    companion object {
        /** 依次是类型、公司、标签。标签常把类型又写一遍，和前面重名的去掉。 */
        fun of(
            genres: List<Genre> = emptyList(),
            studios: List<Studio> = emptyList(),
            tags: List<String> = emptyList(),
        ): List<TitleFacet> = (
            genres.map { TitleFacet(Kind.GENRE, it.id, it.name) } +
                studios.map { TitleFacet(Kind.STUDIO, it.id, it.name) } +
                tags.map { TitleFacet(Kind.TAG, it, it) }
            ).filter { it.name.isNotBlank() }.distinctBy { it.name.lowercase() }.distinctBy { it.kind to it.id }
    }
}

/** 媒体库里的一种类型或一家制作公司，和它有多少部作品。 */
data class FacetCount(val facet: TitleFacet, val count: Int)

/** 一个媒体库可以按哪些条件筛选，只列库里出现过的。 */
data class FilterOptions(
    /** 按名称排好。 */
    val genres: List<Genre> = emptyList(),
    /** 从新到旧。 */
    val years: List<Int> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<Studio> = emptyList(),
    val officialRatings: List<String> = emptyList(),
    /** 服务器能不能只列 4K 的。 */
    val supports4k: Boolean = false,
    /** 服务器能不能按有没有字幕筛选。 */
    val supportsSubtitles: Boolean = false,
    /** 音轨有哪些语言，和文件里写的代码一样；服务器不能按它筛选时是空的。 */
    val audioLanguages: List<String> = emptyList(),
) {
    /**
     * 去掉 [filter] 里这个媒体库已经没有的条件。筛选会记到下次，记住的类型、标签可能已经从服务器上没了，
     * 留着只会什么都列不出来，筛选面板里也找不到它。
     *
     * 类型以外的条件读不到时也是空的，分不清是没有还是没读到，这时先留着。
     */
    fun withoutMissing(filter: BrowseFilter, kind: BrowseKind): BrowseFilter = filter.withoutMissingYears().copy(
        genreIds = filter.genreIds.filterTo(LinkedHashSet()) { id -> genres.any { it.id == id } },
        // 只有大小写不同的，服务器只列其中一个，每次不一定是同一个
        tags = filter.tags.filterTo(LinkedHashSet()) { tag ->
            tags.isEmpty() || tags.any { it.equals(tag, ignoreCase = true) }
        },
        studioIds = filter.studioIds.filterTo(LinkedHashSet()) { id ->
            studios.isEmpty() || studios.any { it.id == id }
        },
        only4k = filter.only4k && supports4k,
        status = filter.status?.takeIf { kind == BrowseKind.TV_SHOWS },
        officialRating = filter.officialRating?.takeIf { rating ->
            officialRatings.isEmpty() || officialRatings.any { it.equals(rating, ignoreCase = true) }
        },
        hasSubtitles = filter.hasSubtitles?.takeIf { supportsSubtitles },
        audioLanguages = filter.audioLanguages.filterTo(LinkedHashSet()) { code ->
            audioLanguages.isEmpty() || code in audioLanguages
        },
    ).let { if (kind == BrowseKind.TV_SHOWS) it else it.copy(quarter = null) }

    /** 正按音轨语言筛选（[filter]），却没读到有哪些语言（服务器太慢）时，把选了的列上，才能取消。 */
    fun withChosen(filter: BrowseFilter): FilterOptions =
        if (audioLanguages.isEmpty()) copy(audioLanguages = filter.audioLanguages.toList()) else this

    /** 一段年份里只要还有一年，就还能列出东西。 */
    private fun BrowseFilter.withoutMissingYears(): BrowseFilter {
        val first = year ?: return this
        val last = lastYear ?: first
        val available = this@FilterOptions.years
        return if (available.isEmpty() || available.any { it in first..last }) this else withYear(null)
    }
}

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
