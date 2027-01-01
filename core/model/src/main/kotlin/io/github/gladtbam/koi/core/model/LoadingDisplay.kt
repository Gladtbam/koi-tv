package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播放时在右上角写现在的网速、缓冲了多长和丢了几帧。停下来缓冲时总写着网速，和这个无关。 */
@Serializable
enum class LoadingDisplay {
    OFF,

    /** 打开控制栏时写在时间下面。 */
    WITH_CONTROLS,
    ALWAYS,
}
