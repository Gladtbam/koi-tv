package io.github.gladtbam.koi.core.model

import java.time.LocalDate

/**
 * 读取媒体库内容，按用处分成几部分。
 *
 * 界面只依赖这个接口，Jellyfin 和 Emby 各自实现一份。
 * 令牌失效时返回 [ServerError.SESSION_EXPIRED]，调用方应当退出登录。
 */
interface MediaLibraryService :
    HomeLibrary,
    BrowseLibrary,
    SeriesLibrary,
    SearchLibrary,
    ItemLibrary

/** 首页、观看历史和屏保要的列表。 */
interface HomeLibrary {

    /** 用户可以访问的媒体库，按服务器上设置的顺序。 */
    suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>>

    /** 看到一半的视频，最近看过的在前。 */
    suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 正在追的剧接下来该看的一集。不含已经看了一半的集，它们在 [resumeItems] 里。 */
    suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 所有媒体库里收藏的电影、剧集、单集、视频和合集，按名称排序，最多 [limit] 项。 */
    suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 服务器推荐的电影和剧集，最多 [limit] 项。每次请求都可能是另一批。 */
    suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 所有媒体库里有背景大图的电影和剧集，随机顺序，最多 [limit] 项；屏保用。 */
    suspend fun randomBackdrops(session: Session, limit: Int, libraryId: String? = null): ServerResult<List<MediaItem>>

    /** 某个媒体库最近添加的内容，同一部剧的多集合并成一项。 */
    suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>>

    /** 所有媒体库里最近入库、还没看完的电影、单集和视频，最近的在前，最多 [limit] 项。只用来知道有哪些，不带图片。 */
    suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>>

    /** 看过和看了一半的电影、单集和视频，最近看的在前，从第 [startIndex] 项起请求 [limit] 项。一页里可能不到 [limit] 项，见 [WatchHistoryPage]。 */
    suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage>
}

/** 媒体库页：内容、筛选、分类、播出日历和合集。 */
interface BrowseLibrary {

    /**
     * 媒体库页的内容：媒体库、合集或文件夹 [parentId] 里按 [kind] 列出、符合 [filter] 的条目，按 [sort] 排序，
     * 从第 [startIndex] 项开始取最多 [limit] 项。[parentId] 不存在时返回 [ServerError.ITEM_NOT_FOUND]。
     * [foldersFirst] 为 true 时文件夹（和剧集）总是排在其他的前面，各自再按 [sort]；合集里电影和剧集混着排才对，不用它。
     * [details] 为 true 时带上简介、评分和集数，数据量大约翻倍。[reversed] 为 true 时按 [sort] 反过来排，一样的仍按名称。
     */
    suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
        details: Boolean = false,
        reversed: Boolean = false,
        foldersFirst: Boolean = false,
    ): ServerResult<ItemPage>

    /**
     * 和 [browse] 同样的条件列出全部条目的名称，顺序也一样，第 i 项就是 [browse] 从 0 数的第 i 项。
     * 只带名称，不带图片和观看记录，用来做字母跳转。
     */
    suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        reversed: Boolean = false,
        foldersFirst: Boolean = false,
    ): ServerResult<List<BrowseName>>

    /** 媒体库 [parentId] 里按 [kind] 列出的条目可以按哪些条件筛选。类型以外的读不到时当作没有。 */
    suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions>

    /** 媒体库 [parentId] 里按 [kind] 列出的条目有哪些类型和制作公司，各有多少部，不分先后。只用于电影库和剧集库。 */
    suspend fun facetCounts(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<FacetCount>>

    /** 剧集库 [libraryId] 里还没播出和刚播出的单集，按首播日期从早到晚，最多 [limit] 集。没有首播日期的不算。 */
    suspend fun upcomingEpisodes(session: Session, libraryId: String, limit: Int): ServerResult<List<UpcomingEpisode>>

    /**
     * 剧集库 [libraryId] 里首播日期在 [from] 到 [to] 之间、已经有文件的单集，按首播日期从晚到早，最多 [limit] 集。
     * 只带是哪部剧、季号、集号和日期，不带图片和观看记录，用来算每部剧星期几更新。
     */
    suspend fun airedEpisodes(
        session: Session,
        libraryId: String,
        from: LocalDate,
        to: LocalDate,
        limit: Int,
    ): ServerResult<List<UpcomingEpisode>>

    /** 所有媒体库里的合集，按名称排序，带卡片要用的图片。 */
    suspend fun collections(session: Session): ServerResult<List<MediaItem>>

    /**
     * 合集 [collectionId] 里的条目 ID，按年份从早到晚（系列电影就是上映顺序）。只有 ID，用来建“条目在哪些合集里”的索引：
     * 服务器只能按合集查内容，不能反过来按条目查合集。
     */
    suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>>
}

/** 剧集的各季和各集。 */
interface SeriesLibrary {

