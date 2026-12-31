package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播到可以跳过的片段时怎么做。 */
enum class SkipMode {
    /** 右下角提示，按确认键跳过。 */
    ASK,

    /** 直接跳过，过一会儿之内可以撤销。 */
    AUTO,

    /** 照常播放，不提示。 */
    NEVER,
}

/** 各种片段分别怎么跳过。 */
@Serializable
data class SkipPreferences(
    val intro: SkipMode = SkipMode.ASK,
    val outro: SkipMode = SkipMode.ASK,
    /** 下集预告和前情回顾：都是别的集里的内容，放在一起选。 */
    val preview: SkipMode = SkipMode.ASK,
    /** 片头设成自动跳过时，每季第一集只提示：新一季的片头第一次出现，多半想看一遍。 */
    val askInFirstEpisode: Boolean = false,
) {
    /** 这一集实际用的。[isFirst] 是不是一季的第一集。 */
    fun forEpisode(isFirst: Boolean): SkipPreferences =
        if (askInFirstEpisode && isFirst && intro == SkipMode.AUTO) copy(intro = SkipMode.ASK) else this

    fun modeOf(type: SegmentType): SkipMode = when (type) {
        SegmentType.INTRO -> intro
        SegmentType.OUTRO -> outro
        SegmentType.PREVIEW, SegmentType.RECAP -> preview
        // 录下来的电视节目里的广告，服务器标得不一定准，总是问
        SegmentType.COMMERCIAL -> SkipMode.ASK
    }
}
