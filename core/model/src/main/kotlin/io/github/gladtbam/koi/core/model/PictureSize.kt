package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 画面怎么放进屏幕。每部剧（电影各算一部）分别记住。 */
@Serializable
enum class PictureSize {
    /** 按原比例完整显示，和屏幕比例不同时留黑边。 */
    ORIGINAL,

    /** 裁掉做进了画面里的黑边，剩下的完整显示。黑边有多宽是播放时量出来的。 */
    TRIM,

    /** 按原比例放大到铺满屏幕，超出的裁掉。做进了画面里的黑边不算画面。 */
    FILL,

    /** 在原比例的基础上放大到 4/3 倍。量不出黑边时用它裁：16:9 里的宽银幕电影、16:9 里的 4:3 老片都正好是这么多。 */
    ZOOM,

    /** 拉伸到铺满屏幕，画面会变形。 */
    STRETCH,
}