    /** 剧集的所有季，按季号排列，不含服务器标记为缺失的季。 */
    suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>>

    /** 一季的所有单集，带简介，不含缺失的集。 */
    suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>>

    /**
     * 整部剧里缺失的集：服务器从剧集资料里知道有，但媒体库里没有文件，包括还没播出的。带简介，顺序不定。
     * 只给详情页列出来看，别处用的 [seasons]、[episodes]、[nextEpisode] 都不含它们。
     */
    suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>>

    /** 这部剧接下来该看的一集：最近看的那集没看完就是它，否则是看完的集之后的下一集；没有时为 null。 */
    suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?>

    /**
     * 剧集 [seriesId] 里 [episodeId] 之后的一集，按服务器排的顺序（跨季；特别篇放在服务器排的位置）。
     * 已经是最后一集时为 null。
     */
    suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?>

    /**
     * 剧集 [seriesId] 里 [episodeId] 之前的一集，顺序和 [nextEpisode] 一样（跨季，跳过没有文件的集）。
     * 已经是第一集时为 null。
     */
    suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?>
}

/** 搜索、按 ID 读取和人物。 */
interface SearchLibrary {

    /**
     * 名称和 [query] 匹配的 [category] 条目，最多 [limit] 项，按服务器给的顺序。
     * [libraryId] 不为 null 时只找这个媒体库里的，不然找所有媒体库。
     */
    suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
        libraryId: String? = null,
    ): ServerResult<List<MediaItem>>

    /** 名字和 [query] 匹配的演职人员（演员、配音、导演等），最多 [limit] 位，按服务器给的顺序。 */
    suspend fun searchPeople(session: Session, query: String, limit: Int): ServerResult<List<Person>>

    /**
     * 所有媒体库（或者只是 [libraryId]）里电影、剧集、视频和合集的名称（见 [SearchName]），给拼音搜索用：
     * 服务器不支持按拼音搜，由 Koi 自己匹配。只有名称，不带图片和观看状态，按服务器的名称排序。
     */
    suspend fun searchNames(session: Session, libraryId: String? = null): ServerResult<List<SearchName>>

    /** [ids] 对应的条目，带卡片要用的图片和观看状态，按 [ids] 的顺序；服务器上找不到的跳过。 */
    suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>>

    /** 一位演职人员的资料。不存在时返回 [ServerError.ITEM_NOT_FOUND]。 */
    suspend fun person(session: Session, personId: String): ServerResult<PersonDetail>

    /**
     * 所有媒体库里这个人参与的电影、视频、剧集和单集（客串的那一集），按年份从新到旧，最多 [limit] 项。
     * 带卡片要用的图片和观看状态。
     */
    suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>>
}

/** 单个条目：详情，标记、删除和刷新资料。 */
interface ItemLibrary {

    /** 一个条目的完整信息。条目不存在时返回 [ServerError.ITEM_NOT_FOUND]。 */
    suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail>

    /** 服务器按类型、演职人员等算出的和 [itemId] 相似的条目，最多 [limit] 项，带卡片要用的图片和观看状态。 */
    suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>>

    /**
     * 电影或剧集附带的本地预告片和花絮（幕后、访谈、删减片段等），预告片在前。都是可以直接播放的视频；
     * 网上的预告片（比如 YouTube 链接）不在里面。
     */
    suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>>

    /** 分段影片 [itemId]（[ItemDetail.partCount] 大于 1）第一段以外的几段，按顺序。 */
    suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>>

    /** 收藏或取消收藏一个条目。条目不存在时返回 [ServerError.ITEM_NOT_FOUND]。 */
    suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit>

    /**
     * 把一个条目标记为看过或没看过，同时清掉播放进度。剧集和季会连带标记其中所有的集。
     * 条目不存在时返回 [ServerError.ITEM_NOT_FOUND]。
     */
    suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit>

    /**
     * 把一个条目从“继续观看”里移除，不改看过的标记。再看它时会重新出现。
     * Emby 只是不再列出，进度还在；Jellyfin 没有这个功能，只能清掉进度。
     */
    suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit>

    /** 从服务器删除 [itemId]，连同它的文件，不能恢复。只有 [ItemDetail.canDelete] 的能删。 */
    suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit>

    /** 删除 [itemId] 时会删掉的文件和文件夹；这种服务器不提供时（Jellyfin）为空。 */
    suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>>

    /** 让服务器扫描所有媒体库里新加、改动和删掉的文件，开始扫描就返回。只有管理员能用，见 [Session.administrator]。 */
    suspend fun refreshLibraries(session: Session): ServerResult<Unit>

    /**
     * 让服务器重新读取 [item] 的资料，排上队就返回；剧集连同各季和各集。只有管理员能用。
     *
     * 缺少的资料和图片都会补上。[replaceAll] 为 true 时已有的资料也换成重新读到的，手动改过的会丢掉；已有的图片不换。
     */
    suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit>
}
