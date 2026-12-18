package io.github.gladtbam.koi.core.model

/** 片子里可以跳过的一段，比如片头曲。 */
data class MediaSegment(val type: SegmentType, val startMillis: Long, val endMillis: Long)

enum class SegmentType {
    /** 片头曲。 */
    INTRO,

    /** 片尾曲、演职员表。 */
    OUTRO,

    /** 前情回顾。 */
    RECAP,

    /** 下集预告。 */
    PREVIEW,

    /** 广告。 */
    COMMERCIAL,
}
