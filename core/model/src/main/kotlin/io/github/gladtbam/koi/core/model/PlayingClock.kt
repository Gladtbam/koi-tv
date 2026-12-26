package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播放时右上角的小时钟什么时候显示。打开控制栏时总看得到时间，和这个无关。 */
@Serializable
enum class PlayingClock {
    OFF,

    /** 每到整点显示几秒。 */
    ON_THE_HOUR,
    ALWAYS,
}
