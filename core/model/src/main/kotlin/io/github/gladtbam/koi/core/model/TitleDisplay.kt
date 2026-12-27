package io.github.gladtbam.koi.core.model

/** 卡片和详情页上，电影和剧集的片名显示哪一个。存的是名字，不能改。 */
enum class TitleDisplay {
    /** 服务器上的名称，一般是译名。 */
    TRANSLATED,

    /** 原名，服务器上没有原名的仍是 [TRANSLATED]。 */
    ORIGINAL,

    /** 译名，下面一行加上原名。单集的卡片写不下，只有译名。 */
    BOTH,
}
