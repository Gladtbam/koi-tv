package io.github.gladtbam.koi.core.model

/** 媒体条目的类型，只区分界面上需要区别对待的几种。 */
enum class MediaType {
    MOVIE,
    SERIES,
    SEASON,
    EPISODE,
    VIDEO,
    FOLDER,
    OTHER,
}

/** 媒体库的内容类型。 */
enum class LibraryType {
    MOVIES,
    TV_SHOWS,
    HOME_VIDEOS,
    MUSIC_VIDEOS,

    /** 没有指定类型的混合内容库。 */
    MIXED,
    MUSIC,
    BOOKS,
    PHOTOS,
    LIVE_TV,
    PLAYLISTS,
    COLLECTIONS,
    OTHER,
    ;

    /** 是否是视频库。Koi 是视频播放器，首页只为视频库显示“最近添加”。 */
    val isVideo: Boolean
        get() = this == MOVIES || this == TV_SHOWS || this == HOME_VIDEOS || this == MUSIC_VIDEOS || this == MIXED

    /** 里面有没有电影和剧集：屏保只放它们的背景图。 */
    val hasBackdrops: Boolean
        get() = this == MOVIES || this == TV_SHOWS || this == MIXED

    /** 家庭视频、音乐视频一般没有海报，卡片用横版。 */
    val prefersLandscapeCards: Boolean
        get() = this == HOME_VIDEOS || this == MUSIC_VIDEOS
}

/**
 * 服务器上的一张图片。
 *
 * [url] 不带尺寸参数，图片加载层会按实际显示尺寸补上 `maxWidth`，让服务器只传刚好够用的分辨率。
 */
data class ItemImage(
    val url: String,
    /** 图片还没加载出来时显示的模糊预览。 */
    val blurHash: String?,
)

/** 媒体库里的一个条目：电影、剧集、季、单集或视频。 */
data class MediaItem(
    val id: String,
    val type: MediaType,
    val name: String,
    /** 电影和剧集的原名；服务器上没有、和 [name] 一样时为 null。显示哪一个见 [TitleDisplay]。 */
    val originalTitle: String? = null,
    /** 单集和季所属的剧集。 */
    val seriesId: String? = null,
    val seriesName: String? = null,
    /** 单集所属的季。 */
    val seasonId: String? = null,
    /** 单集或季的季号；特别篇是 0。 */
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    /** 一个文件里有连着的几集时，最后一集的集号；只有一集时为 null。 */
    val lastEpisodeNumber: Int? = null,
    val productionYear: Int? = null,
    val runTimeMillis: Long? = null,
    /** 影片分成几个文件（CD1、CD2），[runTimeMillis] 只是第一个的。 */
    val inParts: Boolean = false,
    /** 观众评分，0 到 10。 */
    val communityRating: Float? = null,
    /** 剧集一共有多少集，特别篇也算；服务器没给时为 null。 */
    val episodeCount: Int? = null,
    /** 剧集还在连载。 */
    val continuing: Boolean = false,
    /** 简介。列表请求一般不带，只有单集列表和列表视图会带上。 */
    val overview: String? = null,
    /** 播放进度，0 到 1；没开始看时为 null。 */
    val progress: Float? = null,
    /** 上次看到的位置；没开始看时为 null。 */
    val resumePositionMillis: Long? = null,
    val played: Boolean = false,
    /** 用户收藏了它。 */
    val favorite: Boolean = false,
    /** 剧集或季里还没看的集数。 */
    val unplayedCount: Int? = null,
    /** 竖版海报，2:3。 */
    val poster: ItemImage? = null,
    /** 横版缩略图，16:9。 */
    val thumb: ItemImage? = null,
    /** 大幅背景图，16:9；单集和季没有自己的时用剧集的。首页和媒体库里焦点停在它上面时铺在背景上。 */
    val backdrop: ItemImage? = null,
    /** 片名的标志图，背景透明，长宽比不定；电影和剧集有，单集是所属剧集的。列表请求不带。 */
    val logo: ItemImage? = null,
    /** 正在播的是分段影片时，这是第几段；浏览时没有。 */
    val part: PartNumber? = null,
) {
    /** 这个文件里有哪几集，一般只有一集；没有集号时为 null。 */
    val episodeNumbers: IntRange? get() = episodeNumber?.let { it..(lastEpisodeNumber ?: it) }

    /** 看了一部分的还剩多久；没开始看、不知道全片多长时为 null。 */
    val timeLeftMillis: Long?
        get() = resumePositionMillis?.let { runTimeMillis?.minus(it) }?.takeIf { it > 0 && !inParts }

    /** 从上次看到的地方开始播放。 */
    fun toRequest() = PlaybackRequest(itemId = id, startPositionMillis = resumePositionMillis ?: 0)
}

/** 用户可以访问的一个媒体库。 */
data class MediaLibrary(
    val id: String,
    val name: String,
    val type: LibraryType,
    /** 媒体库封面，一般是 16:9。 */
    val image: ItemImage?,
)
