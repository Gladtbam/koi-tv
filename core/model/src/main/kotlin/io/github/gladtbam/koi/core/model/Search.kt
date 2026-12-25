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

/**
 * 拼音首字母搜索用的名称表里的一项。名称表只有 [SearchCategory.EPISODES] 以外的分类：
 * 单集太多（几万集），也很少有人按单集名的首字母找。
 *
 * 演职人员也不在里面：大一点的服务器上有一万多人，每个账号读一遍、算一遍缩写，弱盒子受不了，
 * 所以人物只按输入的文字搜（[MediaLibraryService.searchPeople]）。
 */
data class SearchName(val id: String, val name: String, val category: SearchCategory)
