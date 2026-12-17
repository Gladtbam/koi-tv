package io.github.gladtbam.koi.core.model

/** 搜索结果的分类。每一类单独查询，在搜索页上各占一行，按这里的顺序排。 */
enum class SearchCategory {
    MOVIES,
    SERIES,
    EPISODES,

    /** 家庭视频、音乐视频这类不属于电影和剧集的视频。 */
    VIDEOS,
    COLLECTIONS,
}
