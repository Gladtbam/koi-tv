package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * 同时显示两条字幕时，第二条放在哪。ASS 字幕照样按自己的样式渲染，只上下挪动。
 *
 * 字幕按画面上下两半分开看：下半一般是对白，跟着下面的规则挪；上半多是注释、特效字，两条撞在一起时才挪开。
 */
@Serializable
enum class SecondarySubtitlePosition {
    /** 第二条留在自己的位置，会挡住第一条时才挪到第一条上方。 */
    AVOID,

    /** 第二条紧贴在第一条上方。 */
    ABOVE,

    /** 第二条紧贴在第一条下方：第二条留在下面，第一条挪到它上方。 */
    BELOW,

    /** 第二条的对白挪到画面顶部。 */
    TOP,
}
