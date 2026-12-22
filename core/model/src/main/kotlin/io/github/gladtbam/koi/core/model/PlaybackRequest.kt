package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 要播放什么、从哪里开始、用哪条音轨和字幕。会作为导航参数保存，所以能序列化。 */
@Serializable
data class PlaybackRequest(
    val itemId: String,
    /** 播放哪个版本；null 用服务器选的第一个版本。 */
    val mediaSourceId: String? = null,
    val startPositionMillis: Long = 0,
    /** 音轨序号；null 用服务器的默认选择。 */
    val audioStreamIndex: Int? = null,
    /** 字幕序号；null 用服务器的默认选择，[SUBTITLES_OFF] 表示关闭字幕。 */
    val subtitleStreamIndex: Int? = null,
    /** 要从 [startPositionMillis] 准确开始，不按设置里的“续播时后退”往回退：跟着一起看的组、撤销跳过时用。 */
    val exactPosition: Boolean = false,
) {
    companion object {
        /** 和 Jellyfin 的约定一致：-1 表示不显示字幕。 */
        const val SUBTITLES_OFF = -1
    }
}
