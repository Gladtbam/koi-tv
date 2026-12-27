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
    /** 从上次看到的地方开始，不看 [startPositionMillis]：播放队列里只有条目的 id，看到了哪里要读到条目才知道。 */
    val resume: Boolean = false,
    /** 手机一次发来好几个时，按顺序放的全部条目，[itemId] 是其中的第 [queueIndex] 个；只放这一个时是空的。 */
    val queue: List<String> = emptyList(),
    val queueIndex: Int = 0,
    /** 为 false 时什么都不告诉服务器：进度、已看标记和观看历史都不变。接着自动播放的几集也一样，都从头放。 */
    val recorded: Boolean = true,
) {
    companion object {
        /** 和 Jellyfin 的约定一致：-1 表示不显示字幕。 */
        const val SUBTITLES_OFF = -1
    }
}
